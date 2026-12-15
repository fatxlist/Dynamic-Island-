package com.akira.island.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.service.notification.StatusBarNotification
import com.akira.island.R
import com.akira.island.core.GeminiLiveState
import com.akira.island.core.GeminiLiveStatus
import com.akira.island.core.GeminiTaskKind
import com.akira.island.core.GeminiTaskState
import com.akira.island.core.IslandBus
import com.akira.island.core.Notice
import com.akira.island.core.NoticeStyle
import com.akira.island.core.tr
import com.akira.island.data.SettingsRepo
import com.akira.island.island.Ios
import com.akira.island.island.resolveGeminiPalette
import java.util.concurrent.ConcurrentHashMap

internal fun parseGeminiLiveFields(
    pkg: String,
    channelId: String?,
    ongoing: Boolean,
    title: String,
    text: String,
    actionTitles: List<String>,
): GeminiLiveStatus? {
    if (!ongoing) return null
    if (pkg != GeminiLiveMonitor.PKG_BARD && pkg != GeminiLiveMonitor.PKG_GSA) return null

    val chan = channelId?.lowercase().orEmpty()
    val t = title.lowercase()
    val b = text.lowercase()
    val actions = actionTitles.map { it.lowercase() }

    val mentionsGeminiLive = "gemini live" in t || "gemini live" in b || "gemini live" in chan
    val hasLiveWord = Regex("""\blive\b""").containsMatchIn(t) ||
        Regex("""\blive\b""").containsMatchIn(b) ||
        "live" in chan
    val hasGemini = "gemini" in t || "gemini" in b || "gemini" in chan || pkg == GeminiLiveMonitor.PKG_BARD
    val hasVoiceActions = actions.any { a ->
        "end" in a || "stop" in a || "hang up" in a || "mute" in a || "pause" in a || "resume" in a ||
            "заверш" in a || "пауз" in a || "продолж" in a || "микроф" in a || "отключ" in a
    }
    val hasLiveCue = "listening" in t || "listening" in b || "speaking" in t || "speaking" in b ||
        "слуша" in t || "слуша" in b || "говор" in t || "говор" in b ||
        "on hold" in t || "on hold" in b || "на пауз" in t || "на пауз" in b

    if (!mentionsGeminiLive && !(hasGemini && (hasLiveWord || hasLiveCue || hasVoiceActions))) {
        return null
    }

    val isPaused = "paused" in t || "paused" in b || "on hold" in t || "on hold" in b ||
        "на пауз" in t || "на пауз" in b ||
        actions.any { "resume" in it || "unmute" in it || "продолж" in it || "вкл" in it }
    val isSpeaking = "speaking" in t || "speaking" in b || "говор" in t || "говор" in b

    return when {
        isPaused -> GeminiLiveStatus.PAUSED
        isSpeaking -> GeminiLiveStatus.SPEAKING
        else -> GeminiLiveStatus.LISTENING
    }
}

internal fun parseGeminiTaskFields(
    pkg: String,
    channelId: String?,
    ongoing: Boolean,
    title: String,
    text: String,
    progress: Int,
    max: Int,
    indeterminate: Boolean,
): GeminiTaskKind? {
    if (pkg != GeminiLiveMonitor.PKG_BARD && pkg != GeminiLiveMonitor.PKG_GSA) return null
    val chan = channelId?.lowercase().orEmpty()
    val t = title.lowercase()
    val b = text.lowercase()
    val combined = "$t\n$b\n$chan"
    val mentionsResearch = "deep research" in combined || "исследован" in combined || "research report" in combined
    if (mentionsResearch) return GeminiTaskKind.DEEP_RESEARCH
    val mentionsAudioOverview = "audio overview" in combined || "аудиообзор" in combined || "аудиопересказ" in combined
    if (mentionsAudioOverview) return GeminiTaskKind.AUDIO_OVERVIEW
    val mentionsGen = "veo" in combined || "imagen" in combined || "generating" in combined ||
        "creating image" in combined || "creating video" in combined ||
        "генерир" in combined || "создаёт" in combined || "создает" in combined || "обрабатыва" in combined
    val hasGeminiMarker = pkg == GeminiLiveMonitor.PKG_BARD || "gemini" in combined
    if (!hasGeminiMarker) return null
    if (mentionsGen) return GeminiTaskKind.GENERATION
    if (indeterminate || (max > 0 && progress < max)) return GeminiTaskKind.BACKGROUND
    return if (pkg == GeminiLiveMonitor.PKG_BARD && ongoing) GeminiTaskKind.BACKGROUND else null
}

internal fun isGeminiReminderConfirmation(
    pkg: String,
    ongoing: Boolean,
    title: String,
    text: String,
): Boolean {
    if (ongoing) return false
    if (pkg != GeminiLiveMonitor.PKG_BARD && pkg != GeminiLiveMonitor.PKG_GSA) return false
    val combined = "${title.lowercase()}\n${text.lowercase()}"
    if (pkg == GeminiLiveMonitor.PKG_GSA && "gemini" !in combined && "assistant" !in combined && "ассистент" !in combined) {
        return false
    }
    return listOf(
        "reminder set", "task added", "saved to tasks", "added to tasks",
        "timer set", "alarm set",
        "напоминание создан", "напоминание добав", "задача добав", "сохранено в задач",
        "таймер установ", "будильник установ",
    ).any { it in combined }
}

object GeminiLiveMonitor {
    const val PKG_BARD = "com.google.android.apps.bard"
    const val PKG_GSA = "com.google.android.googlequicksearchbox"
    @Volatile
    internal var lastNotifStatus: GeminiLiveStatus? = null
    private val activeTaskKeys = ConcurrentHashMap<String, String>()

    fun onPosted(context: Context, sbn: StatusBarNotification, initial: Boolean = false): Boolean {
        if (!SettingsRepo.current.cardGemini) {
            if (IslandBus.geminiLive.value?.key == sbn.key) {
                lastNotifStatus = null
                IslandBus.geminiLive.value = null
            }
            if (IslandBus.geminiTask.value?.key == sbn.key) {
                activeTaskKeys.remove(sbn.key)
                IslandBus.geminiTask.value = null
            }
            return false
        }
        val n = sbn.notification ?: return false
        val ex = n.extras ?: return false
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))
            ?.toString()?.trim().orEmpty()
        val actions = n.actions.orEmpty().filter { it.actionIntent != null }
        val rawStatus = parseGeminiLiveFields(
            pkg = sbn.packageName,
            channelId = n.channelId,
            ongoing = ongoing,
            title = title,
            text = text,
            actionTitles = actions.mapNotNull { it.title?.toString() },
        )
        if (rawStatus != null) {
            lastNotifStatus = rawStatus
            val status = GeminiAssistantMonitor.syncLiveStatus(rawStatus)
            var pauseOrMute: PendingIntent? = null
            var stop: PendingIntent? = null
            for (a in actions) {
                val label = a.title?.toString()?.lowercase().orEmpty()
                when {
                    stop == null && ("end" in label || "stop" in label || "hang up" in label ||
                        "close" in label || "заверш" in label || "выйт" in label || "отключ" in label) -> {
                        stop = a.actionIntent
                    }
                    pauseOrMute == null && ("pause" in label || "resume" in label || "hold" in label ||
                        "mute" in label || "unmute" in label || "mic" in label ||
                        "пауз" in label || "продолж" in label || "микроф" in label) -> {
                        pauseOrMute = a.actionIntent
                    }
                }
            }

            val defaultSubtitle = when (status) {
                GeminiLiveStatus.LISTENING -> tr("Слушает…", "Listening…")
                GeminiLiveStatus.SPEAKING -> tr("Отвечает…", "Speaking…")
                GeminiLiveStatus.PAUSED -> tr("На паузе", "Paused")
            }
            val existing = IslandBus.geminiLive.value
            val startedAt = n.`when`.takeIf { it in 1..System.currentTimeMillis() }
                ?: existing?.takeIf { it.key == sbn.key }?.startedAt
                ?: sbn.postTime

            IslandBus.geminiLive.value = GeminiLiveState(
                key = sbn.key,
                pkg = sbn.packageName,
                title = title.ifBlank { "Gemini Live" },
                subtitle = text.ifBlank { defaultSubtitle },
                status = status,
                startedAt = startedAt,
                postTime = sbn.postTime,
                pauseOrMute = pauseOrMute,
                stop = stop,
                open = n.contentIntent,
                icon = NotificationParser.icon(context, sbn.packageName),
            )
            return true
        }
        if (IslandBus.geminiLive.value?.key == sbn.key) {
            lastNotifStatus = null
            IslandBus.geminiLive.value = null
        }

        if (SettingsRepo.current.geminiTasks) {
            val progressMax = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
            val progressVal = ex.getInt(Notification.EXTRA_PROGRESS, 0)
            val indeterminate = ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
            val taskKind = parseGeminiTaskFields(
                pkg = sbn.packageName,
                channelId = n.channelId,
                ongoing = ongoing,
                title = title,
                text = text,
                progress = progressVal,
                max = progressMax,
                indeterminate = indeterminate,
            )
            val isInProgress = ongoing || indeterminate || (progressMax > 0 && progressVal < progressMax)
            if (taskKind != null && isInProgress) {
                val stopIntent = actions.firstOrNull { a ->
                    val label = a.title?.toString()?.lowercase().orEmpty()
                    "stop" in label || "cancel" in label || "отмен" in label || "останов" in label
                }?.actionIntent
                val existingTask = IslandBus.geminiTask.value
                val startedAt = n.`when`.takeIf { it in 1..System.currentTimeMillis() }
                    ?: existingTask?.takeIf { it.key == sbn.key }?.startedAt
                    ?: sbn.postTime
                val cleanTitle = title.ifBlank {
                    when (taskKind) {
                        GeminiTaskKind.DEEP_RESEARCH -> "Deep Research"
                        GeminiTaskKind.GENERATION -> tr("Генерация Gemini", "Gemini Generation")
                        GeminiTaskKind.AUDIO_OVERVIEW -> "Audio Overview"
                        GeminiTaskKind.BACKGROUND -> "Gemini"
                    }
                }
                activeTaskKeys[sbn.key] = cleanTitle
                IslandBus.geminiTask.value = GeminiTaskState(
                    key = sbn.key,
                    pkg = sbn.packageName,
                    kind = taskKind,
                    title = cleanTitle,
                    subtitle = text,
                    progress = progressVal,
                    max = progressMax,
                    indeterminate = indeterminate,
                    playing = false,
                    startedAt = startedAt,
                    postTime = sbn.postTime,
                    open = n.contentIntent,
                    stop = stopIntent,
                    icon = NotificationParser.icon(context, sbn.packageName),
                )
                return true
            }
            val finishedTitle = activeTaskKeys.remove(sbn.key)
            if (finishedTitle != null) {
                if (IslandBus.geminiTask.value?.key == sbn.key) {
                    IslandBus.geminiTask.value = null
                }
                if (!initial && !ongoing) {
                    IslandBus.post(
                        Notice(
                            title = tr("Готово · Gemini", "Done · Gemini"),
                            state = title.ifBlank { finishedTitle },
                            icon = Ios.load(context, R.drawable.ic_gemini),
                            tint = resolveGeminiPalette(context).primary,
                            style = NoticeStyle.WIDE,
                            openPkg = sbn.packageName,
                            openIntent = n.contentIntent,
                        ),
                    )
                    return true
                }
            }
            if (!initial && isGeminiReminderConfirmation(sbn.packageName, ongoing, title, text)) {
                IslandBus.post(
                    Notice(
                        title = title.ifBlank { "Gemini" },
                        state = text.takeIf { it.isNotBlank() && it != title },
                        icon = Ios.load(context, R.drawable.ic_gemini),
                        tint = resolveGeminiPalette(context).primary,
                        style = NoticeStyle.PILL,
                        openPkg = sbn.packageName,
                        openIntent = n.contentIntent,
                    ),
                )
                return true
            }
        }
        return false
    }

    fun onRemoved(key: String) {
        if (IslandBus.geminiLive.value?.key == key) {
            lastNotifStatus = null
            IslandBus.geminiLive.value = null
        }
        activeTaskKeys.remove(key)
        if (IslandBus.geminiTask.value?.key == key) {
            IslandBus.geminiTask.value = null
        }
    }
}
