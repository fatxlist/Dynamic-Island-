package com.akira.island.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.os.Build
import android.content.Context
import android.content.ComponentName
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.akira.island.core.CallInfo
import com.akira.island.core.ChronoInfo
import com.akira.island.core.IslandBus
import com.akira.island.core.LiveKind
import com.akira.island.core.ProgressInfo
import com.akira.island.data.SettingsRepo
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Доступ к уведомлениям даёт две вещи: медиасессии всех плееров
 * и уведомления с прогрессом или секундомером (загрузки, Часы, звонки).
 */
class NotifListener : NotificationListenerService() {
    private var media: MediaMonitor? = null
    private val handler = Handler(Looper.getMainLooper())
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var reconnectAttempts = 0
    private val reconnect = Runnable {
        requestReconnect(this)
    }

    @Synchronized
    private fun ensureWorker(): Handler {
        val existing = workerHandler
        if (existing != null && workerThread?.isAlive == true) return existing
        val thread = HandlerThread("island-notif").apply { start() }
        workerThread = thread
        return Handler(thread.looper).also { workerHandler = it }
    }

    override fun onListenerConnected() {
        SettingsRepo.init(this)
        handler.removeCallbacks(reconnect)
        reconnectAttempts = 0
        connected = this
        connectedFlow.value = true
        media?.stop()
        media = MediaMonitor(applicationContext).also { it.start() }
        // Уже висящие уведомления разбираем в фоне без показа сообщений — они не новые
        ensureWorker().post {
            val existing = runCatching { activeNotifications }.getOrNull()
            clearableKeys.clear()
            existing?.forEach { clearableKeys[it.key] = it.isClearable }
            runCatching {
                if (existing != null) HotspotMonitor.rescan(this, existing.toList())
                else HotspotMonitor.notificationsUnavailable()
            }
            existing?.forEach { postSafely(it, initial = true) }
        }
    }

    override fun onListenerDisconnected() {
        if (connected === this) {
            HotspotMonitor.notificationsUnavailable()
            clearableKeys.clear()
            connected = null
            connectedFlow.value = false
        }
        media?.stop()
        media = null
        IslandBus.progress.value = emptyMap()
        IslandBus.chrono.value = emptyMap()
        IslandBus.calls.value = emptyMap()
        IslandBus.live.value = emptyMap()
        IslandBus.ringingAlarms.value = emptySet()
        IslandBus.geminiLive.value = null
        IslandBus.geminiTask.value = null
        IslandBus.pairly.value = null
        AgyParser.onDisconnected()
        // The platform may unbind the listener after pressure or a package update. Rebind without
        // revoking access or asking the user to reinstall; cap retries to avoid a restart loop.
        if (reconnectAttempts < 3) {
            reconnectAttempts++
            handler.postDelayed(reconnect, reconnectAttempts * 2_000L)
        }
    }

    override fun onDestroy() {
        if (connected === this) {
            HotspotMonitor.notificationsUnavailable()
            clearableKeys.clear()
            connected = null
            connectedFlow.value = false
        }
        handler.removeCallbacksAndMessages(null)
        workerHandler?.removeCallbacksAndMessages(null)
        workerThread?.quitSafely()
        workerHandler = null
        workerThread = null
        media?.stop()
        media = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var connected: NotifListener? = null
        internal val connectedFlow = MutableStateFlow(false)
        private val clearableKeys = ConcurrentHashMap<String, Boolean>()
        private var lastReconnectAt = -30_000L

        val isConnected: Boolean get() = connected != null

        /** Called by keep-alive/on-resume only while notification access is already granted. */
        @Synchronized
        fun requestReconnect(context: Context): Boolean {
            if (isConnected) return false
            val now = SystemClock.elapsedRealtime()
            if (now - lastReconnectAt < 30_000L) return false
            lastReconnectAt = now
            return runCatching {
                requestRebind(ComponentName(context, NotifListener::class.java))
                true
            }.getOrDefault(false)
        }

        /** O(1) lock-free check for UI; never hits Binder during Compose. */
        fun canDismiss(key: String): Boolean = connected != null && clearableKeys[key] == true

        /** Never offer cancellation for foreground services, calls, or other non-clearable entries. */
        private fun isLiveClearable(key: String): Boolean = runCatching {
            connected?.getActiveNotifications(arrayOf(key))?.any { it.key == key && it.isClearable } == true
        }.getOrDefault(false)

        private val actions = NotificationActions(
            isClearable = ::isLiveClearable,
            cancel = { key ->
                val service = connected ?: error("Notification listener is disconnected")
                service.cancelNotification(key)
                IslandBus.removeMessage(key)
                Inbox.remove(key)
            },
        )

        /** Android remains the authority: cancellation may be refused by system policy. */
        fun dismiss(key: String): Boolean = actions.dismiss(key)

        fun dismissAll(keys: List<String>): Int = actions.dismissAll(keys)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        clearableKeys[sbn.key] = sbn.isClearable
        ensureWorker().post { postSafely(sbn) }
    }

    private fun postSafely(sbn: StatusBarNotification, initial: Boolean = false) {
        runCatching { HotspotMonitor.onPosted(this, sbn) }
        // Third-party extras/icons can be malformed. One bad notification must not take down
        // the notification listener and the accessibility overlay sharing this process.
        val acceptMedia = runCatching { NotificationParser.onPosted(this, sbn, initial) }.getOrElse {
            NotifDebug.add(sbn.packageName, com.akira.island.core.tr("Не удалось прочитать уведомление", "Could not read notification"))
            true
        }
        val m = media ?: return
        if (!acceptMedia || sbn.packageName == SPOTIFY_PACKAGE ||
            sbn.notification?.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true ||
            m.tracksNotificationKey(sbn.key)
        ) {
            handler.post { runCatching { m.onNotificationPosted(sbn, excludedCapture = !acceptMedia) } }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        clearableKeys.remove(sbn.key)
        val key = sbn.key
        ensureWorker().post {
            HotspotMonitor.onRemoved(key)
            runCatching { NotificationParser.onRemoved(key) }
        }
        val m = media ?: return
        if (m.tracksNotificationKey(key)) {
            handler.post { runCatching { m.onNotificationRemoved(key) } }
        }
    }
}

object NotificationParser {
    private class CachedIcon(val bitmap: ImageBitmap?)
    private val icons = object : LinkedHashMap<String, CachedIcon>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedIcon>?) = size > 64
    }
    private val labelCache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 128
    }
    fun clearIconCache() = synchronized(icons) { icons.clear() }
    private fun <V> MutableStateFlow<Map<String, V>>.updateKey(key: String, value: V?) {
        update { cur ->
            if (value == null) if (key !in cur) cur else cur - key
            else if (cur[key] == value) cur else cur + (key to value)
        }
    }
    private val elapsedLabel = Regex("""^(?:elapsed(?: time)?|duration|recording time|время записи|длительность|тривалість|dauer|durée|duración|duração)\s*[:·]\s*""",
        RegexOption.IGNORE_CASE)
    private val recordingTextKeys = arrayOf(
        Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT,
        Notification.EXTRA_INFO_TEXT, Notification.EXTRA_SUMMARY_TEXT,
    )
    private val clockExtraKeys = arrayOf(
        Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT,
    )
    @Volatile private var lastNowPlaying: String? = null
    @Volatile private var nowPlayingKey: String? = null
    private data class RecorderLayout(val status: String?, val elapsedMs: Long?)

    /** Returns false when this notification is excluded from all island activity routing. */
    fun onPosted(context: Context, sbn: StatusBarNotification, initial: Boolean = false): Boolean {
        if (sbn.packageName == context.packageName) return true
        val n = sbn.notification ?: return true
        val ex = n.extras ?: return true
        val isMedia = mediaNotificationEvidence(n.category,
            ex.containsKey(Notification.EXTRA_MEDIA_SESSION),
            runCatching { ex.getString(Notification.EXTRA_TEMPLATE) }.getOrNull())
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: appLabel(context, sbn.packageName)

        if (AgyParser.onPosted(context, sbn, initial)) {
            IslandBus.progress.updateKey(sbn.key, null)
            IslandBus.chrono.updateKey(sbn.key, null)
            IslandBus.live.updateKey(sbn.key, null)
            return true
        }
        when (PairlyParser.onPosted(context, sbn, initial)) {
            PairlyRouteResult.HANDLED_LIVE -> {
                IslandBus.progress.updateKey(sbn.key, null)
                IslandBus.chrono.updateKey(sbn.key, null)
                IslandBus.live.updateKey(sbn.key, null)
                return true
            }
            PairlyRouteResult.HANDLED_BANNER, PairlyRouteResult.SUPPRESS_DUPLICATE -> return true
            PairlyRouteResult.NONE -> Unit
        }
        if (GeminiLiveMonitor.onPosted(context, sbn, initial)) {
            IslandBus.progress.updateKey(sbn.key, null)
            IslandBus.chrono.updateKey(sbn.key, null)
            IslandBus.live.updateKey(sbn.key, null)
            return true
        }

        val max = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val value = ex.getInt(Notification.EXTRA_PROGRESS, 0)
        val indeterminate = ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        val hasProgress = !isMedia && ((max > 0 && value < max) || (indeterminate && ongoing))
        val call = when {
            isMedia -> null
            n.category == Notification.CATEGORY_CALL -> parseCall(context, sbn, title)
            // Discord, Zoom, Teams и др. звонят без «звонковой» категории — узнаём их по кнопкам
            VoipApps.isVoip(sbn.packageName) -> parseVoip(context, sbn, title)
            else -> null
        }

        val ticking = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) && n.`when` > 0
        var recordingElapsed: Long? = null
        var recordingPause: PendingIntent? = null
        var recordingResume: PendingIntent? = null
        var recordingStop: PendingIntent? = null
        var recording = RecordingMatch()
        if (call == null) {
            val recordingTexts = buildList {
                for (k in recordingTextKeys) ex.getCharSequence(k)?.toString()?.let(::add)
                ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it.toString()) }
            }
            val expandedTitle = ex.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString().orEmpty()
            val recordingTitle = if (isRecordingLayoutStatus(title)) title else expandedTitle.takeIf(::isExplicitRecordingStatus) ?: title
            recordingElapsed = recordingTexts.firstNotNullOfOrNull { ClockScreenParser.find(it) }
                ?: ClockScreenParser.parse(title.trim()) ?: ClockScreenParser.parse(expandedTitle.trim())
                ?: ClockScreenParser.find(recordingTitle.takeIf(::isRecordingLayoutStatus))
            val recordingActions = n.actions.orEmpty().filter { it.actionIntent != null }
            recordingPause = recordingActions.firstOrNull { isPauseRecordingAction(it.title?.toString().orEmpty()) }?.actionIntent
            recordingResume = recordingActions.firstOrNull { isResumeRecordingAction(it.title?.toString().orEmpty()) }?.actionIntent
            recordingStop = recordingActions.firstOrNull { isFinishRecordingAction(sbn.packageName, it.title?.toString().orEmpty()) }?.actionIntent
            val namedRecordingAction = recordingActions.any { isSpecificRecordingAction(it.title?.toString().orEmpty()) }
            val saveAction = recordingActions.any { isSaveRecordingAction(sbn.packageName, it.title?.toString().orEmpty()) }
            fun matchRecording(texts: List<String>) = classifyRecording(sbn.packageName, recordingTitle,
                texts.joinToString("\n"), ongoing, recordingStop != null,
                hasChronometer = ticking, hasElapsedTime = recordingElapsed != null,
                hasPauseAction = recordingPause != null, hasResumeAction = recordingResume != null,
                foregroundService = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0, hasProgress = hasProgress,
                mediaNotification = isMedia, hasRecordingAction = namedRecordingAction, hasSaveAction = saveAction)
            recording = matchRecording(recordingTexts)
            val needsRecorderLayout = !recording.recording || !ticking && recordingElapsed == null ||
                recordingPause == null && recordingResume == null
            if (needsRecorderLayout && (isVoiceRecorderPackage(sbn.packageName) || namedRecordingAction) &&
                !recording.finished && !recording.ignoreNotification) {
                val layout = readRecorderLayout(context, n)
                if (layout != null && (recording.recording || layout.status != null || namedRecordingAction)) {
                    recordingElapsed = layout.elapsedMs ?: recordingElapsed
                    recording = matchRecording(recordingTexts + listOfNotNull(layout.status))
                }
            }
            if (recording.ignoreNotification) {
                onRemoved(sbn.key)
                return false
            }
        }

        val recorder = call == null && recording.recording
        val nextProgress = if (hasProgress && !recorder) {
            val detailText = listOf(Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT)
                .mapNotNull { key -> ex.getCharSequence(key)?.takeIf { it.length <= 1024 }?.toString() }
                .distinct().joinToString("\n")
            ProgressInfo(sbn.key, sbn.packageName, title, icon(context, sbn.packageName), value, max, indeterminate,
                sbn.postTime, TransferDetailsParser.parse(detailText))
        } else null
        IslandBus.progress.updateKey(sbn.key, nextProgress)

        // Какой канал присылает всплывающую плашку звонка или будильника — для экрана «Системные плашки»
        SystemBanners.onPosted(sbn, incomingCall = call?.incoming == true)
        // Звонящий будильник или таймер «Часов» — у него полноэкранный сигнал; остров включит экран сам,
        // даже если всплывающие плашки «Часов» выключены
        val ringing = n.category == Notification.CATEGORY_ALARM && n.fullScreenIntent != null
        IslandBus.ringingAlarms.update { cur ->
            if (ringing == (sbn.key in cur)) cur else if (ringing) cur + sbn.key else cur - sbn.key
        }
        IslandBus.calls.updateKey(sbn.key, call)

        // Кнопки «Часов» (пауза, продолжить, сброс) — их нажимают кнопки острова
        val clock = ClockApps.isClock(context, sbn.packageName)
        val buttons = if (clock) ClockWords.buttons(n.actions) else emptyMap()
        // Таймер или секундомер «Часов» на паузе: счёт стоит, время только в тексте, а в кнопках — «Продолжить»
        val pausedMs = if (clock && !ticking && call == null && !isMedia && ClockAction.START in buttons) {
            clockExtraKeys.firstNotNullOfOrNull { ClockScreenParser.find(ex.getCharSequence(it)) }
        } else {
            null
        }
        val runningMs = if (clock && !ticking && pausedMs == null && call == null && !isMedia && ClockAction.PAUSE in buttons) {
            clockExtraKeys.firstNotNullOfOrNull { ClockScreenParser.find(ex.getCharSequence(it)) }
        } else {
            null
        }
        // Неактивный (на паузе) таймер, который остров уже убрал, снова не показываем
        val chrono = call == null && !recording.playback && !recording.finished &&
            (recorder || !isMedia && (ticking || pausedMs != null || runningMs != null)) &&
            !ClockControl.wasDismissed(sbn.key, pausedMs)
        if (clock && chrono) ClockControl.reader?.onNotificationChrono(sbn.packageName)
        if (pausedMs != null && chrono) ClockControl.dropPausedLater(sbn.key)
        val nextChrono = if (chrono) {
            val down = when {
                recorder -> false
                pausedMs != null || runningMs != null -> looksLikeTimer(n, title)
                else -> ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
            }
            val stop = if (recorder) recordingStop ?: n.contentIntent.takeIf { recording.stopOnTap } else n.actions?.firstOrNull { a ->
                val t = a.title?.toString()?.lowercase().orEmpty()
                isStopRecordingAction(t)
            }?.actionIntent
            val now = System.currentTimeMillis()
            // Отсчёт: системный — от Notification.when; из текста — от прочитанного времени; у записи без
            // отсчёта — от времени в тексте или с момента, как появилось уведомление
            val base = when {
                runningMs != null -> if (down) now + runningMs else now - runningMs
                recorder -> n.`when`.takeIf { ticking && it in 1..now }
                    ?: recordingElapsed?.let { now - it }
                    ?: IslandBus.chrono.value[sbn.key]?.takeIf { it.recordingKind == recording.kind }?.let { previous ->
                        if (!recording.paused && previous.pausedMs != null) now - previous.pausedMs else previous.base
                    }
                    ?: n.`when`.takeIf { it in 1..now } ?: sbn.postTime
                else -> n.`when`
            }
            ChronoInfo(sbn.key, sbn.packageName, title, icon(context, sbn.packageName), base, down, sbn.postTime, stop,
                pausedMs = if (recorder && recording.paused) recordingElapsed
                    ?: IslandBus.chrono.value[sbn.key]?.elapsed(now) ?: (now - base).coerceAtLeast(0) else pausedMs,
                pause = if (recorder) recordingPause else buttons[ClockAction.PAUSE],
                resume = if (recorder) recordingResume else buttons[ClockAction.START],
                reset = buttons[ClockAction.RESET], recordingKind = recording.kind.takeIf { recorder }, open = n.contentIntent)
        } else null
        IslandBus.chrono.updateKey(sbn.key, nextChrono)

        val live = if (call == null && !isMedia && !recorder) LiveParser.parse(context, sbn, title) else null
        val liveWasKnown = sbn.key in IslandBus.live.value
        IslandBus.live.updateKey(sbn.key, live)
        // Новая «живая активность» сначала показывается широкой плашкой, потом сворачивается в капсулу
        if (live != null && !liveWasKnown && !initial && SettingsRepo.current.cardLive && SettingsRepo.current.liveBanner) {
            LiveParser.postBannerLater(context, sbn.key)
        }
        // Навигатор и такси показываются своей карточкой, а не полоской прогресса или таймером
        if (live != null) {
            IslandBus.progress.updateKey(sbn.key, null)
            IslandBus.chrono.updateKey(sbn.key, null)
        }

        val service = context as? NotificationListenerService
        if (!initial && service != null && !isMedia && call == null && !chrono && !hasProgress && live == null) {
            // Уведомление об оплате из банка — «Оплачено» с галочкой, а не карточка сообщения
            if (!PayMonitor.onNotification(context, sbn)) Messages.maybeShow(service, sbn, appLabel(context, sbn.packageName))
        }
        if (!initial && call == null && !isMedia && SettingsRepo.current.cardMedia && IslandBus.media.value == null) {
            val song = parsePixelNowPlaying(sbn.packageName, ongoing, title)
            if (song != null && song != lastNowPlaying) {
                lastNowPlaying = song
                nowPlayingKey = sbn.key
                IslandBus.post(
                    com.akira.island.core.Notice(
                        title = "",
                        state = song,
                        icon = com.akira.island.island.Ios.load(context, com.akira.island.R.drawable.ios_musical_notes),
                        tint = com.akira.island.core.Tints.Lavender,
                        style = com.akira.island.core.NoticeStyle.PILL,
                        openPkg = sbn.packageName,
                    ),
                )
            }
        }
        return true
    }

    @Suppress("DEPRECATION")
    private fun readRecorderLayout(context: Context, notification: Notification): RecorderLayout? {
        val layouts = sequenceOf(notification.bigContentView, notification.contentView, notification.headsUpContentView)
            .filterNotNull().distinct()
        var status: String? = null
        var elapsed: Long? = null
        for (layout in layouts) {
            val texts = runCatching {
                val pending = ArrayDeque<View>()
                pending.add(layout.apply(context, FrameLayout(context)))
                buildList {
                    repeat(64) {
                        val view = pending.removeFirstOrNull() ?: return@buildList
                        if (view.visibility != View.VISIBLE) return@repeat
                        (view as? TextView)?.text?.toString()?.trim()
                            ?.takeIf { it.isNotEmpty() && it.length <= 160 }?.let(::add)
                        if (view is ViewGroup) {
                            for (i in 0 until minOf(view.childCount, 64 - pending.size)) pending.add(view.getChildAt(i))
                        }
                    }
                }
            }.getOrDefault(emptyList())
            status = status ?: texts.firstOrNull(::isRecordingLayoutStatus)
            elapsed = elapsed ?: texts.firstNotNullOfOrNull { text ->
                ClockScreenParser.parse(elapsedLabel.replaceFirst(text, ""))
                    ?: ClockScreenParser.find(text.takeIf(::isRecordingLayoutStatus))
            }
            if (status != null && elapsed != null) break
        }
        return if (status != null || elapsed != null) RecorderLayout(status, elapsed) else null
    }

    private fun parseCall(context: Context, sbn: StatusBarNotification, title: String): CallInfo? {
        val n = sbn.notification
        val ex = n.extras
        val ticking = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) && n.`when` > 0
        // CallStyle (Android 12+) кладёт кнопки в extras, у остальных звонилок ищем по подписи на языке телефона;
        // «Присоединиться» и «Отключиться» — у звонков в Discord и похожих приложениях
        var answer = pending(ex, "android.answerIntent")
        var decline = pending(ex, "android.declineIntent")
        var hangUp = pending(ex, "android.hangUpIntent")
        n.actions?.forEach { a ->
            val t = a.title?.toString()?.lowercase().orEmpty()
            when {
                answer == null && (AnswerWords.any { it in t } || JoinWords.any { it in t }) -> answer = a.actionIntent
                decline == null && DeclineWords.any { it in t } -> decline = a.actionIntent
                hangUp == null && (HangUpWords.any { it in t } || LeaveWords.any { it in t }) -> hangUp = a.actionIntent
            }
        }
        // Идёт разговор: системный отсчёт или постоянное уведомление с кнопкой «Завершить» и без «Ответить»
        val ongoing = ticking || (n.flags and Notification.FLAG_ONGOING_EVENT != 0 && hangUp != null && answer == null)
        val incoming = !ongoing && answer != null
        if (!incoming && !ongoing) return null

        val (name, personIcon) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val person = runCatching { ex.getParcelable<Person>(Notification.EXTRA_CALL_PERSON) }.getOrNull()
            (person?.name?.toString()?.takeIf { it.isNotBlank() } ?: title) to person?.icon
        } else {
            title to null
        }
        val avatar = runCatching {
            val icon = personIcon ?: n.getLargeIcon()
            icon?.loadDrawable(context)?.toBitmap(128, 128)?.asImageBitmap()
        }.getOrNull()
        return CallInfo(
            key = sbn.key,
            pkg = sbn.packageName,
            name = name,
            avatar = avatar,
            incoming = incoming,
            // Без системного отсчёта время разговора идёт с момента, как появилось уведомление
            base = if (ticking) n.`when` else n.`when`.takeIf { it in 1..System.currentTimeMillis() } ?: sbn.postTime,
            postTime = sbn.postTime,
            answer = answer,
            decline = decline ?: hangUp,
            hangUp = hangUp ?: decline,
            open = n.contentIntent,
        )
    }

    /**
     * Звонок в Discord, Zoom, Teams и др.: у них нет категории звонка, поэтому узнаём по кнопкам. Входящий —
     * есть «Принять» («Присоединиться») и «Отклонить»; идёт разговор — постоянное уведомление с «Отключиться»
     * («Выйти», «Завершить»).
     */
    private fun parseVoip(context: Context, sbn: StatusBarNotification, title: String): CallInfo? {
        val n = sbn.notification
        var answer: PendingIntent? = null
        var decline: PendingIntent? = null
        var hangUp: PendingIntent? = null
        n.actions?.forEach { a ->
            val t = a.title?.toString()?.lowercase().orEmpty()
            when {
                answer == null && (AnswerWords.any { it in t } || JoinWords.any { it in t }) -> answer = a.actionIntent
                decline == null && DeclineWords.any { it in t } -> decline = a.actionIntent
                hangUp == null && (HangUpWords.any { it in t } || LeaveWords.any { it in t }) -> hangUp = a.actionIntent
            }
        }
        val ongoingFlag = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        val incoming = answer != null && (decline != null || hangUp != null)
        val talking = !incoming && hangUp != null && ongoingFlag
        if (!incoming && !talking) return null
        val avatar = runCatching { n.getLargeIcon()?.loadDrawable(context)?.toBitmap(128, 128)?.asImageBitmap() }.getOrNull()
        val now = System.currentTimeMillis()
        return CallInfo(
            key = sbn.key,
            pkg = sbn.packageName,
            name = title.ifBlank { appLabel(context, sbn.packageName) },
            avatar = avatar,
            incoming = incoming,
            base = n.`when`.takeIf { it in 1..now } ?: sbn.postTime,
            postTime = sbn.postTime,
            answer = answer,
            decline = decline ?: hangUp,
            hangUp = hangUp ?: decline,
            open = n.contentIntent,
        )
    }

    /** Таймер на паузе или секундомер — по заголовку и каналу; по умолчанию таймер. */
    private fun looksLikeTimer(n: Notification, title: String): Boolean {
        val t = (title + " " + n.channelId.orEmpty()).lowercase()
        return when {
            "секундомер" in t || "stopwatch" in t -> false
            else -> true
        }
    }

    @Suppress("DEPRECATION")
    private fun pending(ex: android.os.Bundle, key: String): PendingIntent? =
        runCatching { ex.getParcelable<PendingIntent>(key) }.getOrNull()

    fun onRemoved(key: String) {
        if (key == nowPlayingKey) {
            nowPlayingKey = null
            lastNowPlaying = null
        }
        Messages.forget(key)
        // Прочитали в самом приложении — из «Истории уведомлений» уходит, а плашка, которую держат дольше, — тоже
        Inbox.remove(key)
        Messages.onRemoved(key)
        LiveParser.forget(key)
        ClockControl.forget(key)
        LiveDebug.forget(key)
        PairlyParser.onRemoved(key)
        GeminiLiveMonitor.onRemoved(key)
        AgyParser.onRemoved(key)
        IslandBus.calls.updateKey(key, null)
        IslandBus.progress.updateKey(key, null)
        IslandBus.chrono.updateKey(key, null)
        IslandBus.live.updateKey(key, null)
        IslandBus.ringingAlarms.update { if (key in it) it - key else it }
    }

    fun icon(context: Context, pkg: String): ImageBitmap? {
        synchronized(icons) {
            icons[pkg]?.let { return it.bitmap }
        }
        val decoded = runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        synchronized(icons) {
            return icons.getOrPut(pkg) { CachedIcon(decoded) }.bitmap
        }
    }

    fun appLabel(context: Context, pkg: String): String {
        synchronized(labelCache) {
            labelCache[pkg]?.let { return it }
        }
        val label = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        synchronized(labelCache) {
            labelCache[pkg] = label
        }
        return label
    }
}

/** Приложения звонков без «звонковой» категории уведомлений: звонок узнаётся по кнопкам. */
object VoipApps {
    private val known = setOf(
        "com.discord",
        "us.zoom.videomeetings",
        "com.microsoft.teams",
        "com.skype.raider",
        "com.google.android.apps.meetings",
        "com.google.android.apps.tachyon",
        "jp.naver.line.android",
        "com.viber.voip",
    )

    fun isVoip(pkg: String) = pkg in known
}

/** Приложения, чьи постоянные уведомления остров показывает как «живые активности». */
object LiveApps {
    private val nav = setOf(
        "com.google.android.apps.maps",
        "ru.yandex.yandexmaps",
        "ru.yandex.yandexnavi",
        "ru.dublgis.dgismobile",
        "com.waze",
        "net.osmand",
        "net.osmand.plus",
        "com.here.app.maps",
        "cz.seznam.mapy",
        "app.organicmaps",
        "com.mapswithme.maps.pro",
    )
    private val ride = setOf(
        "ru.yandex.taxi",
        "com.yandex.go",
        "com.ubercab",
        "ee.mtakso.client",
        "ru.citymobil",
        "sinet.startup.indriver",
        "com.lyft.android",
    )
    private val delivery = setOf(
        "ru.yandex.eda",
        "ru.foodfox.client",
        "ru.samokat.app",
        "ru.instamart",
        "ru.sbermarket",
        "com.deliveryclub",
        "com.ubercab.eats",
        "ru.ozon.app.android",
        "com.wildberries.ru",
        "ru.beru.android",
    )

    fun kind(pkg: String, category: String?): LiveKind? = when {
        pkg in nav || category == Notification.CATEGORY_NAVIGATION -> LiveKind.NAV
        pkg in ride -> LiveKind.RIDE
        pkg in delivery -> LiveKind.DELIVERY
        else -> null
    }
}

/**
 * Подписи кнопок звонка на разных языках: остров смотрят во Вьетнаме, Индонезии, Таиланде, Бразилии,
 * Латинской Америке и не только — без них ответить и сбросить из острова там не получалось.
 */
private val AnswerWords = listOf(
    "ответ", "принять", "жауап", "қабылдау", "answer", "accept", "trả lời", "nghe", "jawab", "terima", "angkat", "contestar", "responder",
    "atender", "aceptar", "aceitar", "รับสาย", "cevapla", "yanıtla", "kabul", "annehmen", "répondre", "rispondi", "accetta",
    "odbierz", "відповісти", "прийняти", "sagutin", "接听", "接聽", "応答", "응답", "받기",
)
private val DeclineWords = listOf(
    "отклон", "сброс", "қабылдамау", "бас тарту", "decline", "reject", "dismiss", "từ chối", "tolak", "rechazar", "recusar", "rejeitar", "ปฏิเสธ",
    "reddet", "ablehnen", "refuser", "rifiuta", "odrzuć", "відхилити", "tanggihan", "拒接", "拒絕", "拒否", "거절",
)
private val HangUpWords = listOf(
    "заверш", "положить", "hang", "end call", "kết thúc", "gác máy", "akhiri", "colgar", "finalizar", "desligar",
    "encerrar", "วางสาย", "kapat", "auflegen", "beenden", "raccrocher", "riaggancia", "zakończ", "завершити", "ibaba",
    "挂断", "掛斷", "終了", "종료", "аяқтау",
)

/** «Присоединиться» к звонку (Discord и др.) — как «Принять» */
private val JoinWords = listOf("join", "присоедин", "gabung", "entrar", "participar", "қосылу", "beitreten", "rejoindre", "unirse")

/** «Отключиться», «Выйти» из звонка (Discord, Zoom и др.) — как «Завершить» */
private val LeaveWords = listOf(
    "disconnect", "leave", "отключ", "выйти", "покинуть", "putus", "keluar", "tinggalkan", "desconectar", "sair", "ажырату", "шығу",
    "trennen", "verlassen", "quitter", "salir",
)

internal fun parsePixelNowPlaying(pkg: String, ongoing: Boolean, title: String?): String? {
    if (pkg != "com.google.android.as" || !ongoing) return null
    val cleaned = title?.trim()?.takeIf { it.length in 3..120 } ?: return null
    return cleaned.takeIf { " by " in it || " — " in it || " - " in it || " • " in it }
}
