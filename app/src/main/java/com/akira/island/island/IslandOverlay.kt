package com.akira.island.island

import com.akira.island.data.CompactTrackInfo
import com.akira.island.data.PlayerStyle
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.updateTransition
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.akira.island.core.BatteryInfo
import com.akira.island.core.ChronoInfo
import com.akira.island.core.Controls
import com.akira.island.core.IslandBus
import com.akira.island.core.Lyrics
import com.akira.island.core.NoticeStyle
import com.akira.island.core.RecordingKind
import com.akira.island.core.Tints
import com.akira.island.core.tr
import com.akira.island.core.trf
import com.akira.island.data.usesCardSurface
import com.akira.island.data.BubbleSide
import com.akira.island.data.Elasticity
import com.akira.island.data.MessageStyle
import com.akira.island.data.ExpandStyle
import com.akira.island.data.IslandMaterial
import com.akira.island.data.IslandSettings
import com.akira.island.data.SettingsRepo
import com.akira.island.data.shouldTimeOutIdle
import com.akira.island.data.shouldUpdateDeadlines
import com.akira.island.core.AgyPhase
import com.akira.island.core.GeminiLiveStatus
import com.akira.island.core.GeminiPhase
import com.akira.island.data.GeminiPowerMode
import com.akira.island.data.TapAction
import com.akira.island.service.CallMonitor
import com.akira.island.service.NavScreen
import com.akira.island.service.Inbox
import com.akira.island.service.PayMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sqrt

/** Пример активности для подбора ширины: стрелка направо и «300 м». */
private val WidthDemo = com.akira.island.core.LiveInfo(
    key = "width-demo", pkg = "", kind = com.akira.island.core.LiveKind.NAV, title = "", text = "", sub = "",
    icon = null, art = null, postTime = 0L, open = null, distance = tr("300 м", "300 m"), turn = com.akira.island.core.Turn.RIGHT,
)

/** Цвет острова на экране «Размер и положение»: его нужно спрятать под вырезом камеры. */
val CalibrationRed = Color(0xFFFF6B6B)

/** Запас вокруг острова в окне: под тень, «желе» и пузырь. */
const val ISLAND_PAD_DP = 12

private data class Frame(
    val activityId: String,
    val expanded: Boolean,
    val packageName: String?,
    val presentation: String?,
)

private fun Act.motionFrame(expanded: Boolean): Frame {
    val presentation = when (this) {
        is Act.NoticeA -> n.style.name
        is Act.LiveA -> l.kind.name
        is Act.ChronoA -> c.recordingKind?.name ?: if (c.countDown) "countdown" else "stopwatch"
        is Act.CallA -> if (c.incoming) "incoming" else "active"
        is Act.TimerA -> if (t.ringing) "ringing" else null
        else -> null
    }
    return Frame(id, expanded, pkg, presentation)
}

@Composable
private fun sceneActivity(frame: Frame, target: Frame, activity: Act): Act {
    val last = remember(frame) { arrayOf(activity) }
    if (frame == target) {
        SideEffect { last[0] = activity }
        return activity
    }
    return last[0]
}

@Composable
fun IslandOverlay(
    onBodyBounds: (Rect) -> Unit = {},
    onBubbleBounds: (Rect) -> Unit = {},
    onBackdropShape: ((BackdropGeometry) -> Unit)? = null,
    onBackdropSampler: (((() -> Unit)?) -> Unit)? = null,
    onIdleNetworkVisible: ((Boolean) -> Unit)? = null,
    rotation: Int = 0,
    onContentVisible: ((Boolean) -> Unit)? = null,
    onBackdropMotion: ((Boolean) -> Unit)? = null,
) {
    val saved by SettingsRepo.state.collectAsState()
    val powerSave by IslandBus.powerSave.collectAsState()
    // В энергосбережении Android с «Экономией заряда» остров обходится без живых эффектов
    val s = remember(saved, powerSave) { saved.forPowerSave(powerSave) }
    val media by IslandBus.media.collectAsState()
    val progress by IslandBus.progress.collectAsState()
    val chrono by IslandBus.chrono.collectAsState()
    val calls by IslandBus.calls.collectAsState()
    val live by IslandBus.live.collectAsState()
    val torch by IslandBus.torch.collectAsState()
    val timer by IslandBus.timer.collectAsState()
    val stopwatch by IslandBus.stopwatch.collectAsState()
    val notice by IslandBus.notice.collectAsState()
    val battery by IslandBus.batterySummary.collectAsState(
        initial = IslandBus.battery.value.let { com.akira.island.core.BatteryInfo(it.level, it.charging) },
    )
    val foreground by IslandBus.foregroundPackage.collectAsState()
    val expanded by IslandBus.expanded.collectAsState()
    val focus by IslandBus.focus.collectAsState()
    val pinned by IslandBus.pinnedActivity.collectAsState()
    val calibrating by IslandBus.calibrating.collectAsState()
    val nextAlarm by IslandBus.nextAlarm.collectAsState()
    val egg by IslandBus.egg.collectAsState()
    val payReady by IslandBus.payReady.collectAsState()
    val inbox by IslandBus.inbox.collectAsState()
    val hotspot by com.akira.island.service.HotspotMonitor.state.collectAsState()
    val shadeOpen by IslandBus.shadeOpen.collectAsState()
    // Будильник появляется в острове за 12 часов и уходит, когда прозвенел: просыпаемся ровно в эти два момента,
    // а не каждые полминуты. Пока телефон спит, ожидание стоит — поэтому со включением экрана пересчитываем
    val screenOn by IslandBus.screenOn.collectAsState()
    val displayState by IslandBus.displayState.collectAsState()
    // Off and on can be conflated while the overlay is not drawing. A wake still resets wall-clock delays.
    val wakeRevision by IslandBus.screenWakeRevision.collectAsState()
    val updateDeadlines = shouldUpdateDeadlines(screenOn, displayState, s.hideOnAod)
    var alarmNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(nextAlarm, wakeRevision, updateDeadlines) {
        if (!updateDeadlines) return@LaunchedEffect
        val at = nextAlarm?.triggerAt ?: return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            alarmNow = now
            val next = when {
                now < at - ALARM_LEAD_MS -> at - ALARM_LEAD_MS
                now < at -> at
                else -> break
            }
            delay(next - now + 50)
        }
    }

    // Обратный отсчёт из чужого уведомления, дошедший до нуля, уходит через 3 секунды, а не висит «00:00».
    // Просыпаемся ровно к этому моменту; пока экран погашен, ожидание стоит — со включением пересчитываем
    var chronoNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(chrono, wakeRevision, updateDeadlines) {
        if (!updateDeadlines) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            chronoNow = now
            val next = chrono.values.filter { it.countDown && it.pausedMs == null }
                .map { it.base + ChronoInfo.DONE_MS }.filter { it >= now }.minOrNull() ?: break
            delay(next - now + 50)
        }
    }
    val chronoActive = remember(chrono, chronoNow) { chrono.values.filterNot { it.finished(chronoNow) } }

    // «История уведомлений»: уведомление уходит из острова ровно к своему сроку; пока экран погашен, ожидание
    // стоит — со включением экрана пересчитываем. Выключили историю — список очищается
    LaunchedEffect(inbox, wakeRevision, updateDeadlines, s.historyMinutes) {
        if (s.historyMinutes == 0) {
            Inbox.clear()
            return@LaunchedEffect
        }
        if (!updateDeadlines) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            Inbox.prune(now)
            val next = Inbox.nextExpiry(now) ?: break
            delay(next + 50)
        }
    }

    // Пробная «живая активность» исчезает по времени, даже если таймер удаления не сработал (сон телефона)
    val expirations = remember(live) { live.values.map { it.expiresAt }.filter { it > 0 }.distinct().sorted() }
    var wallNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expirations, wakeRevision, updateDeadlines) {
        if (!updateDeadlines || expirations.isEmpty()) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            wallNow = now
            val next = expirations.firstOrNull { it > now } ?: break
            delay(next - now)
        }
    }
    // Навигатор, у которого в уведомлении пусто, дополняется тем, что видно на его экране
    val screenNav by NavScreen.data.collectAsState()
    val liveActive = remember(live, wallNow, screenNav) {
        val merged = live.values.filter { it.expiresAt == 0L || wallNow < it.expiresAt }
            .map { NavScreen.merge(it, screenNav[it.pkg]) }
        merged + screenNav.values.filter { sn -> sn.distance != null && merged.none { it.pkg == sn.pkg } }.map(NavScreen::synthetic)
    }

    val call = remember(s.cardCall, calls) {
        if (!s.cardCall) null else {
            val tel = calls[CallMonitor.KEY]
            val fromApp = calls.filterKeys { it != CallMonitor.KEY }.values.maxByOrNull { it.postTime }
            when {
                fromApp == null -> tel
                tel == null -> fromApp
                // У звонилки богаче карточка (имя, фото, кнопки), а состояние надёжнее у телефона
                else -> fromApp.copy(
                    incoming = tel.incoming,
                    base = if (!tel.incoming && fromApp.incoming) tel.base else fromApp.base,
                    avatar = fromApp.avatar ?: tel.avatar,
                )
            }
        }
    }
    // Смахнутый входящий не показываем, пока звонит (сбрасывает служба, когда звонить перестали)
    val callHidden by IslandBus.callHidden.collectAsState()
    val geminiOverlay by IslandBus.geminiOverlay.collectAsState()
    val geminiLive by IslandBus.geminiLive.collectAsState()
    val geminiTask by IslandBus.geminiTask.collectAsState()
    val pairly by IslandBus.pairly.collectAsState()
    val agyAgent by IslandBus.agyAgent.collectAsState()
    val pulse by IslandBus.chargingPulse.collectAsState()
    val charging = chargingActivity(
        battery, sticky = s.cardCharging && !s.chargingBrief, expanded = expanded,
        pulse = pulse?.takeIf { screenOn && it.isCurrent(SystemClock.elapsedRealtime()) },
    )
    LaunchedEffect(expanded) {
        if (expanded) IslandBus.chargingPulse.value = null
    }
    val acts = remember(
        call, callHidden, notice, s, foreground, timer, payReady, torch,
        liveActive, stopwatch, chronoActive, media, progress, hotspot,
        charging, inbox, nextAlarm, alarmNow, focus, pinned,
        geminiOverlay, geminiLive, geminiTask, pairly, agyAgent,
    ) {
        buildList {
            // Входящий звонок важнее всего, как на iPhone
            if (call != null && call.incoming && !callHidden) add(Act.CallA(call))
            val hideClutter = s.cardGemini && geminiOverlay != null && s.geminiPowerMode == GeminiPowerMode.HIDE_CLUTTER
            if (!hideClutter) {
                notice?.let { n ->
                    // Hide only the presentation while its source is in front. Do not cancel the Android
                    // notification or remove history; returning before expiry can show the banner again.
                    val source = n.message?.pkg ?: n.live?.pkg ?: n.openPkg ?: n.alarm?.pkg
                    if (!s.hideWhenSourceOpen || source == null || source != foreground) add(Act.NoticeA(n))
                }
            }

            val persistent = mutableListOf<Act>()
            val t = timer
            if (t != null && t.ringing) persistent += Act.TimerA(t)
            // Оплата телефоном — пока ждём терминал, она главнее остального
            payReady?.let { persistent += Act.PayA(it) }
            if (call != null && !call.incoming) persistent += Act.CallA(call)
            if (s.cardGemini && geminiOverlay != null && s.geminiPowerMode != GeminiPowerMode.AURA_ONLY) {
                persistent += Act.GeminiOverlayA(geminiOverlay!!)
            }
            if (s.cardGemini && geminiLive != null) persistent += Act.GeminiLiveA(geminiLive!!)
            if (s.cardGemini && s.geminiTasks && geminiTask != null) persistent += Act.GeminiTaskA(geminiTask!!)
            if (s.cardAgy && agyAgent != null && foreground != agyAgent!!.pkg) persistent += Act.AgyAgentA(agyAgent!!)
            if (torch.on && s.cardTorch) persistent += Act.TorchA(torch)
            if (t != null && !t.ringing) persistent += Act.TimerA(t)
            if (s.cardLive) liveActive.maxByOrNull { it.postTime }?.let { persistent += Act.LiveA(it) }
            if (s.cardPairly && pairly != null) persistent += Act.PairlyA(pairly!!)
            stopwatch?.let { persistent += Act.StopwatchA(it) }
            chronoActive.filter { if (it.recording) s.cardRecording else s.cardTimer }
                .maxByOrNull { it.postTime }?.let { persistent += Act.ChronoA(it) }
            val m = media
            if (s.cardMedia && m != null && !(s.hideWhenPlayerOpen && foreground == m.pkg)) {
                val at = if (s.preferMusic && (m.playing || m.loading)) persistent.indexOfFirst {
                    it !is Act.PayA && it !is Act.CallA && !(it is Act.TimerA && it.t.ringing)
                }.let { if (it < 0) persistent.size else it } else persistent.size
                persistent.add(at, Act.MediaA(m))
            }
            if (s.cardProgress) groupedProgress(progress.values.toList())?.let { persistent += Act.ProgressA(it) }
            if (s.evHotspot && hotspot.enabled == true) persistent += Act.HotspotA(hotspot)
            // «Только при подключении» — зарядка не занимает остров всё время, пока телефон заряжается
            if (charging != null && !charging.brief) persistent += charging
            if (s.historyMinutes != 0 && inbox.isNotEmpty()) persistent += Act.InboxA(inbox)
            // Ожидающий будильник остаётся доступен в пузырьке, не занимая основную капсулу.
            val alarm = nextAlarm
            if (s.cardAlarm && alarm != null && alarm.triggerAt - alarmNow in 1..ALARM_LEAD_MS) persistent += Act.AlarmA(alarm)

            if (s.hideWhenSourceOpen) persistent.removeAll {
                it.pkg != null && it.pkg == foreground && (it as? Act.ChronoA)?.c?.recordingKind != RecordingKind.VOICE
            }

            // Выбранная активность выходит вперёд, но звонящий таймер всегда главный
            val ringing = (persistent.firstOrNull() as? Act.TimerA)?.t?.ringing == true || call?.incoming == true
            val selected = focus ?: pinned.takeIf { s.bubble && s.bubbleGestures }
            val i = persistent.indexOfFirst { it.id == selected }
            if (i > 0 && !ringing) persistent.add(0, persistent.removeAt(i))
            addAll(persistent)
        }
    }

    // Пока двигают ползунок «Ширина с активностью», на острове пример: стрелка и метры
    val previewUntil by IslandBus.widthPreviewUntil.collectAsState()
    var previewNow by remember { mutableLongStateOf(0L) }
    LaunchedEffect(previewUntil) {
        while (true) {
            previewNow = android.os.SystemClock.elapsedRealtime()
            if (previewNow >= previewUntil) break
            delay(250)
        }
    }
    val previewing = previewNow < previewUntil

    // Во время подгонки размера показываем только пустую красную капсулу
    val primary = when {
        calibrating || s.collapseOnShade && shadeOpen -> Act.Idle
        previewing -> Act.LiveA(WidthDemo)
        else -> primaryWithPendingAlarm(acts, expanded, focus).let { main ->
            if (main is Act.Idle && charging?.brief == true) charging else main
        }
    }
    val incoming = (primary as? Act.CallA)?.c?.incoming == true
    // Вторая активность — кружком рядом, если его не выключили в «Поведении»
    val secondary = if (!s.bubble || primary.transient || incoming || calibrating || s.collapseOnShade && shadeOpen) null
    else secondaryWithPendingAlarm(acts, primary)
        ?: charging?.takeIf { it.brief && primary !is Act.ChargingA }
    val showExpanded = expanded && !primary.transient && !incoming && !calibrating && !(s.collapseOnShade && shadeOpen)
    val h = s.heightDp.dp

    // Пузырь уходит с анимацией, поэтому помним последнюю активность в нём
    val lastSecondary = remember { arrayOfNulls<Act>(1) }
    if (secondary != null) lastSecondary[0] = secondary
    val bubbleVisible = secondary != null && !showExpanded
    // Место под пузырь читается при измерении: кадр анимации не пересобирает остров
    val slot = animateDpAsState(
        if (bubbleVisible) compactCapsuleHeight(primary, s) + ISLANDCN_SPLIT_GAP_DP.dp else 0.dp,
        islandTransitionSpec(s, if (bubbleVisible) IslandTransitionKind.SPLIT else IslandTransitionKind.UNSPLIT),
        label = "slot",
    )

    val pinAvailable = pinned != null && acts.any { it.id == pinned && !it.transient }
    LaunchedEffect(pinned, pinAvailable, s.bubble, s.bubbleGestures) {
        if (pinned != null && (!pinAvailable || !s.bubble || !s.bubbleGestures)) IslandBus.pinnedActivity.value = null
    }

    // Раскрытая активность пропала (музыку закрыли, таймер отменили) — сворачиваемся, а не показываем часы
    val focusGone = expanded && focus != null && focus != Act.Idle.id && acts.none { it.id == focus }
    LaunchedEffect(focusGone) { if (focusGone) Controls.collapse() }

    // «Сворачивать раскрытый остров»: если его столько секунд не трогают, он сворачивается сам
    LaunchedEffect(showExpanded, s.autoCollapseSec) {
        val limit = s.autoCollapseSec * 1000L
        if (!showExpanded || limit <= 0) return@LaunchedEffect
        val opened = SystemClock.elapsedRealtime()
        while (true) {
            val idle = SystemClock.elapsedRealtime() - maxOf(opened, IslandBus.lastTouch)
            if (idle >= limit) break
            delay(limit - idle)
        }
        Controls.collapse()
    }

    val keyguard by IslandBus.keyguard.collectAsState()
    val autoHideEligible = shouldTimeOutIdle(s, primary is Act.Idle && secondary == null, showExpanded, calibrating, screenOn, keyguard, shadeOpen)
    var idleTimedOut by remember { mutableStateOf(false) }
    var idleWakeRevision by remember { mutableLongStateOf(0L) }
    LaunchedEffect(autoHideEligible, s.idleHideSec, idleWakeRevision) {
        idleTimedOut = false
        if (!autoHideEligible) return@LaunchedEffect
        val started = SystemClock.elapsedRealtime()
        val timeout = s.idleHideSec.coerceIn(1, 300) * 1000L
        // Sleep to the deadline; touches extend it without a polling loop.
        while (true) {
            val remaining = timeout - (SystemClock.elapsedRealtime() - maxOf(started, IslandBus.lastTouch))
            if (remaining <= 0) break
            delay(remaining)
        }
        idleTimedOut = true
    }
    val timedHidden = autoHideEligible && idleTimedOut
    // Explicitly hiding the empty capsule retains its previous non-interactive behavior.
    val hidden = timedHidden || s.hideIdle && primary is Act.Idle && secondary == null && !showExpanded && !calibrating && !(s.evLock && keyguard)
    if (onContentVisible != null) {
        DisposableEffect(!hidden) {
            onContentVisible(!hidden)
            onDispose { onContentVisible(false) }
        }
    }
    val idleRateVisible = s.idleNetworkRate && !hidden && !showExpanded && !keyguard && !calibrating &&
        !(s.collapseOnShade && shadeOpen) && primary is Act.Idle
    if (onIdleNetworkVisible != null) {
        DisposableEffect(idleRateVisible) {
            onIdleNetworkVisible(idleRateVisible)
            onDispose { onIdleNetworkVisible(false) }
        }
    }
    val wakeBounds = remember { mutableStateOf(Rect.Zero) }

    // Спрятанный остров не ловит касания, даже пока уходит
    if (hidden) {
        SideEffect {
            onBodyBounds(if (timedHidden) wakeBounds.value else Rect.Zero)
            onBubbleBounds(Rect.Zero)
        }
    }
    val hiddenNow = rememberUpdatedState(hidden)
    val timedHiddenNow = rememberUpdatedState(timedHidden)

    // Где остров в окне — вокруг него рисуются эффекты пасхалки
    val body = remember { mutableStateOf(Rect.Zero) }
    val onBody = remember(onBodyBounds) {
        { r: Rect ->
            body.value = r
            onBodyBounds(if (hiddenNow.value) { if (timedHiddenNow.value) wakeBounds.value else Rect.Zero } else r)
        }
    }
    val onBubble = remember(onBubbleBounds) { { r: Rect -> onBubbleBounds(if (hiddenNow.value) Rect.Zero else r) } }
    val eggOn = egg && !calibrating

    // Остров меряется по своему размеру, а не по окну, и стоит сверху по центру окна
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Оплата: волны NFC и вспышка успеха вокруг острова, как в ролике
        if (!calibrating) PayEffects(primary, { body.value }, s)
        // Пасхалка: свечение за островом, вспышки и звёзды поверх
        if (eggOn) EggGlow { body.value }
        // «Скрывать пустой остров»: он не пропадает рывком, а уходит в камеру и выходит из неё
        val top = TransformOrigin(0.5f, 0f)
        val nonTransientActs = remember(acts) { acts.filterNot { it.transient } }
        val activitiesRef = remember { arrayOf<List<Act>>(emptyList()) }
        SideEffect { activitiesRef[0] = nonTransientActs }
        val getActivities: () -> List<Act> = remember { { activitiesRef[0] } }
        AnimatedVisibility(
            !hidden,
            enter = if (s.reduceEffects) fadeIn() else scaleIn(islandSpec(s), initialScale = 0.3f, transformOrigin = top) + fadeIn(tween(120)),
            exit = if (s.reduceEffects) fadeOut() else scaleOut(islandSpec(s), targetScale = 0.3f, transformOrigin = top) + fadeOut(tween(160)),
        ) {
            val bubble = lastSecondary[0]?.withoutChargingWave(showExpanded)
            IslandRow(slot, s, primary, showExpanded, null, battery, bubbleVisible, bubble, calibrating,
                onBody, onBubble, onBackdropShape, onBackdropSampler, rotation, getActivities = getActivities,
                liveLyrics = true, onBackdropMotion = onBackdropMotion)
        }
        if (timedHidden) CameraWakeTarget(s, onBounds = { r ->
            wakeBounds.value = r
            onBodyBounds(r)
        }) {
            IslandBus.lastTouch = SystemClock.elapsedRealtime()
            idleTimedOut = false
            idleWakeRevision++
        }
        if (eggOn) {
            EggSparks { body.value }
            EggDriver({ body.value }, s)
        }
        com.akira.island.face.FaceUnlockLayer(s, allowed = !calibrating && !shadeOpen &&
            !showExpanded && !eggOn)
    }
}

/** Only the area at the camera remains tappable after a timed hide, not the old wide capsule. */
@Composable
internal fun CameraWakeTarget(s: IslandSettings, onBounds: (Rect) -> Unit, onWake: () -> Unit) {
    val label = tr("Показать остров", "Show the island")
    Box(Modifier.layout { measurable, constraints ->
        val p = measurable.measure(constraints)
        val room = ((constraints.maxWidth - s.widthDp.dp.roundToPx() - 2 * ISLAND_PAD_DP.dp.roundToPx()) / 2).coerceAtLeast(0)
        layout(p.width, p.height) { p.place(s.offsetXDp.dp.roundToPx().coerceIn(-room, room), 0) }
    }.padding(ISLAND_PAD_DP.dp)) {
        Box(Modifier.size(s.widthDp.coerceIn(24f, 48f).dp, s.heightDp.coerceIn(24f, 48f).dp)
            .onGloballyPositioned { onBounds(it.boundsInWindow()) }
            .testTag("idle-island-wake")
            .semantics { contentDescription = label }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = label, onClick = onWake))
    }
}

private class BridgeGeometry {
    var bodyX by mutableFloatStateOf(0f)
    var bodyY by mutableFloatStateOf(0f)
    var bodyW by mutableFloatStateOf(0f)
    var bodyH by mutableFloatStateOf(0f)
    var bubbleX by mutableFloatStateOf(0f)
    var bubbleY by mutableFloatStateOf(0f)
    var bubbleW by mutableFloatStateOf(0f)
    var bubbleH by mutableFloatStateOf(0f)
}

@Composable
internal fun IslandRow(
    slot: State<Dp>,
    s: IslandSettings,
    primary: Act,
    showExpanded: Boolean,
    lyrics: Lyrics?,
    battery: BatteryInfo,
    bubbleVisible: Boolean,
    bubbleAct: Act?,
    calibrating: Boolean,
    onBodyBounds: (Rect) -> Unit,
    onBubbleBounds: (Rect) -> Unit,
    onBackdropShape: ((BackdropGeometry) -> Unit)? = null,
    onBackdropSampler: (((() -> Unit)?) -> Unit)? = null,
    rotation: Int = 0,
    fixedViewport: Boolean = false,
    getActivities: () -> List<Act> = { emptyList() },
    liveLyrics: Boolean = false,
    onBackdropMotion: ((Boolean) -> Unit)? = null,
) {
    val compactWidth = remember { mutableIntStateOf(0) }
    val wrapPreview = LocalIslandPreview.current && !fixedViewport
    val left = s.bubbleSide == BubbleSide.LEFT
    val detail by IslandBus.messageDetail.collectAsState()
    val bubbleDiameter = compactCapsuleHeight(primary, s)
    val landscape = !LocalIslandPreview.current && IslandBus.landscape.collectAsState().value
    val moveBelow = !calibrating && !wrapPreview && !landscape && rotation == 0 &&
        shouldDropBelowStatusBar(primary, showExpanded, s, detail && !LocalIslandPreview.current)
    val below = if (moveBelow) (statusBarHeight() + 4.dp - s.topOffsetDp.dp).coerceAtLeast(0.dp) else 0.dp
    val drop = animateDpAsState(below, if (s.reduceEffects || s.expandStyle == ExpandStyle.INSTANT) snap() else islandSpec(s), label = "belowStatusBar")
    val reportCompactWidth: (Int) -> Unit = remember { { compactWidth.intValue = it } }
    val bridgeGeom = remember { BridgeGeometry() }
    val bridgePath = remember { Path() }
    val bridgeMaxGapPx = with(LocalDensity.current) { ISLANDCN_BRIDGE_MAX_GAP_DP.dp.toPx() }
    Layout(
        modifier = Modifier
            .padding(vertical = ISLAND_PAD_DP.dp)
            .drawBehind {
                if (s.material == IslandMaterial.PLAIN && !showExpanded && !calibrating && !s.reduceEffects &&
                    bubbleAct != null && bridgeGeom.bodyH > 0f && bridgeGeom.bubbleH > 0f &&
                    bridgeGeom.bodyH <= bubbleDiameter.toPx() * 1.25f && bridgeGeom.bodyW >= bridgeGeom.bodyH
                ) {
                    val ar = bridgeGeom.bodyH * 0.5f
                    val br = bridgeGeom.bubbleH * 0.5f
                    val ax = if (left) bridgeGeom.bodyX + ar else bridgeGeom.bodyX + bridgeGeom.bodyW - ar
                    val ay = bridgeGeom.bodyY + ar
                    val bx = if (left) bridgeGeom.bubbleX + bridgeGeom.bubbleW - br else bridgeGeom.bubbleX + br
                    val by = bridgeGeom.bubbleY + br
                    if (buildMetaballBridgePath(bridgePath, ax, ay, ar, bx, by, br, maxGap = bridgeMaxGapPx)) {
                        drawPath(bridgePath, islandFill(s))
                    }
                }
            },
        content = {
            BubbleSlot(bubbleVisible, bubbleAct, s, bubbleDiameter, onBubbleBounds, left)
            IslandBody(primary, showExpanded, s, lyrics, battery, calibrating, onBodyBounds,
                onBackdropShape, onBackdropSampler, onCompactWidth = reportCompactWidth, rotation = rotation,
                belowStatusBar = moveBelow, getActivities = getActivities, liveLyrics = liveLyrics,
                onBackdropMotion = onBackdropMotion)
        },
    ) { children, constraints ->
        val pad = ISLAND_PAD_DP.dp.roundToPx()
        val offset = s.offsetXDp.dp.roundToPx()
        val bubbleSpace = if (primary is Act.MediaA && !showExpanded && bubbleVisible &&
            s.compactTrackInfo != CompactTrackInfo.NONE) (bubbleDiameter + ISLANDCN_SPLIT_GAP_DP.dp).roundToPx() else 0
        val maxBodyWidth = if (wrapPreview || !constraints.hasBoundedWidth) Constraints.Infinity
            else islandBodyWidthLimit(constraints.maxWidth, pad, bubbleSpace)
        val loose = Constraints(maxWidth = maxBodyWidth, maxHeight = constraints.maxHeight)
        val dy = drop.value.roundToPx().coerceAtLeast(0)
        val bodyMaxHeight = if (constraints.hasBoundedHeight) (constraints.maxHeight - dy).coerceAtLeast(0) else Constraints.Infinity
        val body = children[1].measure(loose.copy(maxHeight = bodyMaxHeight))
        val bubble = children[0].measure(loose)
        val width = if (constraints.hasBoundedWidth && !wrapPreview) constraints.maxWidth
            else (body.width + 2 * (bubble.width + pad)).coerceIn(constraints.minWidth, constraints.maxWidth)
        layout(width, maxOf(body.height + dy, bubble.height).coerceIn(constraints.minHeight, constraints.maxHeight)) {
            val placement = islandPlacement(width, body.width, compactWidth.intValue, bubble.width,
                slot.value.roundToPx(), pad, offset, left)
            bridgeGeom.bodyX = placement.bodyX.toFloat()
            bridgeGeom.bodyY = dy.toFloat()
            bridgeGeom.bodyW = body.width.toFloat()
            bridgeGeom.bodyH = body.height.toFloat()
            bridgeGeom.bubbleX = placement.bubbleX.toFloat()
            bridgeGeom.bubbleY = 0f
            bridgeGeom.bubbleW = bubble.width.toFloat()
            bridgeGeom.bubbleH = bubble.height.toFloat()
            bubble.place(placement.bubbleX, 0)
            body.place(placement.bodyX, dy)
        }
    }
}

/** Нужно ли опускать остров под строку состояния: всё, что шире/выше компактной капсулы у камеры. */
internal fun shouldDropBelowStatusBar(primary: Act, showExpanded: Boolean, s: IslandSettings, detail: Boolean = false): Boolean {
    if (!s.expandBelowStatusBar) return false
    if (showExpanded) return true
    return when (primary) {
        is Act.CallA -> primary.c.incoming
        is Act.PayA -> true
        is Act.NoticeA -> {
            val n = primary.n
            when {
                n.message != null && detail -> true
                n.style == NoticeStyle.MESSAGE && n.message != null && s.messageStyle == MessageStyle.ICON -> false
                n.style == NoticeStyle.MESSAGE && n.message != null && s.messageStyle == MessageStyle.PILL -> false
                n.style == NoticeStyle.PILL || (n.title.isBlank() && n.state == null) -> false
                else -> true
            }
        }
        else -> false
    }
}

internal fun islandBodyWidthLimit(viewportWidth: Int, padding: Int, bubbleSpace: Int): Int =
    (viewportWidth - 2 * (padding + bubbleSpace)).coerceAtLeast(0)

internal data class IslandPlacement(val bodyX: Int, val bubbleX: Int)

internal fun islandPlacement(
    width: Int,
    body: Int,
    compact: Int,
    bubble: Int,
    slot: Int,
    pad: Int,
    offset: Int,
    left: Boolean,
): IslandPlacement {
    val anchor = if (compact > 0) minOf(body, compact) else body
    val extent = slot.coerceAtLeast(0)
    val half = maxOf((body + 1) / 2, (anchor + 1) / 2 + extent)
    val room = (width / 2 - half - pad).coerceAtLeast(0)
    val center = width / 2 + offset.coerceIn(-room, room)
    val bubbleX = if (left) center - anchor / 2 - extent else center + anchor / 2 + extent - bubble
    return IslandPlacement(center - body / 2, bubbleX)
}

@Composable
private fun BubbleSlot(visible: Boolean, act: Act?, s: IslandSettings, diameter: Dp, onBounds: (Rect) -> Unit, left: Boolean) {
    LaunchedEffect(visible) { if (!visible) onBounds(Rect.Zero) }
    Box {
        val drop = TransformOrigin(if (left) 1f else 0f, 0.5f)
        val enter = fadeIn(tween(135, easing = FastOutSlowInEasing))
        val exit = fadeOut(tween(120))
        AnimatedVisibility(
            visible && act != null,
            enter = when {
                s.expandStyle == ExpandStyle.INSTANT -> EnterTransition.None
                s.reduceEffects -> enter
                else -> scaleIn(islandSpec(s), initialScale = 0.62f, transformOrigin = drop) + enter
            },
            exit = when {
                s.expandStyle == ExpandStyle.INSTANT -> ExitTransition.None
                s.reduceEffects -> exit
                else -> scaleOut(islandSpec(s), targetScale = 0.72f, transformOrigin = drop) + exit
            },
        ) {
            if (act != null) Box(Modifier.onGloballyPositioned {
                onBounds(if (visible) it.boundsInWindow() else Rect.Zero)
            }) { IslandTextTheme(s) { BubbleContent(act, s, diameter) } }
        }
    }
}

@Composable
internal fun IslandBody(
    primary: Act,
    expanded: Boolean,
    s: IslandSettings,
    lyrics: Lyrics?,
    battery: BatteryInfo,
    calibrating: Boolean,
    onBounds: (Rect) -> Unit,
    onBackdropShape: ((BackdropGeometry) -> Unit)? = null,
    onBackdropSampler: (((() -> Unit)?) -> Unit)? = null,
    onCompactWidth: ((Int) -> Unit)? = null,
    rotation: Int = 0,
    belowStatusBar: Boolean = false,
    getActivities: () -> List<Act> = { emptyList() },
    liveLyrics: Boolean = false,
    onBackdropMotion: ((Boolean) -> Unit)? = null,
) {
    val preview = LocalIslandPreview.current
    val context = LocalContext.current
    val haptic = rememberHaptic()
    val expandHaptic = rememberHaptic(HapticKind.EXPAND)
    val collapseHaptic = rememberHaptic(HapticKind.COLLAPSE)
    val tickHaptic = rememberHaptic(HapticKind.TICK)
    val currentActivities by rememberUpdatedState(getActivities)
    val scope = rememberCoroutineScope()
    val conf = LocalConfiguration.current
    // Раскрытый остров iPhone — 371 pt при ширине экрана 393 pt, то есть по 11 с каждой стороны;
    // «Ширина раскрытого острова» в «Оформлении» делает его уже
    val expandedWidth = expandedWidth(conf.screenWidthDp.dp, s)
    val h = s.heightDp.dp

    // Скругления — как в islandcn (47.9 pt непрерывная кривая для раскрытого острова)
    val cornerDefault = when {
        expanded -> ISLANDCN_EXPANDED_RADIUS_DP.dp
        primary is Act.NoticeA && primary.n.style == NoticeStyle.MESSAGE && s.messageStyle == MessageStyle.PILL -> 40.dp
        primary is Act.NoticeA && (primary.n.style == NoticeStyle.MESSAGE || primary.n.style == NoticeStyle.EGG) -> 32.dp
        primary is Act.NoticeA && primary.n.style == NoticeStyle.UPDATE -> 36.dp
        primary is Act.NoticeA && primary.n.style == NoticeStyle.WIDE && primary.n.title.isNotBlank() -> noticeHeight(s) / 2
        primary is Act.NoticeA && (primary.n.style == NoticeStyle.PAY_DONE ||
            primary.n.style == NoticeStyle.LIVE || primary.n.style == NoticeStyle.ALARM || primary.n.style == NoticeStyle.SENT) -> noticeHeight(s) / 2
        primary is Act.PayA -> noticeHeight(s) / 2
        primary is Act.CallA && primary.c.incoming -> callHeight(s) / 2
        primary is Act.Idle -> h / 2
        else -> activeHeight(s) / 2
    }
    val realDetail by IslandBus.messageDetail.collectAsState()
    val detail = realDetail && !preview
    val large = s.usesCardSurface(expanded, (primary as? Act.NoticeA)?.n?.style, detail)
    val radius = if (large) s.expandedCornerRadius else s.cornerRadius
    val cornerTarget = if (radius >= 0) radius.dp else cornerDefault
    val scene = primary.motionFrame(expanded)
    var lastExpandFromPress by remember { mutableStateOf(false) }
    val lastScene = remember { arrayOf(scene) }
    val lastTransition = remember { arrayOf(IslandTransitionKind.RESIZE) }
    val currentTransition = remember(scene, lastExpandFromPress) {
        val prev = lastScene[0]
        if (prev != scene) {
            val kind = classifyTransition(
                fromIdle = prev.activityId == Act.Idle.id,
                fromExpanded = prev.expanded,
                toIdle = scene.activityId == Act.Idle.id,
                toExpanded = scene.expanded,
                fromPress = lastExpandFromPress,
            )
            lastScene[0] = scene
            lastTransition[0] = kind
            kind
        } else {
            lastTransition[0]
        }
    }
    LaunchedEffect(scene) {
        if (!scene.expanded) lastExpandFromPress = false
    }
    // Скругление читается при рисовании: кадр раскрытия перерисовывает рамку и стекло, а не пересобирает остров
    val corner = animateDpAsState(
        cornerTarget,
        islandTransitionSpec(s, currentTransition, settle = !expanded, isCorner = true),
        label = "corner",
    )
    val smoothing = if (!s.usesBackdropBlur && !s.notch) ISLANDCN_CORNER_SMOOTHING else 0f
    val shape = remember(corner, s.notch, s.notchTopRadius, smoothing) {
        AnimatedIslandShape(corner, s.notch, s.notchTopRadius, smoothing)
    }
    val geminiPalette = rememberGeminiPalette()
    val accent = primary.surfaceAccent(geminiPalette)
    val frames = updateTransition(scene, label = "island")
    val gradientMedia = (primary as? Act.MediaA)?.m?.takeIf { expanded && s.playerGradient && !calibrating }
    val playerLightActive = gradientMedia != null
    val playerTouch = remember(playerLightActive) { mutableStateOf(PlayerLightTouch()) }
    val cardRotation = if (s.expandStyle == ExpandStyle.SOFT &&
        (frames.currentState.expanded || frames.targetState.expanded)) rotation else 0
    val waveArtwork = (primary as? Act.MediaA)?.m?.art?.takeIf {
        expanded && !calibrating && s.playerStyle == PlayerStyle.WAVES
    }
    val playerBackdrop = wavesArtworkBackdrop(waveArtwork, animate = !s.reduceEffects, rotation = cardRotation)
        .then(playerGradient(gradientMedia, s.usesBackdropBlur, animated = !s.reduceEffects, rotation = cardRotation))
    val playerHighlight = if (gradientMedia != null)
        Modifier.playerTouchHighlight(gradientMedia, playerTouch, s.reduceEffects) else Modifier

    // Реакция Gemini: нижнее свечение, кромка и ореол цветами темы
    val bodyScreenOn = if (preview) true else IslandBus.screenOn.collectAsState().value
    val bodyGeminiOverlay = if (preview) null else IslandBus.geminiOverlay.collectAsState().value
    val bodyGeminiLive = if (preview) null else IslandBus.geminiLive.collectAsState().value
    val geminiRimActive = s.cardGemini && !calibrating && !s.reduceEffects && bodyScreenOn &&
        (bodyGeminiOverlay != null || (bodyGeminiLive != null && bodyGeminiLive.status != GeminiLiveStatus.PAUSED))
    var geminiAngle = 0f
    var geminiPulse = 0.6f
    if (geminiRimActive) {
        val inf = rememberInfiniteTransition(label = "geminiRim")
        geminiAngle = inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(2_800, easing = LinearEasing)),
            label = "geminiAngle",
        ).value
        geminiPulse = inf.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "geminiPulse",
        ).value
    }
    val lastGeminiAnim = remember { floatArrayOf(0f, 0.6f) }
    val lastGeminiSpeaking = remember { booleanArrayOf(false) }
    if (geminiRimActive) {
        lastGeminiAnim[0] = geminiAngle
        lastGeminiAnim[1] = geminiPulse
        lastGeminiSpeaking[0] = bodyGeminiOverlay?.phase == GeminiPhase.SPEAKING ||
            bodyGeminiLive?.status == GeminiLiveStatus.SPEAKING
    }
    val geminiAuraAlpha = animateFloatAsState(if (geminiRimActive) 1f else 0f, tween(320), label = "geminiAuraAlpha")
    val geminiAuraVisible = !calibrating && !s.reduceEffects && (geminiRimActive || geminiAuraAlpha.value > 0.005f)
    val geminiIntensity = if (lastGeminiSpeaking[0]) 1f else 0.82f

    // Свечение цвета обложки, пока играет музыка («Эффекты»): с треком цвет плавно меняется, с паузой гаснет
    val playingMedia = (primary as? Act.MediaA)?.m?.takeIf { it.playing }
    val lastArt = remember { arrayOf(Color.White) }
    if (playingMedia != null) lastArt[0] = playingMedia.accent
    val glowOn = s.fxGlow && !s.reduceEffects && !calibrating && playingMedia != null
    val glowAlpha = animateFloatAsState(if (glowOn) 1f else 0f, tween(500), label = "glowAlpha")
    val glowTint = animateColorAsState(if (s.glowCustomColor) Color(s.glowColor) else lastArt[0], tween(500), label = "glowTint")
    val glowClock = rememberFxClock(glowOn && s.glowPulse)
    val ambientOn = glowOn && s.glowAmbient && !s.glowCustomColor
    val ambient = if (ambientOn) remember { AmbientGlow() } else null
    val glowFeature = (s.fxGlow || geminiAuraVisible) && !s.reduceEffects && !calibrating
    val solidGlowShader = remember(glowFeature) {
        if (glowFeature && Build.VERSION.SDK_INT >= 33) runCatching { SolidGlowShader() }.getOrNull() else null
    }
    val glowScratchPath = remember { Path() }
    val ambientBitmap = playingMedia?.art
    val ambientFallback = playingMedia?.accent
    LaunchedEffect(ambient, ambientBitmap, ambientFallback) {
        if (ambient == null || ambientFallback == null) return@LaunchedEffect
        val colors = ambientBitmap?.let { withContext(Dispatchers.Default) { ambientColors(it) } }
        val first = !ambient.ready
        ambient.retarget(colors ?: ambientColorsFromTint(ambientFallback.toArgb()))
        if (first) ambient.progress = 1f
        else animate(0f, 1f, animationSpec = tween(500, easing = FastOutSlowInEasing)) { value, _ -> ambient.progress = value }
    }

    // «Как фрукт»: при сильной упругости слегка сжимается и отпружинивает; по умолчанию работает точный press-swell из islandcn
    val jellyX = remember { Animatable(1f) }
    val jellyY = remember { Animatable(1f) }
    var firstRun by remember { mutableStateOf(true) }
    val elastic = !s.notch && s.expandStyle == ExpandStyle.FRUIT && !s.reduceEffects && s.elasticity == Elasticity.HIGH
    LaunchedEffect(expanded, elastic) {
        if (firstRun || !elastic) {
            firstRun = false
            jellyX.snapTo(1f)
            jellyY.snapTo(1f)
            return@LaunchedEffect
        }
        val amp = 0.045f * (1.25f - s.elasticity.damping)
        val rebound = spring<Float>(dampingRatio = (s.elasticity.damping + 0.12f).coerceAtMost(1f), stiffness = 340f)
        val dir = if (expanded) 1f else -1f
        launch {
            jellyX.animateTo(1f - amp * dir, tween(82))
            jellyX.animateTo(1f, rebound)
        }
        launch {
            jellyY.animateTo(1f + amp * dir, tween(82))
            jellyY.animateTo(1f, rebound)
        }
    }
    // Плавный press-swell, подпрыгивание тени при раскрытии, затухание кромки и подъём при сворачивании (islandcn)
    val pressSwell = remember { Animatable(1f) }
    LaunchedEffect(expanded, s.notch, s.reduceEffects, s.expandStyle) {
        if (s.notch || s.reduceEffects || s.expandStyle == ExpandStyle.INSTANT) {
            pressSwell.snapTo(1f)
        } else if (expanded && pressSwell.value != 1f) {
            pressSwell.animateTo(1f, IslandCnMotion.PRESS_RELEASE.toSpec(islandSpeedScale(s), settle = true))
        }
    }
    val shadowRamp = remember { Animatable(if (large) 1f else 0f) }
    LaunchedEffect(large, lastExpandFromPress, s.reduceEffects, s.expandStyle) {
        if (s.reduceEffects || s.expandStyle == ExpandStyle.INSTANT) {
            shadowRamp.snapTo(if (large) 1f else 0f)
        } else if (large) {
            val ramp = if (lastExpandFromPress) IslandCnMotion.SHADOW_RAMP_PRESS else IslandCnMotion.SHADOW_RAMP
            shadowRamp.animateTo(1f, ramp.toSpec(islandSpeedScale(s)))
        } else {
            shadowRamp.animateTo(0f, IslandCnMotion.SHADOW_RAMP.toSpec(islandSpeedScale(s), settle = true))
        }
    }
    val keylineDip = remember { Animatable(1f) }
    var wasExpandedForKeyline by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded, s.reduceEffects, s.expandStyle) {
        if (wasExpandedForKeyline && !expanded && !s.reduceEffects && s.expandStyle != ExpandStyle.INSTANT) {
            keylineDip.animateTo(0.15f, tween((250 * islandSpeedScale(s)).toInt().coerceAtLeast(80), easing = FastOutSlowInEasing))
            keylineDip.animateTo(1f, tween((850 * islandSpeedScale(s)).toInt().coerceAtLeast(150), easing = FastOutSlowInEasing))
        } else if (!expanded) {
            keylineDip.snapTo(1f)
        }
        wasExpandedForKeyline = expanded
    }
    val collapseLift = remember { Animatable(0f) }
    var wasExpandedForLift by remember { mutableStateOf(expanded) }
    LaunchedEffect(expanded, s.reduceEffects, s.expandStyle) {
        if (wasExpandedForLift && !expanded && !s.reduceEffects && s.expandStyle == ExpandStyle.FRUIT) {
            collapseLift.animateTo(-IslandCnMotion.COLLAPSE_LIFT_DP, tween((160 * islandSpeedScale(s)).toInt().coerceAtLeast(60), easing = FastOutSlowInEasing))
            collapseLift.animateTo(0f, IslandCnMotion.SHAPE_COLLAPSE.toSpec(islandSpeedScale(s), settle = true))
        } else {
            collapseLift.snapTo(0f)
        }
        wasExpandedForLift = expanded
    }
    // Оттягивание вниз пальцем
    val pull = remember { Animatable(0f) }

    // Liquid Glass: при смене содержимого по стеклу пробегает блик, при наклоне телефона блики сдвигаются
    val previewTilt = LocalGlassTilt.current
    val tilt = if (s.liquidGlass && !s.reduceEffects && previewTilt == null) IslandBus.glassTilt.collectAsState()
        else remember { mutableStateOf(com.akira.island.core.GlassTilt.Zero) }
    val sheen = remember { Animatable(-1f) }
    LaunchedEffect(primary.id, expanded, s.liquidGlass, s.reduceEffects) {
        sheen.snapTo(-1f)
        if (!s.liquidGlass || s.reduceEffects) return@LaunchedEffect
        sheen.snapTo(0f)
        sheen.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
        sheen.snapTo(-1f)
    }

    // Короткая пилюля (режим звука) вздрагивает вбок, как остров на iPhone при переключении «Звонок/Бесшумно»
    val shake = remember { Animatable(0f) }
    val pillId = (primary as? Act.NoticeA)?.n?.takeIf { it.style == NoticeStyle.PILL }?.id
    val shakeEnabled = s.fxShake && !s.reduceEffects && s.expandStyle != ExpandStyle.INSTANT
    LaunchedEffect(pillId, shakeEnabled) {
        if (pillId != null && shakeEnabled) {
            shake.animateTo(-4.5f, tween(65, easing = FastOutSlowInEasing))
            shake.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 440f))
        } else shake.snapTo(0f)
    }

    val current by rememberUpdatedState(primary)
    val isExpanded by rememberUpdatedState(expanded)
    val settings by rememberUpdatedState(s)
    val realEgg by IslandBus.egg.collectAsState()
    val egg = realEgg && !preview
    // Native material follows the drawn contour, including spring/drag transforms.
    // Touch bounds retain their existing behavior.
    val reportedBackdrop = remember { FloatArray(6) { Float.NaN } }
    val reportedFlags = remember { IntArray(2) { -1 } }
    val backdropCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val backdropDensity = LocalDensity.current
    fun reportBackdrop() {
        if (s.usesBackdropBlur && !preview && onBackdropShape != null) {
            val c = backdropCoordinates[0]?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 } ?: return
            val origin = c.localToWindow(Offset.Zero)
            val x = c.localToWindow(Offset(c.size.width.toFloat(), 0f))
            val y = c.localToWindow(Offset(0f, c.size.height.toFloat()))
            val scale = maxOf((x - origin).getDistance() / c.size.width, (y - origin).getDistance() / c.size.height)
            val bounds = c.boundsInWindow()
            val bottomR = with(backdropDensity) { corner.value.coerceAtLeast(0.dp).toPx() } * scale
            val topR = with(backdropDensity) { (if (s.notch) s.notchTopRadius.coerceAtLeast(0).dp else corner.value.coerceAtLeast(0.dp)).toPx() } * scale
            val usableInt = if (!calibrating && !egg && scale.isFinite()) 1 else 0
            val cardInt = if (large) 1 else 0
            if (reportedBackdrop[0] != bounds.left || reportedBackdrop[1] != bounds.top ||
                reportedBackdrop[2] != bounds.right || reportedBackdrop[3] != bounds.bottom ||
                reportedBackdrop[4] != bottomR || reportedBackdrop[5] != topR ||
                reportedFlags[0] != usableInt || reportedFlags[1] != cardInt
            ) {
                reportedBackdrop[0] = bounds.left
                reportedBackdrop[1] = bounds.top
                reportedBackdrop[2] = bounds.right
                reportedBackdrop[3] = bounds.bottom
                reportedBackdrop[4] = bottomR
                reportedBackdrop[5] = topR
                reportedFlags[0] = usableInt
                reportedFlags[1] = cardInt
                onBackdropShape(BackdropGeometry(bounds, bottomR, topR, usableInt == 1, large))
            }
        }
    }
    if (onBackdropMotion != null) {
        val moving = frames.isRunning || jellyX.isRunning || jellyY.isRunning || pressSwell.isRunning ||
            collapseLift.isRunning || pull.isRunning || pull.value != 0f || shake.isRunning ||
            shake.value != 0f || corner.value != cornerTarget || egg || PayFx.pop.floatValue != 1f
        SideEffect { onBackdropMotion(moving) }
        DisposableEffect(onBackdropMotion) { onDispose { onBackdropMotion(false) } }
    }
    DisposableEffect(onBackdropSampler, s.usesBackdropBlur, s.notch, s.notchTopRadius, large, calibrating, egg, preview, backdropDensity) {
        onBackdropSampler?.invoke { reportBackdrop() }
        onDispose { onBackdropSampler?.invoke(null) }
    }
    Box(
        Modifier
            .onGloballyPositioned { onBounds(it.boundsInWindow()) }
            .graphicsLayer {
                // Пасхалка: остров подпрыгивает в такт песни; оплата прошла — на миг подрастает
                val bump = if (preview) 1f else Egg.bump() * PayFx.pop.floatValue
                val swell = if (s.notch) 1f else pressSwell.value
                scaleX = (if (s.notch) 1f else jellyX.value * (1f + 0.03f * pull.value) * bump) * swell
                scaleY = (if (s.notch) 1f else jellyY.value * (1f + 0.08f * pull.value) * bump) * swell
                translationX = shake.value.dp.toPx()
                translationY = collapseLift.value.dp.toPx()
                transformOrigin = TransformOrigin(0.5f, if (!expanded && swell > 1.001f) 0.5f else 0f)
            }
            .onGloballyPositioned { backdropCoordinates[0] = it; reportBackdrop() }
            .then(if (s.usesBackdropBlur && !preview && onBackdropShape != null && onBackdropSampler == null) Modifier.drawWithContent {
                reportBackdrop()
                drawContent()
            } else Modifier)
            .then(if ((s.fxGlow || geminiAuraVisible) && !s.reduceEffects && !calibrating) Modifier.drawBehind {
                val gAlpha = geminiAuraAlpha.value.coerceIn(0f, 1f)
                val radiusPx = corner.value.coerceAtLeast(0.dp).toPx()
                val opacity = if (s.fxGlow) glowAlpha.value * (1f - gAlpha) else 0f
                if (opacity > 0f) {
                    val breath = if (s.glowPulse) glowBreath(glowClock.value) else 1f
                    val balance = if (s.glowBalance) glowBalance(glowTint.value, compact = !large) else 1f
                    val alpha = (opacity * breath * balance).coerceAtMost(1f)
                    if (ambientOn && ambient?.ready == true) {
                        ambientIslandGlow(ambient, alpha, radiusPx, s.notch, s.glowStrength / 100f, s.glowSpread.dp, s.glowSoftness)
                    } else {
                        islandGlow(glowTint.value, alpha, radiusPx, s.notch, s.glowStrength, s.glowSpread, s.glowSoftness,
                            gpuShader = solidGlowShader, scratchPath = glowScratchPath)
                    }
                }
                if (geminiAuraVisible && gAlpha > 0.005f) {
                    islandGlow(geminiPalette.outerGlow,
                        (gAlpha * (0.48f + 0.24f * lastGeminiAnim[1]) * geminiIntensity).coerceIn(0f, 1f),
                        radiusPx, s.notch, 46, 12, 68,
                        gpuShader = solidGlowShader, scratchPath = glowScratchPath)
                }
            } else Modifier)
            .then(
                if (calibrating) Modifier.clip(shape).background(CalibrationRed).border(2.dp, Color.White, shape)
                else Modifier.islandSurface(
                    s, large, shape, accent,
                    tilt = { previewTilt ?: tilt.value },
                    sheen = { sheen.value },
                    artworkBackdrop = playerBackdrop,
                    touchHighlight = playerHighlight,
                    rotation = cardRotation,
                    shadowStrength = { shadowRamp.value },
                    autoKeyline = primary !is Act.Idle || expanded,
                    keylineAlpha = { keylineDip.value },
                ),
            )
            .then(
                if ((egg || geminiAuraVisible || (frames.isRunning && s.material == IslandMaterial.PLAIN && !expanded && !large && !s.notch && !s.reduceEffects)) && !calibrating) {
                    Modifier.drawWithContent {
                        if (geminiAuraVisible) {
                            geminiBottomGlow(
                                palette = geminiPalette,
                                phaseAngle = lastGeminiAnim[0],
                                pulse = lastGeminiAnim[1],
                                intensity = geminiIntensity * geminiAuraAlpha.value,
                            )
                        }
                        drawContent()
                        if (frames.isRunning && s.material == IslandMaterial.PLAIN && !expanded && !large && !s.notch && !s.reduceEffects) {
                            val sensorW = minOf(size.width, compactGap(s).toPx())
                            val sensorH = minOf(size.height, s.heightDp.dp.toPx())
                            if (sensorW > 0f && sensorH > 0f) {
                                drawRoundRect(
                                    color = islandFill(s),
                                    topLeft = Offset((size.width - sensorW) * 0.5f, (size.height - sensorH) * 0.5f),
                                    size = Size(sensorW, sensorH),
                                    cornerRadius = CornerRadius(sensorH * 0.5f, sensorH * 0.5f),
                                )
                            }
                        }
                        if (egg) eggRim(corner.value.coerceAtLeast(0.dp).toPx(), s.notch)
                        if (geminiAuraVisible) {
                            geminiRim(
                                corner = corner.value.coerceAtLeast(0.dp).toPx(),
                                notch = s.notch,
                                phaseAngle = lastGeminiAnim[0],
                                pulse = lastGeminiAnim[1],
                                intensity = geminiIntensity * geminiAuraAlpha.value,
                                palette = geminiPalette,
                            )
                        }
                    }
                } else {
                    Modifier
                },
            )
            .then(if (playerLightActive) Modifier.trackPlayerLight(playerTouch) else Modifier)
            .then(if (preview) Modifier else Modifier
            // Любое касание — раскрытый остров не свернётся сам из-под пальца
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        IslandBus.lastTouch = SystemClock.elapsedRealtime()
                    }
                }
            }
            .pointerInput(s.doubleTapAction != TapAction.NOTHING, s.longPressAction != TapAction.NOTHING) {
                val doubleOn = settings.doubleTapAction != TapAction.NOTHING
                val longOn = settings.longPressAction != TapAction.NOTHING
                var swellJob: kotlinx.coroutines.Job? = null
                val onDouble: ((Offset) -> Unit)? = if (!doubleOn) null else {
                    { _: Offset ->
                        haptic()
                        perform(context, settings.doubleTapAction, current)
                    }
                }
                val onLong: ((Offset) -> Unit)? = if (!longOn) null else {
                    { _: Offset ->
                        if (settings.longPressAction == TapAction.EXPAND) {
                            swellJob?.cancel()
                            swellJob = null
                            lastExpandFromPress = true
                            expandHaptic()
                            scope.launch {
                                pressSwell.animateTo(1f, IslandCnMotion.PRESS_RELEASE.toSpec(islandSpeedScale(settings), settle = true))
                            }
                        } else {
                            haptic()
                        }
                        perform(context, settings.longPressAction, current)
                    }
                }
                detectTapGestures(
                    onPress = {
                        haptic()
                        swellJob?.cancel()
                        swellJob = null
                        val swellActive = !isExpanded && !settings.notch && !settings.reduceEffects && settings.expandStyle != ExpandStyle.INSTANT
                        if (swellActive) {
                            val isIdleNow = current is Act.Idle
                            swellJob = scope.launch {
                                val target = if (isIdleNow) 1.09f else IslandCnMotion.PRESS_SWELL_VISUAL
                                if (isIdleNow) {
                                    launch {
                                        pressSwell.animateTo(target, IslandCnMotion.PRESS_SWELL.toSpec(islandSpeedScale(settings)))
                                    }
                                    delay(IslandCnMotion.IDLE_HOLD_RETURN_MS)
                                    pressSwell.animateTo(1f, IslandCnMotion.PRESS_IDLE_RELEASE.toSpec(islandSpeedScale(settings)))
                                } else {
                                    pressSwell.animateTo(target, IslandCnMotion.PRESS_SWELL.toSpec(islandSpeedScale(settings)))
                                }
                            }
                        }
                        tryAwaitRelease()
                        swellJob?.cancel()
                        swellJob = null
                        if (swellActive && !isExpanded) {
                            val releaseSpring = if (current is Act.Idle) IslandCnMotion.PRESS_IDLE_RELEASE else IslandCnMotion.PRESS_RELEASE
                            scope.launch {
                                pressSwell.animateTo(1f, releaseSpring.toSpec(islandSpeedScale(settings), settle = true))
                            }
                        }
                    },
                    onTap = { onTap(context, current, isExpanded, settings) },
                    onDoubleTap = onDouble,
                    onLongPress = onLong,
                )
            }
            .pointerInput(rotation) {
                val threshold = 36.dp.toPx()
                val side = 56.dp.toPx()
                var dx = 0f
                var dy = 0f
                detectDragGestures(
                    onDragStart = {
                        dx = 0f
                        dy = 0f
                    },
                    onDragEnd = {
                        scope.launch { pull.animateTo(0f, spring(dampingRatio = 0.45f)) }
                        val vertical = abs(dy) > abs(dx)
                        val act = current
                        when {
                            !isExpanded && vertical && dy > threshold && settings.swipeExpand && !act.transient &&
                                (act !is Act.Idle || settings.idleExpand) -> {
                                expandHaptic()
                                Controls.expand(act.expansionTarget)
                            }
                            isExpanded && collapseSwipe(dx, dy, threshold,
                                if (settings.expandStyle == ExpandStyle.SOFT) rotation else 0) -> {
                                collapseHaptic()
                                Controls.collapse()
                            }
                            // Смахнуть уведомление вверх, как баннер на iPhone. Порог полный, чтобы палец,
                            // чуть съехавший при нажатии «Ответить», не убирал плашку.
                            // Сообщение приложения при этом отменяется и в самой шторке уведомлений.
                            !isExpanded && vertical && dy < -threshold && act is Act.NoticeA -> {
                                val key = act.n.message?.key
                                if (key != null && com.akira.island.service.NotifListener.canDismiss(key)) {
                                    collapseHaptic()
                                    com.akira.island.service.NotifListener.dismiss(key)
                                } else {
                                    IslandBus.notice.value = null
                                }
                            }
                            // Подсказку оплаты тоже можно смахнуть
                            !isExpanded && vertical && dy < -threshold && act is Act.PayA -> PayMonitor.clearReady()
                            // И входящий звонок, если не хочется отвечать: звонок идёт дальше, но остров свободен
                            !isExpanded && vertical && dy < -threshold && act is Act.CallA && act.c.incoming -> {
                                collapseHaptic()
                                Controls.hideIncomingCall()
                            }
                            !isExpanded && vertical && dy < -threshold && act is Act.AgyAgentA -> {
                                collapseHaptic()
                                com.akira.island.service.AgyParser.dismiss()
                            }
                            !isExpanded && !vertical && abs(dx) > side && settings.swipeActivities -> {
                                val activities = currentActivities()
                                if (activities.size > 1) {
                                    val i = activities.indexOfFirst { it.id == act.id }.coerceAtLeast(0)
                                    val next = Math.floorMod(i + if (dx < 0) 1 else -1, activities.size)
                                    IslandBus.focus.value = activities[next].id
                                }
                            }
                            !isExpanded && !vertical && abs(dx) > side && act is Act.MediaA && settings.swipeTracks -> {
                                tickHaptic()
                                // Как в ПК-версии: толкнуть влево — следующий трек
                                if (dx < 0) Controls.next(act.m.pkg) else Controls.prev(act.m.pkg)
                            }
                        }
                    },
                    onDragCancel = { scope.launch { pull.animateTo(0f) } },
                    onDrag = { change, amount ->
                        change.consume()
                        dx += amount.x
                        dy += amount.y
                        if (!isExpanded && settings.swipeExpand) {
                            scope.launch { pull.snapTo((dy / (threshold * 3)).coerceIn(0f, 1f)) }
                        }
                    },
                )
            }),
    ) {
        // Keep live updates such as track position in the same scene.
        val widths = remember { HashMap<Frame, Int>() }
        frames.AnimatedContent(
            contentAlignment = Alignment.TopCenter,
            transitionSpec = {
                val resizing = initialState.expanded != targetState.expanded
                val softCard = s.softExpansion && (initialState.expanded || targetState.expanded)
                val transitionKind = classifyTransition(
                    fromIdle = initialState.activityId == Act.Idle.id,
                    fromExpanded = initialState.expanded,
                    toIdle = targetState.activityId == Act.Idle.id,
                    toExpanded = targetState.expanded,
                    fromPress = lastExpandFromPress,
                )
                val change = when {
                    s.expandStyle == ExpandStyle.INSTANT -> EnterTransition.None togetherWith ExitTransition.None
                    softCard -> softContentChange(s, resizing, targetState.expanded)
                    initialState.expanded && targetState.expanded -> switchExpandedActivity(s)
                    s.notch || s.expandStyle == ExpandStyle.HYPEROS -> fadeIn(tween(165)) togetherWith fadeOut(tween(110))
                    s.liquidExpand -> EnterTransition.None togetherWith ExitTransition.None
                    else -> classicChange(s)
                }
                change.using(SizeTransform(clip = true) { _, _ ->
                    // A new compact activity can replace the target before the island has finished closing.
                    // Settle without a bounce so the shape cannot shrink through the compact capsule.
                    if (softCard) softExpansionSpec(s, resizing)
                    else islandTransitionSpec(s, transitionKind, settle = !targetState.expanded)
                })
            },
        ) { frame ->
            val act = sceneActivity(frame, scene, primary).withoutChargingWave(expanded)
            val reportWidth = if (frame == scene && !frame.expanded && onCompactWidth != null)
                Modifier.onSizeChanged { onCompactWidth(it.width) } else Modifier
            val contentMotion = when {
                frames.currentState.expanded && frames.targetState.expanded -> Modifier
                s.softExpansion && (frames.currentState.expanded || frames.targetState.expanded) -> Modifier
                s.notch || s.expandStyle == ExpandStyle.INSTANT || s.expandStyle == ExpandStyle.HYPEROS -> Modifier
                s.liquidExpand -> liquidFlow(frame, frames, widths, s)
                else -> classicFlow(s)
            }
            val fitAtCamera = if (frame.expanded && s.expandStyle == ExpandStyle.SOFT) Modifier.layout { measurable, constraints ->
                val width = if (constraints.hasBoundedWidth) {
                    val minimum = (if (rotation == 0) 240.dp else 180.dp).roundToPx()
                    softExpansionWidth(constraints.maxWidth, s.offsetXDp.dp.roundToPx(), minimum)
                        .coerceAtLeast(constraints.minWidth)
                } else constraints.maxWidth
                val card = measurable.measure(constraints.copy(maxWidth = width))
                layout(card.width, card.height) { card.place(0, 0) }
            } else Modifier
            Box(reportWidth.then(contentMotion).then(fitAtCamera)) {
                if (frame.expanded && s.expandStyle == ExpandStyle.SOFT && rotation != 0) {
                    val scroll = rememberScrollState()
                    val inset = cameraInset(s)
                    Box(Modifier.uprightSideCard(rotation).absolutePadding(
                        left = if (rotation < 0) inset else 0.dp,
                        right = if (rotation > 0) inset else 0.dp,
                    ).verticalScroll(scroll, enabled = scroll.maxValue > 0)) {
                        ExpandedContent(act, s, lyrics, battery, expandedWidth, sideCamera = true, liveLyrics = liveLyrics)
                    }
                } else if (frame.expanded) ExpandedContent(act, s, lyrics, battery, expandedWidth, sideCamera = belowStatusBar, liveLyrics = liveLyrics)
                else CompactContent(act, s, expandedWidth, belowStatusBar)
            }
        }
    }
}

private fun softContentChange(s: IslandSettings, resizing: Boolean, opening: Boolean): ContentTransform {
    val duration = softExpansionDurationMs(s, resizing)
    val delay = if (resizing && opening) duration / 6 else 0
    val enter = fadeIn(tween(duration * 2 / 3, delayMillis = delay, easing = SoftExpansionEasing))
    val exit = fadeOut(tween(duration * 2 / 3))
    if (!resizing || !opening) return enter togetherWith exit
    return (enter + slideInVertically(tween(duration, easing = SoftExpansionEasing)) { it / 18 }) togetherWith exit
}

private fun switchExpandedActivity(s: IslandSettings): ContentTransform {
    val duration = (210 * motionScale(s)).toInt()
    val enter = fadeIn(tween(duration, easing = FastOutSlowInEasing))
    val exit = fadeOut(tween(duration * 3 / 4))
    if (s.reduceEffects || s.notch) return enter togetherWith exit
    return (enter + slideInHorizontally(tween(duration)) { it / 10 }) togetherWith
        (exit + slideOutHorizontally(tween(duration)) { -it / 10 })
}

private fun classicChange(s: IslandSettings): ContentTransform {
    val m = motionScale(s)
    val origin = TransformOrigin(0.5f, 0.3f)
    val inSpec = tween<Float>((225 * m).toInt(), easing = ExpoOut)
    val outSpec = tween<Float>((150 * m).toInt(), easing = LinearEasing)
    val enter = if (s.reduceEffects) {
        fadeIn(tween(150))
    } else {
        fadeIn(inSpec) + scaleIn(inSpec, initialScale = 0.95f, transformOrigin = origin)
    }
    val exit = if (s.reduceEffects) {
        fadeOut(tween(90))
    } else {
        fadeOut(outSpec) + scaleOut(outSpec, targetScale = 0.97f, transformOrigin = origin)
    }
    return enter togetherWith exit
}

/** Размытие к прежнему перетеканию (Android 12+): новое проявляется из 7 dp, уходящее размывается до 5 dp. */
@Composable
private fun AnimatedVisibilityScope.classicFlow(s: IslandSettings): Modifier {
    val m = motionScale(s)
    val blurCache = remember { BlurEffectCache() }
    val blur = transition.animateFloat(
        transitionSpec = {
            if (targetState == EnterExitState.Visible) tween((225 * m).toInt(), easing = ExpoOut)
            else tween((150 * m).toInt())
        },
        label = "blur",
    ) { state ->
        when {
            s.reduceEffects || !s.fxBlur -> 0f
            state == EnterExitState.PreEnter -> 7f
            state == EnterExitState.PostExit -> 5f
            else -> 0f
        }
    }
    return Modifier.graphicsLayer { blurLayer(blur.value, blurCache) }
}

/**
 * «Жидкое раскрытие», как в образце: новое содержимое вырастает из прежнего вместе с формой острова и проявляется
 * из размытия, прежнее растягивается или сжимается к размеру нового и тает. Ход — та же пружина, что у формы,
 * поэтому содержимое не обгоняет форму и не отстаёт. [widths] — ширина каждого содержимого, запомненная при измерении.
 */
@Composable
private fun AnimatedVisibilityScope.liquidFlow(key: Frame, frames: Transition<Frame>, widths: HashMap<Frame, Int>, s: IslandSettings): Modifier {
    val blurCache = remember { BlurEffectCache() }
    val target = frames.targetState
    val other = if (key == target) frames.currentState else target
    val from = remember { arrayOfNulls<Frame>(1) }
    if (other != key) from[0] = other
    val kind = classifyTransition(
        fromIdle = frames.currentState.activityId == Act.Idle.id,
        fromExpanded = frames.currentState.expanded,
        toIdle = target.activityId == Act.Idle.id,
        toExpanded = target.expanded,
    )
    val timing = contentTimingFor(kind)
    val speedScale = islandSpeedScale(s)
    // 0 — содержимого ещё (или уже) нет, 1 — оно на месте; читается только при рисовании
    val presence = transition.animateFloat({ islandTransitionSpec(s, kind) }, label = "presence") {
        if (it == EnterExitState.Visible) 1f else 0f
    }
    // Проявление и таяние — своя пружина, быстрее и без отскока: новое видно уже в начале хода
    val fade = transition.animateFloat(
        transitionSpec = {
            if (s.expandStyle == ExpandStyle.INSTANT) snap()
            else if (s.reduceEffects) tween(IslandCnMotion.REDUCED_DURATION_MS)
            else {
                val resp = if (targetState == EnterExitState.Visible) timing.enterResponse else timing.exitResponse
                spring(dampingRatio = 1f, stiffness = IslandCnSpring(resp, 1f).stiffness(speedScale))
            }
        },
        label = "fade",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    DisposableEffect(key) { onDispose { widths.remove(key) } }
    val zoom = !s.reduceEffects
    val blurDp = if (s.reduceEffects || !s.fxBlur) 0f else if (key == target) timing.enterBlurDp else timing.exitBlurDp
    return Modifier.layout { measurable, constraints ->
        val content = measurable.measure(constraints)
        widths[key] = content.width
        layout(content.width, content.height) {
            content.placeWithLayer(0, 0) {
                val p = presence.value.coerceIn(0f, 1f)
                alpha = fade.value.coerceIn(0f, 1f)
                val ow = from[0]?.let { widths[it] }
                if (zoom && ow != null && content.width > 0) {
                    val k = (ow.toFloat() / content.width).coerceIn(timing.enterScale, 1.14f)
                    scaleX = k + (1f - k) * p
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
                // Размытие сходит чуть раньше полной непрозрачности, как в islandcn
                val clear = ((1f - p - 0.08f) / 0.92f).coerceIn(0f, 1f).pow(timing.sharpen)
                blurLayer(blurDp * clear, blurCache)
            }
        }
    }
}

/** Размытие слоя на [dp] — на Android 12+, где оно есть, и только когда заметно. */
private class BlurEffectCache {
    private val effects = object : LinkedHashMap<Int, BlurEffect>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, BlurEffect>?) = size > 48
    }
    fun effect(px: Float): BlurEffect {
        val key = (px * 2f).toInt().coerceAtLeast(1)
        return effects.getOrPut(key) { BlurEffect(key / 2f, key / 2f, TileMode.Decal) }
    }
}

private fun GraphicsLayerScope.blurLayer(dp: Float, cache: BlurEffectCache) {
    // Graphics layers retain their properties: explicitly clear a previous effect on the final frame.
    renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dp > 0.3f) cache.effect(dp.dp.toPx()) else null
}

private fun Act.withoutChargingWave(opening: Boolean): Act =
    if (opening && this is Act.ChargingA && waveStartedAt != null) copy(waveStartedAt = null) else this

private val Act.expansionTarget: String get() = if (this is Act.ChargingA) Act.Idle.id else id

private fun onTap(context: Context, act: Act, expanded: Boolean, s: IslandSettings) {
    if (expanded) {
        if (act is Act.MediaA && s.playerGradient) return

        Controls.collapse()
        return
    }
    if (s.tapAction == TapAction.SCROLL_TOP) {
        perform(context, s.tapAction, act)
        return
    }
    when (act) {
        is Act.NoticeA -> {
            // Пока вводят ответ, нажатие по карточке не должно открывать приложение
            if (IslandBus.reply.value != null) return
            if (act.n.message != null) {
                when (s.tapAction) {
                    TapAction.OPEN_APP, TapAction.DISMISS_NOTIFICATION -> perform(context, s.tapAction, act)
                    TapAction.NOTHING -> Unit
                    else -> {
                        if (IslandBus.notice.value?.id != act.n.id) return
                        if (IslandBus.messageDetail.value) Controls.openNotice(context, act.n)
                        else IslandBus.messageDetail.value = true
                    }
                }
                return
            }
            val opened = act.n.openIntent?.let { Controls.send(context, it) } ?: false
            if (!opened) act.n.openPkg?.let { Controls.openApp(context, it) }
            act.n.alarm?.let { openAlarm(context, it) }
            IslandBus.notice.value = null
        }
        // Пустой остров раскрывается, если это не выключили в «Поведении»
        is Act.Idle -> if (s.idleExpand) Controls.expand(act.expansionTarget)
        // Оплата: нажатие открывает приложение оплаты (окно Google открывать нечего)
        is Act.PayA -> if (act.pkg != PayMonitor.GMS) Controls.openApp(context, act.pkg)
        is Act.TimerA -> if (act.t.ringing) Controls.cancelTimer() else perform(context, s.tapAction, act)
        is Act.CallA -> if (act.c.incoming) {
            Controls.openCall(context, act.c)
        } else {
            perform(context, s.tapAction, act)
        }
        else -> perform(context, s.tapAction, act)
    }
}

private fun perform(context: Context, action: TapAction, act: Act) {
    if (action == TapAction.SCROLL_TOP) {
        Controls.scrollToTop()
        return
    }
    if (act is Act.NoticeA && act.n.message != null) {
        if (IslandBus.locked.value) return
        val message = act.n.message
        when (action) {
            TapAction.OPEN_APP -> Controls.openNotice(context, act.n)
            TapAction.DISMISS_NOTIFICATION -> {
                if (!com.akira.island.service.NotifListener.dismiss(message.key)) android.widget.Toast.makeText(context,
                    tr("Не удалось удалить уведомление", "Couldn't dismiss notification"), android.widget.Toast.LENGTH_SHORT).show()
            }
            else -> Unit
        }
        return
    }
    if (act.transient) return
    val hasMedia = IslandBus.media.value != null
    when (action) {
        TapAction.EXPAND -> Controls.expand(act.expansionTarget)
        TapAction.OPEN_APP -> if (act is Act.AgyAgentA) {
            if (!Controls.send(context, act.a.open)) Controls.openApp(context, act.a.pkg)
            Controls.collapse()
            if (act.a.phase == AgyPhase.DONE) com.akira.island.service.AgyParser.onAppOpened(act.a.pkg)
        } else {
            act.pkg?.let { Controls.openApp(context, it) } ?: Controls.expand(act.expansionTarget)
        }
        TapAction.PLAY_PAUSE -> if (hasMedia) Controls.playPause() else Controls.expand(act.expansionTarget)
        TapAction.NEXT_TRACK -> if (hasMedia) Controls.next() else Controls.expand(act.expansionTarget)
        TapAction.SCREENSHOT -> Controls.screenshot()
        TapAction.SCROLL_TOP -> Unit // Handled above, including the idle island and transient cards.
        TapAction.NOTHING -> Unit
        TapAction.DISMISS_NOTIFICATION -> Unit
        TapAction.LAUNCH_GEMINI -> Controls.openGemini(context)
        TapAction.ASK_GEMINI_SCREEN -> Controls.askGeminiAboutScreen()
    }
}

/** Вторая активность — круглый пузырь справа от острова. */
private fun Act.surfaceAccent(gemini: GeminiPalette): Color? = when (this) {
    is Act.MediaA -> m.accent
    is Act.NoticeA -> n.message?.accent ?: n.tint
    is Act.ChargingA, is Act.CallA -> Tints.Green
    is Act.TimerA, is Act.StopwatchA, is Act.ChronoA -> Tints.Orange
    is Act.TorchA -> Tints.Yellow
    is Act.ProgressA, is Act.HotspotA -> Tints.Blue
    is Act.LiveA -> liveTint(l.kind)
    is Act.GeminiOverlayA -> if (g.phase == GeminiPhase.SPEAKING) gemini.tertiary else gemini.primary
    is Act.GeminiLiveA -> if (g.status == GeminiLiveStatus.SPEAKING) gemini.tertiary else gemini.primary
    is Act.GeminiTaskA -> gemini.secondary
    is Act.PairlyA -> p.accent
    is Act.AgyAgentA -> agyPhaseTint(a.phase)
    else -> null
}

private fun glowBreath(timeMs: Long): Float =
    0.85f + 0.15f * kotlin.math.sin(2 * Math.PI * (timeMs % 3_200L) / 3_200.0).toFloat()

@Composable
private fun BubbleContent(act: Act, s: IslandSettings, h: Dp) {
    val geminiPalette = rememberGeminiPalette()
    val haptic = rememberHaptic(HapticKind.EXPAND)
    val pinHaptic = rememberHaptic(HapticKind.TICK)
    val previewTilt = LocalGlassTilt.current
    val tilt = if (s.liquidGlass && !s.reduceEffects && previewTilt == null) IslandBus.glassTilt.collectAsState()
        else remember { mutableStateOf(com.akira.island.core.GlassTilt.Zero) }
    val now = if (act is Act.TimerA) rememberAlignedNow(act.t.endAt, countDown = true, active = !act.t.paused && !act.t.ringing) else 0L
    val currentAct by rememberUpdatedState(act)
    val isLeft by rememberUpdatedState(s.bubbleSide == BubbleSide.LEFT)
    val gestures = s.bubbleGestures && !LocalIslandPreview.current
    val wave = (act as? Act.ChargingA)?.waveStartedAt?.let { chargingWave(s, it) } ?: Modifier
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bubbleSwell by animateFloatAsState(
        if (pressed && !s.reduceEffects) IslandCnMotion.BUBBLE_SWELL_TARGET else 1f,
        IslandCnMotion.BUBBLE_SWELL.toSpec(islandSpeedScale(s)),
        label = "bubbleSwell",
    )
    Box(
        Modifier
            .size(h)
            .graphicsLayer {
                scaleX = bubbleSwell
                scaleY = bubbleSwell
            }
            .islandSurface(s, false, CircleShape, act.surfaceAccent(geminiPalette), tilt = { previewTilt ?: tilt.value }, autoKeyline = true)
            .then(wave)
            .then(if (gestures) Modifier.pointerInput(Unit) {
                val down = 36.dp.toPx()
                val inward = 18.dp.toPx()
                var dx = 0f
                var dy = 0f
                detectDragGestures(
                    onDragStart = { dx = 0f; dy = 0f },
                    onDragEnd = {
                        val target = currentAct
                        val towardCenter = if (isLeft) dx else -dx
                        when {
                            abs(dx) >= abs(dy) && towardCenter > inward &&
                                !target.transient && target !is Act.AlarmA && target.expansionTarget == target.id -> {
                                pinHaptic()
                                IslandBus.pinnedActivity.value = target.id
                                if (!IslandBus.expanded.value) IslandBus.focus.value = null
                            }
                            dy > down && dy > abs(dx) -> {
                                haptic()
                                Controls.expand(target.expansionTarget)
                            }
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    dx += amount.x
                    dy += amount.y
                }
            } else Modifier)
            .clickable(interaction, indication = null) {
                haptic()
                Controls.expand(act.expansionTarget)
            },
        contentAlignment = Alignment.Center,
    ) {
        val inner: Dp = h * 0.62f
        when (act) {
            is Act.MediaA -> {
                if (act.m.loading) PlayerIndicator(act.m, s, Modifier.size(inner))
                else Art(act.m.art, h * 0.72f, h / 2)
            }
            is Act.TimerA -> {
                ProgressRing(
                    progress = if (act.t.totalMs > 0) act.t.left(now).toFloat() / act.t.totalMs else 0f,
                    color = Tints.Orange,
                    modifier = Modifier.size(inner),
                    stroke = 2.5.dp,
                )
                Icon(act.t.statusIcon, if (act.t.paused) tr("Пауза", "Paused") else tr("Таймер", "Timer"),
                    tint = Tints.Orange, modifier = Modifier.size(inner * 0.55f))
            }
            is Act.StopwatchA -> Icon(act.w.statusIcon, if (act.w.running) tr("Секундомер", "Stopwatch") else tr("Пауза", "Paused"),
                tint = Tints.Orange, modifier = Modifier.size(inner * 0.8f))
            is Act.AlarmA -> Icon(Ios.alarm, tr("Будильник", "Alarm"), tint = AlarmTint, modifier = Modifier.size(inner * 0.8f))
            is Act.TorchA -> Icon(Ios.flashlight, null, tint = Tints.Yellow, modifier = Modifier.size(inner * 0.75f))
            is Act.ChronoA -> {
                val kind = act.c.recordingKind
                val tint = if (kind != null) Tints.Red else Tints.Orange
                when {
                    act.c.pausedMs != null -> Icon(Ios.pause, tr("Пауза", "Paused"), tint = tint, modifier = Modifier.size(inner))
                    kind != null -> Icon(kind.icon, kind.title, tint = tint, modifier = Modifier.size(inner))
                    else -> AppIcon(act.c.icon, inner, Ios.timer, tint)
                }
            }
            is Act.ProgressA -> {
                ProgressRing(act.p.fraction.takeUnless { act.p.indeterminate }, Tints.Blue,
                    Modifier.size(inner), stroke = 2.5.dp, animate = !s.reduceEffects)
                Icon(act.p.transferIcon, null, tint = Tints.Blue, modifier = Modifier.size(inner * 0.5f))
            }
            is Act.CallA -> Icon(Ios.call, null, tint = Tints.Green, modifier = Modifier.size(inner * 0.7f))
            is Act.LiveA -> LiveGlyph(act.l, inner, liveTint(act.l.kind))
            is Act.ChargingA -> Icon(Ios.flash, tr("Зарядка", "Charging"), tint = Tints.Green, modifier = Modifier.size(inner * 0.7f))
            is Act.HotspotA -> Icon(androidx.compose.material.icons.Icons.Rounded.WifiTethering,
                tr("Точка доступа", "Hotspot"), tint = Tints.Blue, modifier = Modifier.size(inner))
            is Act.InboxA -> AppIcon(act.items.last().appIcon, inner, Ios.chatbubble, Tints.Blue)
            is Act.GeminiOverlayA -> Icon(
                Icons.Rounded.AutoAwesome,
                "Gemini",
                tint = if (act.g.phase == GeminiPhase.SPEAKING) geminiPalette.tertiary else geminiPalette.primary,
                modifier = Modifier.size(inner * 0.78f),
            )
            is Act.GeminiLiveA -> Icon(Icons.Rounded.AutoAwesome, "Gemini", tint = if (act.g.status == GeminiLiveStatus.SPEAKING) geminiPalette.tertiary else geminiPalette.primary, modifier = Modifier.size(inner * 0.78f))
            is Act.GeminiTaskA -> {
                val frac = if (act.t.max > 0) (act.t.progress.toFloat() / act.t.max).coerceIn(0f, 1f) else null
                ProgressRing(
                    if (act.t.indeterminate) null else frac,
                    geminiPalette.secondary,
                    Modifier.size(inner),
                    stroke = 2.4.dp,
                    animate = !s.reduceEffects,
                )
                Icon(Icons.Rounded.AutoAwesome, "Gemini", tint = geminiPalette.primary, modifier = Modifier.size(inner * 0.52f))
            }
            is Act.PairlyA -> {
                ProgressRing(act.p.progress, act.p.accent, Modifier.size(inner), stroke = 2.5.dp)
                Text(
                    act.p.pairNumber.ifBlank { "П" },
                    color = act.p.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold.island,
                )
            }
            is Act.AgyAgentA -> when (act.a.phase) {
                AgyPhase.THINKING, AgyPhase.COMPACTING -> {
                    ProgressRing(null, agyPhaseTint(act.a.phase), Modifier.size(inner), stroke = 2.4.dp, animate = !s.reduceEffects)
                    AgyGlyph(act.a.icon, inner * 0.54f, agyPhaseTint(act.a.phase))
                }
                AgyPhase.WAITING_APPROVAL -> AgyGlyph(act.a.icon, inner * 0.72f, Tints.Orange)
                AgyPhase.DONE -> Icon(Icons.Rounded.Check, tr("Готово", "Done"), tint = Tints.Green, modifier = Modifier.size(inner * 0.72f))
                AgyPhase.TOOLS, AgyPhase.RESPONSE -> AgyGlyph(act.a.icon, inner * 0.74f, agyPhaseTint(act.a.phase))
            }
            else -> Unit
        }
    }
}

/**
 * Свечение вокруг острова: десять колец, всё прозрачнее наружу, — мягкий ореол без размытия, в запасе окна.
 * У «Как вырез» верх прямой, как у самого острова.
 */
internal fun DrawScope.islandGlow(color: Color, alpha: Float, corner: Float, notch: Boolean = false,
    strength: Int = 50, spreadDp: Int = 10, softness: Int = 50,
    gpuShader: SolidGlowShader? = null, scratchPath: Path? = null,
) {
    if (strength <= 0 || spreadDp <= 0 || alpha <= 0f) return
    val spread = spreadDp.dp.toPx()
    if (Build.VERSION.SDK_INT >= 33 && gpuShader != null && drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
        val (peak, falloff) = solidGlowParams(alpha, strength, softness)
        gpuShader.configure(size, corner, notch, spread, color, peak, falloff)
        translate(-spread, -spread) {
            drawRect(gpuShader, size = Size(size.width + 2 * spread, size.height + 2 * spread))
        }
        return
    }
    val path = if (notch) (scratchPath ?: Path()) else null
    for (i in 1..10) {
        val d = spread * i / 10f
        val falloff = if (softness == 50) 1f else (1f - (i - 1) / 10f).pow((50 - softness) / 50f)
        val opacity = (0.06f * alpha * strength / 50f * falloff).coerceAtMost(0.35f)
        val w = size.width + 2 * d
        val h = size.height + 2 * d
        val r = (corner + d).coerceIn(0f, minOf(w, h) * 0.5f)
        if (!notch) {
            drawRoundRect(color, topLeft = Offset(-d, -d), size = Size(w, h), cornerRadius = CornerRadius(r, r), alpha = opacity)
        } else {
            path!!.rewind()
            path.addRoundRect(RoundRect(-d, -d, -d + w, -d + h, CornerRadius.Zero, CornerRadius.Zero, CornerRadius(r, r), CornerRadius(r, r)))
            drawPath(path, color, alpha = opacity)
        }
    }
}

/** Контур формы острова со скруглением [corner] в [topLeft] — для свечения, волн и кромки вокруг него. */
private fun DrawScope.islandOutline(topLeft: Offset, size: Size, corner: Float, notch: Boolean, draw: DrawScope.(Outline) -> Unit) {
    val outline = islandShape(corner.coerceAtLeast(0f).toDp(), notch).createOutline(size, layoutDirection, this)
    translate(topLeft.x, topLeft.y) { draw(outline) }
}

/** Прямоугольник той же формы, что остров: у «Как вырез» верхние углы прямые. */
fun DrawScope.drawIslandRect(
    color: Color,
    topLeft: Offset,
    size: Size,
    corner: Float,
    notch: Boolean,
    style: DrawStyle = Fill,
    alpha: Float = 1f,
) = islandOutline(topLeft, size, corner, notch) { drawOutline(it, color, alpha, style) }

fun DrawScope.drawIslandRect(
    brush: Brush,
    topLeft: Offset,
    size: Size,
    corner: Float,
    notch: Boolean,
    style: DrawStyle = Fill,
    alpha: Float = 1f,
) = islandOutline(topLeft, size, corner, notch) { drawOutline(it, brush, alpha, style) }

/** Форма острова: капсула со скруглениями или, у «Как вырез», прямой верх у края экрана. */
fun islandShape(corner: Dp, s: IslandSettings): RoundedCornerShape =
    if (s.notch) RoundedCornerShape(s.notchTopRadius.dp, s.notchTopRadius.dp, corner, corner) else RoundedCornerShape(corner)

fun islandShape(corner: Dp, notch: Boolean): RoundedCornerShape =
    if (notch) RoundedCornerShape(0.dp, 0.dp, corner, corner) else RoundedCornerShape(corner)

/** Форма острова со скруглением из анимации: рамка и стекло читают его при рисовании и обновляются без пересборки. */
internal class AnimatedIslandShape(
    private val corner: State<Dp>,
    private val notch: Boolean,
    private val topRadius: Int,
    private val smoothing: Float = 0f,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val bottom = corner.value.coerceAtLeast(0.dp)
        val top = if (notch) topRadius.coerceAtLeast(0).dp else bottom
        if (smoothing > 0f) {
            val topPx = with(density) { top.toPx() }
            val bottomPx = with(density) { bottom.toPx() }
            if (topPx > 0f || bottomPx > 0f) {
                val path = Path()
                buildContinuousRectPath(path, 0f, 0f, size.width, size.height, topPx, bottomPx, smoothing)
                return Outline.Generic(path)
            }
        }
        return RoundedCornerShape(top, top, bottom, bottom).createOutline(size, layoutDirection, density)
    }

    fun createInsetPath(size: Size, density: Density, topInset: Float, rightInset: Float, bottomInset: Float, leftInset: Float): Path {
        val bottom = corner.value.coerceAtLeast(0.dp)
        val top = if (notch) topRadius.coerceAtLeast(0).dp else bottom
        val topPx = with(density) { top.toPx() }
        val bottomPx = with(density) { bottom.toPx() }
        val rt = (topPx - maxOf(topInset, leftInset, rightInset)).coerceAtLeast(0f)
        val rb = (bottomPx - maxOf(bottomInset, leftInset, rightInset)).coerceAtLeast(0f)
        val path = Path()
        buildContinuousRectPath(
            path,
            leftInset,
            topInset,
            (size.width - leftInset - rightInset).coerceAtLeast(0f),
            (size.height - topInset - bottomInset).coerceAtLeast(0f),
            rt,
            rb,
            smoothing,
        )
        return path
    }
}

/** Заливка острова: цвет из «Цвета капсулы» с непрозрачностью из «Оформления». */
fun islandFill(s: IslandSettings): Color = Color(s.color).let { it.copy(alpha = it.alpha * s.islandOpacity.coerceIn(10, 100) / 100f) }

/**
 * Ширина раскрытого острова и широких плашек: по 13.83 dp с каждой стороны (как в islandcn / iPhone),
 * уже — по «Ширине раскрытого острова», но не уже капсулы и не шире экрана.
 */
fun expandedWidth(screen: Dp, s: IslandSettings): Dp {
    val full = (screen - (ISLANDCN_EXPANDED_SIDE_INSET_DP * 2f).dp).coerceAtMost(402.dp)
    return (full * (s.expandedWidthPercent.coerceIn(60, 100) / 100f)).coerceAtLeast((s.widthDp.dp + 60.dp).coerceAtMost(full))
}


/** Stable aggregate: notification update times must not switch between downloads every second. */
internal fun groupedProgress(items: List<com.akira.island.core.ProgressInfo>): com.akira.island.core.ProgressInfo? {
    if (items.isEmpty()) return null
    val first = items.minWithOrNull(compareBy<com.akira.island.core.ProgressInfo> { it.postTime }.thenBy { it.key })!!
    if (items.size == 1) return first
    val unknown = items.any { it.indeterminate || it.max <= 0 }
    return first.copy(key = "downloads", title = trf("Загрузок: {0}", "Downloads: {0}", items.size),
        progress = (items.sumOf { it.fraction.toDouble() } / items.size * 1000).toInt(), max = 1000,
        indeterminate = unknown, transferDetails = null)
}
