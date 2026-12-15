package com.akira.island.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.display.DisplayManager
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.akira.island.core.Controls
import com.akira.island.core.GlassTilt
import com.akira.island.core.GlassTiltFilter
import com.akira.island.core.glassTiltFromGravity
import com.akira.island.core.IslandBus
import com.akira.island.core.ServiceCommand
import com.akira.island.core.tr
import com.akira.island.R
import com.akira.island.core.LangScope
import com.akira.island.data.IslandSettings
import com.akira.island.data.LandscapeMode
import com.akira.island.data.LockScreenMode
import com.akira.island.data.SettingsRepo
import com.akira.island.data.shouldUpdateDeadlines
import com.akira.island.island.Egg
import com.akira.island.island.ISLAND_PAD_DP
import com.akira.island.island.IslandOverlay
import com.akira.island.island.IslandTheme
import com.akira.island.island.IslandType
import com.akira.island.island.Rotated
import com.akira.island.update.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.Flow
import com.akira.island.face.FaceUnlockState
import com.akira.island.face.FacePhase
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Служба спец. возможностей: только она может рисовать поверх строки состояния
 * (TYPE_ACCESSIBILITY_OVERLAY), поэтому капсула живёт здесь.
 *
 * Окон два. Окно рисования — полоса во всю ширину экрана, сквозь неё проходят касания. Её размер
 * не меняется, пока остров работает: при перекладке окна система на миг показывает старую картинку
 * в новом месте или, на некоторых оболочках (ColorOS), не показывает окно вовсе — остров мигает.
 * Меняется оно только с настройками и поворотом экрана. Невидимое окно касаний лежит ровно над
 * островом и передаёт касания в окно рисования; его перекладывают, когда остров замер.
 */
class IslandService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val a11yExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "island-a11y").apply { isDaemon = true } }
    private val a11yDispatcher = a11yExecutor.asCoroutineDispatcher()
    private val handler = Handler(Looper.getMainLooper())
    private val windowsLock = Any()
    private var pendingShade = false
    private var pendingForeground = false
    private var pendingReply = false
    private var pendingGeminiScan = false
    private val windowsTrigger = Channel<Unit>(Channel.CONFLATED)
    private data class WindowStateRequest(val pkg: String, val cls: String, val checkShade: Boolean)
    private var pendingWindowState: WindowStateRequest? = null
    private var wm: WindowManager? = null
    private var display: FrameLayout? = null
    private var touch: TouchRoot? = null
    private var networkRateMonitor: NetworkRateMonitor? = null
    private var backdrop: IslandBackdropBlur? = null
    private var bubbleBackdrop: IslandBackdropBlur? = null
    private var backdropGeometry: com.akira.island.island.BackdropGeometry? = null
    private var backdropPending = false
    private var backdropSampler: (() -> Unit)? = null
    private var backdropClosed = false
    private val backdropUpdate = Runnable {
        if (backdropPending && !backdropClosed) {
            backdropPending = false
            updateBackdrop()
        }
    }
    private val owner = OverlayLifecycleOwner()
    private var events: SystemEvents? = null
    private var faceUnlock: com.akira.island.face.FaceUnlockController? = null
    private var geminiMonitor: GeminiAssistantMonitor? = null
    private var geminiShizuku: GeminiShizukuController? = null
    private var torch: TorchController? = null
    private var alarm: TimerAlarm? = null
    private var calls: CallMonitor? = null
    private var navReader: NavScreenReader? = null
    private var clockReader: ClockScreenReader? = null
    private var payReader: PayScreenReader? = null
    private var scrollToTop: ScrollToTop? = null
    private var alarmMonitor: AlarmMonitor? = null
    private var screenEvents = false
    private var connected = false
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    /** Экран блокировки был на экране — ждём, когда он уйдёт, чтобы сразу показать разблокировку */
    private var keyguardShown = false

    /** Клавиатура уже появлялась, пока открыт ввод ответа: когда её спрячут, ввод закрывается */
    private var keyboardSeen = false
    /** Звонит таймер или идёт входящий вызов; [wakeBlocked] — экран выключили кнопкой, пока звонило */
    private var alerting = false
    private var wakeBlocked = false
    private var lastScreenOn = true
    private var replySince = 0L
    @Volatile private var imeSnapshot = ImeSnapshot(0L, emptySet())

    private var tiltOn = false
    private val tiltFilter = GlassTiltFilter()
    private var screenRotation = Surface.ROTATION_0
    private val tiltListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val next = tiltFilter.update(glassTiltFromGravity(e.values[0], e.values[1], screenRotation,
                IslandBus.contentRotation.value), e.timestamp)
            val previous = IslandBus.glassTilt.value
            if (abs(next.x - previous.x) > 0.015f || abs(next.y - previous.y) > 0.015f) IslandBus.glassTilt.value = next
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private var compactBand = false
    private var contentBottomPx = 0
    private val shrinkBand = Runnable { tryCompactBand() }

    private var visible = true
    private var overlayContentVisible = true
    private var backdropMoving = false
    private var lastRequestedFrameRate = Float.NaN
    private var hintSession: android.os.PerformanceHintManager.Session? = null
    private var lastHintTargetNs = 0L
    private val thermalListener = if (Build.VERSION.SDK_INT >= 29) {
        PowerManager.OnThermalStatusChangedListener { status ->
            handler.post {
                if (!connected) return@post
                IslandBus.thermalThrottled.value = status >= PowerManager.THERMAL_STATUS_MODERATE
                val severe = status >= PowerManager.THERMAL_STATUS_SEVERE
                if (IslandBus.thermalSevere.value != severe) {
                    IslandBus.thermalSevere.value = severe
                    scheduleBackdrop()
                }
            }
        }
    } else null
    private var body = Rect.Zero
    private var bubble = Rect.Zero
    private var touchPending = false
    private var inPreDraw = false
    private val backdropRect = android.graphics.Rect()
    private val touchOrigin = IntArray(2)
    private var lastTouchApplyMs = 0L
    private var lastTouchUsable = false
    private var touchSettleScheduled = false
    private val touchSettle = Runnable {
        touchSettleScheduled = false
        updateTouchWindow(force = true)
    }
    private val touchUpdate = Runnable {
        touchPending = false
        updateTouchWindow(force = false)
    }
    /** Скриншот без острова: снимок — когда окно уже прозрачное, остров возвращается после */
    private val shoot = Runnable {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
    }
    private val showAgain = Runnable { display?.alpha = 1f; scheduleBackdrop() }
    private val launchGeminiScreen = Runnable { triggerSystemAssistantOverlay() }
    private val restoreAfterGeminiScreen = Runnable { display?.alpha = 1f; scheduleBackdrop() }

    /** Поворот экрана: при «У камеры» в альбомной ориентации окно острова встаёт у края с камерой */
    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private var displayStateInitialized = false
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && readDisplayState()) {
                applyCurrentSettings()
            }
        }
    }

    private val displayParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "DynamicIsland"
        cutoutAlways()
    }

    private val touchParams = WindowManager.LayoutParams(
        1,
        1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        title = "DynamicIslandTouch"
        flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        x = -10
        y = -10
        cutoutAlways()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        SettingsRepo.init(this)
        // Android may reconnect this same service instance. Do not create duplicate collectors/windows.
        if (connected) {
            applyCurrentSettings()
            return
        }
        connected = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        IslandBus.landscape.value = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        readDisplayState()
        // Поворот на 180° (из одной альбомной в другую) конфигурацию не меняет — о нём сообщает только экран
        runCatching { displays?.registerDisplayListener(displayListener, handler) }
        if (Build.VERSION.SDK_INT >= 29) {
            thermalListener?.let { l -> runCatching { power?.addThermalStatusListener(l) } }
        }

        createWindows()
        scope.launch {
            combine(listOf<Flow<*>>(IslandBus.expanded, IslandBus.notice, IslandBus.messageDetail, IslandBus.reply,
                IslandBus.payReady, IslandBus.egg, IslandBus.calibrating, IslandBus.calls, IslandBus.timer,
                IslandBus.geminiOverlay, IslandBus.contentRotation, IslandBus.widthPreviewUntil, FaceUnlockState.phase)) { }
                .collect { refreshBand() }
        }
        KeepAliveService.sync(this)
        IslandTile.refresh(this)
        events = SystemEvents(this).also { runCatching { it.start() } }
        keyguardShown = keyguard?.isKeyguardLocked == true
        torch = TorchController(this).also { runCatching { it.start() } }
        alarm = TimerAlarm(this, scope).also { runCatching { it.start() } }
        calls = CallMonitor(this, scope).also { runCatching { it.start() } }
        navReader = NavScreenReader(this, scope, a11yDispatcher, a11yExecutor)
        clockReader = ClockScreenReader(this, scope, a11yDispatcher).also { ClockControl.reader = it }
        payReader = PayScreenReader(this, scope, a11yDispatcher)
        scope.launch(a11yDispatcher) {
            ClockApps.packages(this@IslandService)
            PayMonitor.warmUp(this@IslandService)
        }
        scope.launch(a11yDispatcher) {
            for (unit in windowsTrigger) {
                var doShade: Boolean
                var doFg: Boolean
                var doReply: Boolean
                var doGemini: Boolean
                var stateReq: WindowStateRequest?
                synchronized(windowsLock) {
                    doShade = pendingShade; pendingShade = false
                    doFg = pendingForeground; pendingForeground = false
                    doReply = pendingReply; pendingReply = false
                    doGemini = pendingGeminiScan; pendingGeminiScan = false
                    stateReq = pendingWindowState; pendingWindowState = null
                }
                if (!IslandBus.screenOn.value) continue
                val settings = SettingsRepo.current
                val lockedByKeyguard = keyguard?.isKeyguardLocked == true
                var shadeResult: Boolean? = null
                var fgResult: Pair<String, String>? = null
                var shouldUpdateReqFg = false
                var kbResult: Boolean? = null
                var geminiResult: Boolean? = null
                val scanGemini = doGemini || (settings.cardGemini && settings.geminiPowerReact && (doFg || stateReq != null))
                val req = stateReq
                withWindowSnapshot { openWindows ->
                    if (doShade) {
                        shadeResult = if (lockedByKeyguard) false else runCatching { openWindows.any(::isShadeWindow) }.getOrDefault(false)
                    }
                    if (req != null && req.pkg != "com.android.systemui" && !isKeyboard(req.pkg, req.cls) &&
                        !(req.pkg == packageName && !req.cls.endsWith("Activity"))
                    ) {
                        val focused = foregroundWindow(openWindows)
                        shouldUpdateReqFg = focused == null || req.pkg == focused.first
                    } else if (doFg) {
                        fgResult = foregroundWindow(openWindows)
                    }
                    if (doReply) {
                        kbResult = keyboardShown(openWindows)
                    }
                    if (scanGemini) {
                        geminiResult = runCatching {
                            openWindows.any { window ->
                                val root = window.root ?: return@any false
                                val wPkg = root.packageName?.toString().orEmpty()
                                val wCls = root.className?.toString().orEmpty()
                                val wTitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) window.title?.toString() else null
                                @Suppress("DEPRECATION")
                                root.recycle()
                                isGeminiAssistantWindow(wPkg, wCls, window.type, wTitle)
                            }
                        }.getOrDefault(false)
                    }
                }
                withContext(Dispatchers.Main.immediate) {
                    shadeResult?.let { applyShadeState(it, settings.collapseOnShade) }
                    geminiResult?.let { geminiMonitor?.onWindowScan(it) }
                    if (req != null && shouldUpdateReqFg) {
                        updateForeground(req.pkg, req.cls)
                    } else {
                        fgResult?.let { (pkg, cls) ->
                            if (pkg != IslandBus.foregroundPackage.value) updateForeground(pkg, cls)
                        }
                    }
                    kbResult?.let { kb ->
                        if (IslandBus.reply.value != null) {
                            if (kb) {
                                keyboardSeen = true
                            } else if (keyboardSeen && SystemClock.elapsedRealtime() - replySince > 1000) {
                                IslandBus.reply.value = null
                            }
                        }
                    }
                }
            }
        }
        scrollToTop = ScrollToTop(scope, { windows },
            canRun = { IslandBus.screenOn.value && !IslandBus.locked.value && !IslandBus.keyguard.value &&
                keyguard?.isKeyguardLocked == false && power?.isInteractive == true },
            isExcluded = { pkg, cls -> pkg == packageName || pkg == "com.android.systemui" || isKeyboard(pkg, cls) },
            report = { result ->
                val message = when (result) {
                    ScrollTopResult.UNSUPPORTED -> tr("На этом экране нет доступной прокрутки вверх", "No supported upward scroll action on this screen")
                    ScrollTopResult.LIMIT_REACHED -> tr("Прокрутка остановлена. Повторите жест, чтобы продолжить.", "Scrolling stopped. Repeat the gesture to continue.")
                    else -> null
                }
                if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            })
        alarmMonitor = AlarmMonitor(this).also { runCatching { it.start() } }
        WeatherRepo.start(this, scope)
        IslandBus.serviceRunning.value = display != null && touch != null
        faceUnlock = com.akira.island.face.FaceUnlockController(this, scope).also { it.start() }
        geminiMonitor = GeminiAssistantMonitor(this, scope).also { it.start() }
        geminiShizuku = GeminiShizukuController(this, scope) { active -> geminiMonitor?.onShizukuSession(active) }.also { it.start() }
        Controls.hideGeminiOverlayAction = {
            geminiMonitor?.clearOverlay()
            geminiShizuku?.hideAssistant() ?: false
        }
        networkRateMonitor = NetworkRates.monitor().also { it.start(scope) }

        // Входящий смахнули — он скрыт, пока звонит; перестал звонить — следующий входящий снова в острове.
        // Здесь, а не в острове: пока остров спрятан, он не рисуется и ничего бы не сбросил
        scope.launch {
            IslandBus.calls.map { calls -> calls.values.any { it.incoming } }.distinctUntilChanged()
                .collect { ringing -> if (!ringing) IslandBus.callHidden.value = false }
        }

        // То, что умеет только служба: скриншот, блокировка, выключение и прокрутка по жесту
        scope.launch {
            IslandBus.commands.collect { cmd ->
                when (cmd) {
                    ServiceCommand.SCREENSHOT -> screenshotWithoutIsland()
                    ServiceCommand.LOCK -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                    ServiceCommand.TURN_OFF -> disableSelf()
                    ServiceCommand.SCROLL_TOP -> scrollToTop?.request()
                    ServiceCommand.ASK_GEMINI_SCREEN -> askGeminiAboutScreen()
                }
            }
        }

        // Пока вводят ответ на уведомление, окну нужен фокус, иначе клавиатура не покажется
        scope.launch {
            IslandBus.reply.collect {
                keyboardSeen = false
                replySince = SystemClock.elapsedRealtime()
                setInputFocus(it != null)
            }
        }
        // Звонит таймер, будильник «Часов» или входящий вызов: экран включается и не гаснет, пока звонит
        scope.launch {
            combine(IslandBus.timer, IslandBus.calls, IslandBus.ringingAlarms, IslandBus.screenOn) { t, calls, alarms, on ->
                (t?.ringing == true || calls.values.any { it.incoming } || alarms.isNotEmpty()) to on
            }.distinctUntilChanged().collect { (alert, on) -> onAlert(alert, on) }
        }
        // Экран погас — дальше будет экран блокировки, ждём его ухода; оплаты телефоном уже не будет
        scope.launch {
            IslandBus.screenOn.collect {
                readDisplayState()
                applyCurrentSettings()
                if (!it) {
                    scrollToTop?.cancel()
                    IslandBus.shadeOpen.value = false
                    keyguardShown = true
                    PayMonitor.clearReady()
                }
            }
        }
        // Телефон заблокировали — отвечать с экрана блокировки нельзя
        scope.launch { IslandBus.locked.collect { if (it) { IslandBus.reply.value = null; scrollToTop?.cancel() } } }
        scope.launch { IslandBus.keyguard.collect { if (it) scrollToTop?.cancel() } }

        // Новая версия на GitHub: проверка сама ограничена разом в 3 часа, здесь только будим её
        scope.launch {
            while (isActive) {
                if (IslandBus.screenOn.value) UpdateChecker.check(this@IslandService, force = false, announce = true)
                delay(60 * 60 * 1000L)
            }
        }

        // Датчик не нужен при выключенном экране, статичных эффектах и экономии заряда.
        scope.launch {
            combine(SettingsRepo.state, IslandBus.screenOn, IslandBus.powerSave) { saved, on, saving ->
                val s = saved.forPowerSave(saving)
                s.liquidGlass && s.enabled && !s.reduceEffects && on
            }
                .distinctUntilChanged()
                .collect { refreshTilt() }
        }

        scope.launch {
            combine(SettingsRepo.state, IslandBus.landscape, IslandBus.offSchedule, IslandBus.keyguard, IslandBus.displayRotation) { s, land, _, kg, rot ->
                Placement(s, land, kg, rot)
            }.collect { p -> applySettings(p.s, p.landscape, p.keyguard, p.rotation) }
        }

        scope.launch {
            IslandBus.chrono.map { items -> items.values.any { it.screenRecording } }
                .distinctUntilChanged().collect { applyCurrentSettings() }
        }

        // «По расписанию»: проверяем ровно на границах часов и со включением экрана (пока телефон спит, ожидание стоит)
        scope.launch {
            val schedule = SettingsRepo.state.map { Triple(it.scheduleOn, it.scheduleFrom, it.scheduleTo) to it.hideOnAod }
                .distinctUntilChanged()
            combine(schedule, IslandBus.screenOn, IslandBus.displayState, IslandBus.screenWakeRevision) { (hours, hideOnAod), on, state, wake ->
                Triple(hours, wake, shouldUpdateDeadlines(on, state, hideOnAod))
            }.distinctUntilChanged()
                .collectLatest { (hours, _, updateDeadlines) ->
                    if (!updateDeadlines) return@collectLatest
                    val (on) = hours
                    while (true) {
                        val now = Calendar.getInstance()
                        IslandBus.offSchedule.value = !SettingsRepo.current.inSchedule(now.get(Calendar.HOUR_OF_DAY))
                        if (!on) break
                        val next = (now.clone() as Calendar).apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        delay(next.timeInMillis - now.timeInMillis + 500)
                    }
                }
        }

        // Обновились — один раз карточка «Обновлено», как в ролике (первая установка молчит)
        val version = UpdateChecker.currentVersion(this)
        val seen = SettingsRepo.current.islandVersion
        if (seen != version) {
            if (seen.isNotEmpty() && SettingsRepo.current.autoUpdateCheck) {
                IslandBus.post(UpdateChecker.updatedNotice(this, version))
            }
            SettingsRepo.update { copy(islandVersion = version) }
        }

        scope.launch {
            combine(
                IslandBus.fxActive,
                SettingsRepo.state.map { it.fxRate }.distinctUntilChanged(),
                IslandBus.powerSave,
            ) { _, _, _ -> Unit }.collect { updateRequestedFrameRate() }
        }
        // Пасхалка: та самая песня играет — остров празднует (эффектам хватает высоты окна)
        Egg.watch(this, scope)
    }

    private fun createWindows() {
        backdropClosed = false
        val compose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                IslandTheme {
                    LangScope {
                        // «У камеры» в альбомной ориентации: остров повёрнут к краю с камерой, как будто экран не поворачивали
                        val rotation by IslandBus.contentRotation.collectAsState()
                        Rotated(rotation) {
                            IslandOverlay(
                                // До целых пикселей: доли пикселя в конце пружины не двигают окна
                                onBodyBounds = { r -> val q = r.snapped(); if (q != body) { body = q; onBoundsChanged() } },
                                onBubbleBounds = { r -> val q = r.snapped(); if (q != bubble) { bubble = q; onBoundsChanged() } },
                                onIdleNetworkVisible = { NetworkRates.idleVisible.value = it },
                                rotation = rotation,
                                onBackdropSampler = { sampler ->
                                    backdropSampler = sampler
                                    if (sampler == null) { backdropGeometry = null; scheduleBackdrop() }
                                },
                                onBackdropShape = { geometry ->
                                    if (backdropGeometry != geometry) {
                                        backdropGeometry = geometry
                                        scheduleBackdrop()
                                    }
                                },
                                onContentVisible = { shown ->
                                    if (overlayContentVisible != shown) {
                                        overlayContentVisible = shown
                                        refreshTilt()
                                    }
                                },
                                onBackdropMotion = { moving ->
                                    if (backdropMoving != moving) {
                                        backdropMoving = moving
                                        updateRequestedFrameRate()
                                        updateAdpfHint(moving)
                                        if (!moving) refreshBand()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        val drawRoot = object : FrameLayout(this) {
            // Пока вводят ответ, окно острова в фокусе и «Назад» приходит сюда: закрываем ввод, а не глотаем жест
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && IslandBus.reply.value != null) {
                    if (event.action == KeyEvent.ACTION_UP) IslandBus.reply.value = null
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        drawRoot.addView(compose)
        drawRoot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleTouchWindow() }
        drawRoot.viewTreeObserver.addOnPreDrawListener {
            inPreDraw = true
            try {
                // Sample animated graphics-layer transforms even when content itself is cached.
                if (SettingsRepo.current.usesBackdropBlur && (backdropMoving || backdropGeometry == null)) backdropSampler?.invoke()
                // Layout has supplied the current bounds; prepare the material before foreground draw.
                if (backdropPending) backdropUpdate.run()
            } finally {
                inPreDraw = false
            }
            true
        }
        owner.create()
        owner.attach(drawRoot)
        placeDisplayWindow(SettingsRepo.current, IslandBus.contentRotation.value)
        runCatching { wm?.addView(drawRoot, displayParams) }.onSuccess { display = drawRoot }

        val touchRoot = TouchRoot(this, { display }, ::onOutsideTouch)
        runCatching { wm?.addView(touchRoot, touchParams) }.onSuccess { touch = touchRoot }
        scope.launch {
            combine(SettingsRepo.state, IslandBus.expanded, IslandBus.screenOn, IslandBus.powerSave, IslandBus.locked) {
                    _, _, _, _, _ -> Unit
            }.collect { scheduleBackdrop() }
        }
    }

    /**
     * Касание мимо раскрытого острова сворачивает его, если не включено сохранение карточки.
     * Касание мимо поля ответа закрывает ввод по прежнему правилу клавиатуры.
     * Нажатия на клавиатуру тоже приходят сюда как «мимо» (она — отдельное окно), а где именно
     * коснулись, система не сообщает. Поэтому, пока клавиатура на экране, ввод не закрываем:
     * его закрывает «Назад» (клавиатура прячется) или смахивание плашки вверх.
     */
    private fun onOutsideTouch() {
        val replyOpen = IslandBus.reply.value != null
        when (com.akira.island.core.outsideTouchDecision(IslandBus.expanded.value, IslandBus.messageDetail.value,
            replyOpen, replyOpen && keyboardShown(), SettingsRepo.current.keepExpandedOnOutsideTouch)) {
            com.akira.island.core.OutsideTouchDecision.KEEP -> Unit
            com.akira.island.core.OutsideTouchDecision.CLOSE_REPLY -> IslandBus.reply.value = null
            com.akira.island.core.OutsideTouchDecision.COLLAPSE -> {
                IslandBus.messageDetail.value = false
                Controls.collapse()
            }
        }
    }

    /** Видна ли клавиатура. Если список окон недоступен, считаем, что видна, — так ввод не оборвётся. */
    private fun keyboardShown(): Boolean = withWindowSnapshot { keyboardShown(it) }

    private fun keyboardShown(openWindows: List<AccessibilityWindowInfo>): Boolean = runCatching {
        openWindows.isEmpty() || openWindows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    }.getOrDefault(true)

    private fun applyCurrentSettings() {
        applySettings(SettingsRepo.current, IslandBus.landscape.value,
            IslandBus.keyguard.value, IslandBus.displayRotation.value)
        scheduleBackdrop()
    }

    private fun scheduleBackdrop() {
        if (backdropClosed || (backdrop == null && (!SettingsRepo.current.usesBackdropBlur || Build.VERSION.SDK_INT < 31))) return
        val s = SettingsRepo.current
        if (!s.enabled || !visible || !IslandBus.screenOn.value || IslandBus.locked.value ||
            IslandBus.powerSave.value || s.reduceEffects || !s.usesBackdropBlur) {
            backdrop?.hide(); bubbleBackdrop?.hide()
        }
        if (backdropPending) return
        backdropPending = true
        if (inPreDraw) return
        val view = display
        if (view?.isAttachedToWindow == true) view.postInvalidateOnAnimation()
        else handler.post(backdropUpdate)
    }

    private fun updateBackdrop() {
        val s = SettingsRepo.current
        val allowed = backdropAllowed(s.usesBackdropBlur, s.enabled, visible && display?.alpha == 1f,
            IslandBus.screenOn.value, IslandBus.locked.value, IslandBus.powerSave.value,
            s.reduceEffects || IslandBus.thermalSevere.value, backdropGeometry?.usable == true)
        if (!allowed || Build.VERSION.SDK_INT < 31) {
            backdrop?.hide(); bubbleBackdrop?.hide()
            if (!s.usesBackdropBlur) {
                backdrop?.close(); backdrop = null
                bubbleBackdrop?.close(); bubbleBackdrop = null
            }
            return
        }
        val view = display ?: return
        val geometry = backdropGeometry
        if (geometry != null && backdropTransmits(s, geometry.card) && !body.isEmpty && !geometry.area.isEmpty) {
            val layer = backdrop ?: IslandBackdropBlur(this, view).also { backdrop = it }
            backdropRect.set(ceil(geometry.area.left).toInt(), ceil(geometry.area.top).toInt(),
                floor(geometry.area.right).toInt(), floor(geometry.area.bottom).toInt())
            layer.update(backdropRect, geometry.bottomRadius, true,
                geometry.topRadius, strengthPercent = s.glassBlurStrength)
        } else backdrop?.hide()
        if (!IslandBus.expanded.value && !bubble.isEmpty && backdropTransmits(s, card = false)) {
            val layer = bubbleBackdrop ?: IslandBackdropBlur(this, view).also { bubbleBackdrop = it }
            backdropRect.set(floor(bubble.left).toInt(), floor(bubble.top).toInt(),
                ceil(bubble.right).toInt(), ceil(bubble.bottom).toInt())
            layer.update(backdropRect, minOf(bubble.width, bubble.height)/2f, true,
                strengthPercent = s.glassBlurStrength)
        } else bubbleBackdrop?.hide()
    }

    private fun isAmbientDisplay(): Boolean {
        val state = IslandBus.displayState.value
        return !IslandBus.screenOn.value || state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND || state == Display.STATE_OFF
    }

    private fun applySettings(s: IslandSettings, landscape: Boolean, keyguard: Boolean, rotation: Int) {
        IslandType.apply(this, s)
        // Read SystemUI panel identifiers only for features that react to the notification shade.
        val checkShade = s.collapseOnShade || s.faceUnlockOnly
        if (!checkShade) IslandBus.shadeOpen.value = false
        serviceInfo?.let { info ->
            val wanted = if (checkShade) info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                else info.flags and AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS.inv()
            if (wanted != info.flags) {
                info.flags = wanted
                runCatching { serviceInfo = info }
            }
        }
        visible = s.enabled && !(s.hideWhileRecording && IslandBus.chrono.value.values.any { it.screenRecording }) &&
            !(landscape && s.landscape == LandscapeMode.HIDE) && !IslandBus.offSchedule.value &&
            !(keyguard && s.lockScreen == LockScreenMode.HIDE) && !(s.hideOnAod && isAmbientDisplay())
        // «У камеры»: в альбомной ориентации остров повёрнут к краю с камерой; иначе — как обычно, сверху
        val turn = if (landscape && s.landscape == LandscapeMode.CAMERA) rotation else 0
        IslandBus.contentRotation.value = turn
        IslandBus.overlayVisible.value = visible
        display?.visibility = if (visible) View.VISIBLE else View.GONE
        // Остров спрятан — выключен, вне расписания, на экране блокировки или в повороте (скажем, смотрят видео):
        // Compose в его окне не рисует и не просыпается ради анимаций и эквалайзера, пока остров снова не покажется.
        // С погашенным экраном так не делаем: включили экран — остров сразу показывает то, что есть сейчас,
        // а украшения и без того ждут экрана
        owner.setActive(shouldRunOverlayComposition(visible, IslandBus.screenOn.value, IslandBus.displayState.value, s.hideOnAod))
        refreshTilt()
        if (!visible) Controls.collapse()
        if (placeDisplayWindow(s, turn)) display?.let { v -> runCatching { wm?.updateViewLayout(v, displayParams) } }
        updateTouchWindow()
        updateRequestedFrameRate()
    }

    private fun updateRequestedFrameRate() {
        if (Build.VERSION.SDK_INT < 35) return
        val view = display ?: return
        val fps = SettingsRepo.current.forPowerSave(IslandBus.powerSave.value).fxRate.fps
        val rate = requestedOverlayFrameRate(backdropMoving, IslandBus.fxActive.value, fps)
        val apiRate = when {
            backdropMoving -> View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            rate > 0f -> rate
            else -> View.REQUESTED_FRAME_RATE_CATEGORY_LOW
        }
        if (apiRate != lastRequestedFrameRate) {
            lastRequestedFrameRate = apiRate
            runCatching { view.setRequestedFrameRate(apiRate) }
        }
    }

    private fun updateAdpfHint(moving: Boolean) {
        if (Build.VERSION.SDK_INT < 31) return
        val targetNs = if (moving) 8_333_333L else 16_666_667L
        if (moving && hintSession == null) {
            hintSession = runCatching {
                getSystemService(android.os.PerformanceHintManager::class.java)
                    ?.createHintSession(intArrayOf(android.os.Process.myTid()), targetNs)
            }.getOrNull()
            lastHintTargetNs = targetNs
            return
        }
        if (targetNs != lastHintTargetNs) {
            lastHintTargetNs = targetNs
            runCatching { hintSession?.updateTargetWorkDuration(targetNs) }
        }
    }

    /**
     * Где окно острова: обычно — полоса сверху во всю ширину, высотой с раскрытый остров; «У камеры»
     * в альбомной ориентации — такая же полоса вдоль края с камерой. Возвращает true, если что-то поменялось.
     */
    private fun placeDisplayWindow(s: IslandSettings, rotation: Int): Boolean {
        val band = overlayBandPx(compactBand && rotation == 0, contentBottomPx, dp(s.glowSpread.coerceAtLeast(0) + 28), dp(96), dp(windowBandDp(s)))
        val offsetDp = s.topOffsetDp - ISLAND_PAD_DP
        val offset = if (offsetDp % 1f == 0f) dp(offsetDp.toInt()) else
            kotlin.math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, offsetDp, resources.displayMetrics)).toInt()
        val p = displayParams
        val old = listOf(p.width, p.height, p.x, p.y, p.gravity)
        if (rotation == 0) {
            p.width = WindowManager.LayoutParams.MATCH_PARENT
            p.height = band
            p.gravity = Gravity.TOP or Gravity.START
            p.x = 0
            p.y = offset
        } else {
            p.width = band
            p.height = WindowManager.LayoutParams.MATCH_PARENT
            p.gravity = (if (rotation < 0) Gravity.LEFT else Gravity.RIGHT) or Gravity.TOP
            p.x = offset
            p.y = 0
        }
        return old != listOf(p.width, p.height, p.x, p.y, p.gravity)
    }

    /** Поворот экрана: камера слева (90°) — остров повёрнут на −90°, камера справа (270°) — на 90°. */
    private fun readDisplayState(): Boolean {
        val current = runCatching { displays?.getDisplay(Display.DEFAULT_DISPLAY) }.getOrNull()
        val nextState = current?.state ?: Display.STATE_UNKNOWN
        val rotation = current?.rotation ?: Surface.ROTATION_0
        if (displayStateInitialized && nextState == IslandBus.displayState.value && rotation == screenRotation) return false
        displayStateInitialized = true
        IslandBus.displayState.value = nextState
        screenRotation = rotation
        IslandBus.displayRotation.value = when (rotation) {
            Surface.ROTATION_90 -> -90
            Surface.ROTATION_270 -> 90
            else -> 0
        }
        return true
    }

    /**
     * Скриншот без острова. Системный скриншот кнопками острову не подвластен: Android не даёт прятать
     * наложение от него. Поэтому снимок делает сам остров: окно становится прозрачным, через кадр-другой
     * Android снимает экран уже без него, потом остров возвращается.
     */
    private fun screenshotWithoutIsland() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        Controls.collapse()
        backdrop?.hide()
        bubbleBackdrop?.hide()
        val view = display ?: return
        view.alpha = 0f
        handler.removeCallbacks(shoot)
        handler.removeCallbacks(showAgain)
        handler.postDelayed(shoot, 250)
        handler.postDelayed(showAgain, 1_600)
    }

    private fun askGeminiAboutScreen() {
        Controls.collapse()
        backdrop?.hide()
        bubbleBackdrop?.hide()
        display?.alpha = 0f
        handler.removeCallbacks(launchGeminiScreen)
        handler.removeCallbacks(restoreAfterGeminiScreen)
        handler.postDelayed(launchGeminiScreen, 140)
        handler.postDelayed(restoreAfterGeminiScreen, 750)
    }

    private fun triggerSystemAssistantOverlay() {
        val useShizuku = SettingsRepo.current.cardGemini && SettingsRepo.current.geminiShizuku &&
            GeminiShizukuState.status.value == GeminiShizukuStatus.CONNECTED
        if (useShizuku) {
            scope.launch(Dispatchers.IO) {
                val ok = geminiShizuku?.showAssistant() == true
                if (!ok) {
                    withContext(Dispatchers.Main.immediate) { launchAssistIntent() }
                }
            }
            return
        }
        launchAssistIntent()
    }

    private fun launchAssistIntent() {
        val opened = listOf(Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND).any { action ->
            runCatching {
                startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
        if (!opened) Controls.openGemini(this)
    }

    private fun needsTallWindow(): Boolean = IslandBus.expanded.value || IslandBus.notice.value != null ||
        IslandBus.messageDetail.value || IslandBus.reply.value != null || IslandBus.payReady.value != null ||
        IslandBus.egg.value || IslandBus.calibrating.value || IslandBus.calls.value.values.any { it.incoming } ||
        IslandBus.timer.value?.ringing == true || IslandBus.geminiOverlay.value != null ||
        IslandBus.contentRotation.value != 0 || SystemClock.elapsedRealtime() < IslandBus.widthPreviewUntil.value ||
        FaceUnlockState.phase.value != FacePhase.HIDDEN

    private fun applyBand() {
        if (placeDisplayWindow(SettingsRepo.current, IslandBus.contentRotation.value))
            display?.let { runCatching { wm?.updateViewLayout(it, displayParams) } }
    }

    private fun setBand(compact: Boolean) {
        if (compactBand == compact) return
        compactBand = compact
        applyBand()
    }

    private fun refreshBand() {
        handler.removeCallbacks(shrinkBand)
        if (needsTallWindow()) setBand(false) else handler.postDelayed(shrinkBand, 700)
    }

    private fun tryCompactBand() {
        if (needsTallWindow()) return
        if (backdropMoving) { handler.postDelayed(shrinkBand, 300); return }
        contentBottomPx = ceil(maxOf(body.bottom, bubble.bottom)).toInt()
        if (compactBand) applyBand() else setBand(true)
    }

    private fun onBoundsChanged() {
        if (compactBand && ceil(maxOf(body.bottom, bubble.bottom)).toInt() + dp(12) > displayParams.height) {
            setBand(false)
            refreshBand()
        }
        scheduleBackdrop()
        scheduleTouchWindow()
    }

    private fun scheduleTouchWindow() {
        if (touchPending) return
        touchPending = true
        val view = display
        if (view?.isAttachedToWindow == true) view.postOnAnimation(touchUpdate)
        else handler.post(touchUpdate)
    }

    private fun updateTouchWindow(force: Boolean = true) {
        val view = touch ?: return
        val area = when {
            body.isEmpty -> bubble
            bubble.isEmpty -> body
            else -> Rect(
                minOf(body.left, bubble.left), minOf(body.top, bubble.top),
                maxOf(body.right, bubble.right), maxOf(body.bottom, bubble.bottom),
            )
        }
        display?.getLocationOnScreen(touchOrigin)
        val left = touchOrigin[0] + floor(area.left).toInt()
        val right = touchOrigin[0] + ceil(area.right).toInt()
        val bottom = touchOrigin[1] + ceil(area.bottom).toInt()
        val top = maxOf(touchOrigin[1] + floor(area.top).toInt(), if (IslandBus.contentRotation.value == 0) dp(STATUS_BAR_SWIPE_DP) else 0)
        val usable = visible && IslandBus.screenOn.value && !area.isEmpty && bottom > top && right > left
        val x = if (usable) left else -10
        val y = if (usable) top else -10
        val w = if (usable) right - left else 1
        val h = if (usable) bottom - top else 1
        val flags = if (usable) touchParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else touchParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (touchParams.x == x && touchParams.y == y && touchParams.width == w && touchParams.height == h &&
            touchParams.flags == flags
        ) {
            if (touchSettleScheduled) {
                handler.removeCallbacks(touchSettle)
                touchSettleScheduled = false
            }
            return
        }
        val usableChanged = usable != lastTouchUsable
        if (!force) {
            val waitMs = touchUpdateDelayMs(SystemClock.elapsedRealtime(), lastTouchApplyMs, usableChanged)
            if (waitMs > 0L) {
                if (!touchSettleScheduled) {
                    touchSettleScheduled = true
                    handler.postDelayed(touchSettle, waitMs)
                }
                return
            }
        }
        if (touchSettleScheduled) {
            handler.removeCallbacks(touchSettle)
            touchSettleScheduled = false
        }
        touchParams.x = x
        touchParams.y = y
        touchParams.width = w
        touchParams.height = h
        touchParams.flags = flags
        runCatching { wm?.updateViewLayout(view, touchParams) }
        lastTouchApplyMs = SystemClock.elapsedRealtime()
        lastTouchUsable = usable
    }

    private fun refreshTilt() {
        val s = SettingsRepo.current.forPowerSave(IslandBus.powerSave.value)
        setTiltEnabled(shouldSampleGlassTilt(visible, overlayContentVisible, s.liquidGlass, s.enabled, s.reduceEffects, IslandBus.screenOn.value))
    }

    private fun setTiltEnabled(on: Boolean) {
        if (on == tiltOn) return
        tiltOn = on
        val sm = getSystemService(SensorManager::class.java) ?: return
        if (on) {
            val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            sm.registerListener(tiltListener, sensor, 50_000, 50_000)
        } else {
            sm.unregisterListener(tiltListener)
            tiltFilter.reset()
            IslandBus.glassTilt.value = GlassTilt.Zero
        }
    }

    private fun setInputFocus(on: Boolean) {
        val view = display ?: return
        val flag = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val flags = if (on) displayParams.flags and flag.inv() else displayParams.flags or flag
        if (flags == displayParams.flags) return
        displayParams.flags = flags
        displayParams.softInputMode = if (on) WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        else WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
        runCatching { wm?.updateViewLayout(view, displayParams) }
    }

    /**
     * Звонит таймер или идёт входящий вызов — экран включается и не гаснет. Если его выключили кнопкой
     * питания, пока звонит, остров больше не включает его до следующего звонка.
     */
    private fun onAlert(alert: Boolean, screenOn: Boolean) {
        if (!alert) {
            wakeBlocked = false
        } else if (alerting && lastScreenOn && !screenOn) {
            wakeBlocked = true
        }
        // Настройка «Включать экран» выключена — остров экран не трогает
        val wake = SettingsRepo.current.wakeForAlerts
        if (wake && alert && !alerting && !screenOn) ScreenWaker.wake(this, scope) { alerting && !wakeBlocked }
        alerting = alert
        lastScreenOn = screenOn
        setAlarmScreen(keepOn = wake && alert, turnOn = wake && alert && !wakeBlocked)
    }

    /**
     * Флаг «включить экран» у окна без Activity система выполняет при каждой его перекладке, если экран
     * погашен, — так остров будит телефон сам. «Не гасить экран» держит его включённым, пока звонит.
     */
    @Suppress("DEPRECATION")
    private fun setAlarmScreen(keepOn: Boolean, turnOn: Boolean) {
        val view = display ?: return
        val mask = WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        var flags = displayParams.flags and mask.inv()
        if (keepOn) flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (turnOn) flags = flags or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        if (flags == displayParams.flags) return
        displayParams.flags = flags
        runCatching { wm?.updateViewLayout(view, displayParams) }
    }

    /**
     * Высота окна острова: раскрытый остров, карточка уведомления и список истории помещаются с запасом,
     * а с крупным текстом из «Оформления» — ещё выше.
     */
    private fun windowBandDp(s: IslandSettings): Int = maxOf(
        (WINDOW_BAND_DP * maxOf(1f, s.contentScale / 100f)).toInt(),
        s.expandedMaxHeight.coerceIn(180, 480) + 2 * ISLAND_PAD_DP,
    ) + if (s.expandBelowStatusBar) 96 else 0

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        scrollToTop?.onAccessibilityEvent(event)
        when (event?.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> onWindowsChanged(event)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> onWindowState(event)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                clockReader?.onContentChanged(event)
                payReader?.onContentChanged(event)
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> clockReader?.onClicked(event)
        }
    }

    /**
     * Пока открыты «Часы» или кошелёк, службе нужны изменения их экрана и нажатия — так таймер в острове
     * появляется сразу, а «Оплачено» — как только кошелёк показал сумму. В остальное время эти события
     * выключены: их много, а остров они не касаются.
     */
    private fun setScreenEvents(on: Boolean) {
        if (on == screenEvents) return
        screenEvents = on
        val info = serviceInfo ?: return
        val extra = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_CLICKED
        info.eventTypes = if (on) info.eventTypes or extra else info.eventTypes and extra.inv()
        runCatching { serviceInfo = info }
    }

    private fun applyShadeState(open: Boolean, collapseOnShade: Boolean) {
        if (open != IslandBus.shadeOpen.value) {
            IslandBus.shadeOpen.value = open
            if (open && collapseOnShade) {
                IslandBus.reply.value = null
                Controls.collapse()
            }
        }
    }

    @Suppress("DEPRECATION") // Node recycling is still useful on Android 12 and earlier.
    private fun isShadeWindow(window: AccessibilityWindowInfo): Boolean {
        if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM || !window.isActive) return false
        val root = window.root ?: return false
        val pending = java.util.ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var remaining = 128
        try {
            if (root.packageName?.toString() != "com.android.systemui") return false
            while (pending.isNotEmpty()) {
                val node = pending.removeFirst()
                remaining--
                try {
                    if (node.isVisibleToUser && ShadeDetection.isPanel(node.viewIdResourceName.orEmpty(), node.className?.toString().orEmpty())) {
                        return true
                    }
                    val childLimit = minOf(node.childCount, remaining - pending.size)
                    for (i in 0 until childLimit) node.getChild(i)?.let(pending::add)
                } finally {
                    node.recycle()
                }
            }
            return false
        } finally {
            pending.forEach { it.recycle() }
        }
    }

    @Suppress("DEPRECATION")
    private inline fun <T> withWindowSnapshot(action: (List<AccessibilityWindowInfo>) -> T): T {
        val list = runCatching { windows.orEmpty() }.getOrDefault(emptyList())
        try {
            return action(list)
        } finally {
            list.forEach { it.recycle() }
        }
    }

    /** Пока открыт ввод ответа: клавиатуру спрятали («Назад») — ввод закрывается, как в шторке. */
    private fun onWindowsChanged(event: AccessibilityEvent) {
        if (!IslandBus.screenOn.value) return
        val foregroundChanges = AccessibilityEvent.WINDOWS_CHANGE_ACTIVE or AccessibilityEvent.WINDOWS_CHANGE_FOCUSED or
            AccessibilityEvent.WINDOWS_CHANGE_ADDED or AccessibilityEvent.WINDOWS_CHANGE_REMOVED
        val windowListChanged = Build.VERSION.SDK_INT < 28 || event.windowChanges and foregroundChanges != 0
        if (keyguardShown || IslandBus.keyguard.value || windowListChanged) checkUnlock()
        val settings = SettingsRepo.current
        val checkShade = settings.collapseOnShade || settings.faceUnlockOnly
        val checkForeground = !IslandBus.keyguard.value && windowListChanged
        val checkGemini = settings.cardGemini && settings.geminiPowerReact && windowListChanged
        val checkReply = IslandBus.reply.value != null
        if (!checkShade && !checkForeground && !checkReply && !checkGemini) return
        synchronized(windowsLock) {
            if (checkShade) pendingShade = true
            if (checkForeground) pendingForeground = true
            if (checkGemini) pendingGeminiScan = true
            if (checkReply) pendingReply = true
        }
        windowsTrigger.trySend(Unit)
    }

    /**
     * Экран блокировки ушёл — разблокировка показывается сразу, не дожидаясь USER_PRESENT. И наоборот:
     * если блокировка включилась позже экрана (блокировка через несколько секунд), замок появится и тогда.
     */
    private fun checkUnlock() {
        if (!keyguardShown && IslandBus.screenOn.value && !IslandBus.keyguard.value && keyguard?.isKeyguardLocked == true) {
            keyguardShown = true
            IslandBus.keyguard.value = true
            IslandBus.locked.value = keyguard?.isDeviceLocked == true
            return
        }
        if (!keyguardShown || !IslandBus.screenOn.value) return
        if (keyguard?.isKeyguardLocked == false) {
            keyguardShown = false
            faceUnlock?.onDevicePresent()
            events?.onUnlocked()
        }
    }

    private fun onWindowState(event: AccessibilityEvent) {
        if (!IslandBus.screenOn.value) return
        val settings = SettingsRepo.current
        val checkShade = settings.collapseOnShade || settings.faceUnlockOnly
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString().orEmpty()
        if (settings.cardGemini && settings.geminiPowerReact &&
            (pkg == GeminiLiveMonitor.PKG_GSA || pkg == GeminiLiveMonitor.PKG_BARD)
        ) {
            geminiMonitor?.onWindowEvent(pkg, cls)
            synchronized(windowsLock) { pendingGeminiScan = true }
            windowsTrigger.trySend(Unit)
        }
        // Окно оплаты из сервисов Google (поднесли телефон к терминалу) — не «открытое приложение»
        if (pkg == PayMonitor.GMS && PayScreenParser.isGooglePaymentCandidate(cls)) {
            payReader?.onTapAndPay()
            setScreenEvents(true)
            if (checkShade) {
                synchronized(windowsLock) { pendingShade = true }
                windowsTrigger.trySend(Unit)
            }
            return
        }
        synchronized(windowsLock) {
            if (checkShade) pendingShade = true
            pendingWindowState = WindowStateRequest(pkg, cls, checkShade)
        }
        windowsTrigger.trySend(Unit)
    }

    private fun foregroundWindow(openWindows: List<AccessibilityWindowInfo>): Pair<String, String>? = runCatching {
        openWindows.asSequence()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && (it.isActive || it.isFocused) }
            .sortedByDescending { it.isActive }
            .mapNotNull { window ->
                val root = window.root ?: return@mapNotNull null
                val pkg = root.packageName?.toString().orEmpty()
                val cls = root.className?.toString().orEmpty()
                @Suppress("DEPRECATION")
                root.recycle()
                (pkg to cls).takeIf {
                    pkg.isNotBlank() && pkg != "com.android.systemui" && !isKeyboard(pkg, cls) &&
                        !(pkg == PayMonitor.GMS && PayScreenParser.isGooglePaymentCandidate(cls))
                }
            }.firstOrNull()
    }.getOrNull()

    private fun updateForeground(pkg: String, cls: String) {
        // Открыли банк или кошелёк из другого приложения — подсказка оплаты; ушли из него — подсказка уходит
        PayMonitor.onForeground(pkg)
        AgyParser.onForeground(pkg)
        if (IslandBus.foregroundPackage.value != pkg && pkg != packageName) PayMonitor.onAppOpened(this, pkg)
        // Открыт навигатор — читаем с его экрана расстояние и манёвр, ушли из него — перестаём
        navReader?.onForeground(pkg)
        // Открыты «Часы» — читаем с экрана таймер и секундомер (если их уведомления выключены)
        clockReader?.onForeground(pkg)
        // Открыт кошелёк или банк — смотрим, когда он покажет сумму оплаты
        payReader?.onForeground(pkg, cls)
        setScreenEvents(clockReader?.active == true || payReader?.active == true)
        IslandBus.foregroundPackage.value = pkg
    }

    /**
     * Окно клавиатуры: у всех клавиатур это android.inputmethodservice.SoftInputWindow, на всякий
     * случай сверяемся и со списком включённых клавиатур (обновляется раз в минуту).
     */
    private fun isKeyboard(pkg: String, cls: String): Boolean {
        if (cls.contains("inputmethod", ignoreCase = true)) return true
        val now = SystemClock.elapsedRealtime()
        val snapshot = imeSnapshot
        if (snapshot.checkedAt == 0L || now - snapshot.checkedAt > 60_000) {
            val packages = runCatching {
                getSystemService(InputMethodManager::class.java)?.enabledInputMethodList.orEmpty().map { it.packageName }.toSet()
            }.getOrDefault(emptySet())
            // Accessibility actions also consult this cache from their worker thread.
            imeSnapshot = ImeSnapshot(now, packages)
        }
        return pkg in imeSnapshot.packages
    }

    override fun onInterrupt() { scrollToTop?.cancel() }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        scrollToTop?.cancel()
        IslandBus.landscape.value = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    override fun onDestroy() {
        IslandBus.pinnedActivity.value = null
        faceUnlock?.stop(); faceUnlock = null
        geminiMonitor?.stop(); geminiMonitor = null
        geminiShizuku?.stop(); geminiShizuku = null
        Controls.hideGeminiOverlayAction = { false }
        IslandBus.geminiOverlay.value = null
        IslandBus.overlayVisible.value = false
        NetworkRates.idleVisible.value = false
        networkRateMonitor?.stop(); networkRateMonitor = null
        backdropClosed = true
        backdropSampler = null
        display?.removeCallbacks(backdropUpdate)
        backdropPending = false
        handler.removeCallbacks(backdropUpdate)
        backdrop?.close(); backdrop = null
        bubbleBackdrop?.close(); bubbleBackdrop = null
        // Остров выключили в спец. возможностях — держать его процесс больше незачем
        stopService(Intent(this, KeepAliveService::class.java))
        handler.removeCallbacks(shrinkBand)
        handler.removeCallbacks(shoot)
        handler.removeCallbacks(showAgain)
        handler.removeCallbacks(launchGeminiScreen)
        handler.removeCallbacks(restoreAfterGeminiScreen)
        display?.removeCallbacks(touchUpdate)
        handler.removeCallbacks(touchUpdate)
        handler.removeCallbacks(touchSettle)
        touchSettleScheduled = false
        runCatching { displays?.unregisterDisplayListener(displayListener) }
        if (Build.VERSION.SDK_INT >= 29) {
            thermalListener?.let { l -> runCatching { power?.removeThermalStatusListener(l) } }
        }
        IslandBus.thermalThrottled.value = false
        IslandBus.thermalSevere.value = false
        IslandBus.fxActive.value = false
        runCatching { hintSession?.close() }
        hintSession = null
        lastHintTargetNs = 0L
        IslandBus.egg.value = false
        overlayContentVisible = true
        backdropMoving = false
        lastRequestedFrameRate = Float.NaN
        setTiltEnabled(false)
        IslandBus.serviceRunning.value = false
        IslandBus.displayState.value = Display.STATE_UNKNOWN
        IslandBus.shadeOpen.value = false
        IslandTile.refresh(this)
        events?.stop()
        torch?.stop()
        alarm?.stop()
        calls?.stop()
        navReader?.stop()
        clockReader?.stop()
        payReader?.stop()
        scrollToTop?.cancel()
        ClockControl.reader = null
        alarmMonitor?.stop()
        SettingsRepo.flush()
        com.akira.island.data.ExtrasRepo.flush()
        scope.cancel()
        runCatching { a11yDispatcher.close() }
        runCatching { a11yExecutor.shutdownNow() }
        touch?.let { runCatching { wm?.removeView(it) } }
        display?.let { runCatching { wm?.removeView(it) } }
        touch = null
        display = null
        owner.destroy()
        super.onDestroy()
    }
}

private fun WindowManager.LayoutParams.cutoutAlways() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
}

/** Невидимое окно над островом: пересылает касания в окно рисования. */
@SuppressLint("ViewConstructor")
class TouchRoot(
    context: Context,
    private val target: () -> View?,
    private val onOutside: () -> Unit,
) : View(context) {
    private val origin = IntArray(2)

    init {
        setWillNotDraw(true)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onOutside()
            return true
        }
        val view = target() ?: return false
        view.getLocationOnScreen(origin)
        val copy = MotionEvent.obtain(ev)
        // rawX - x — это левый верхний угол окна касаний на экране
        copy.offsetLocation(ev.rawX - ev.x - origin[0], ev.rawY - ev.y - origin[1])
        view.dispatchTouchEvent(copy)
        copy.recycle()
        return true
    }
}

/** Высота окна острова без поправки на крупный текст, dp */
private const val WINDOW_BAND_DP = 480
private const val STATUS_BAR_SWIPE_DP = 8

/** Границы до целых пикселей наружу */
private fun Rect.snapped() = Rect(floor(left), floor(top), ceil(right), ceil(bottom))

/** Что определяет, где и виден ли остров: настройки, поворот, экран блокировки. */
private data class Placement(val s: IslandSettings, val landscape: Boolean, val keyguard: Boolean, val rotation: Int)

/** Immutable cache shared by the service callbacks and the scroll action worker. */
private data class ImeSnapshot(val checkedAt: Long, val packages: Set<String>)

internal fun overlayBandPx(compact: Boolean, contentBottomPx: Int, marginPx: Int, minPx: Int, fullPx: Int): Int =
    if (!compact) fullPx else (contentBottomPx + marginPx).coerceIn(minPx, fullPx)

internal fun touchUpdateDelayMs(
    nowMs: Long,
    lastApplyMs: Long,
    usableChanged: Boolean,
    minIntervalMs: Long = 96L,
): Long {
    if (usableChanged || lastApplyMs == 0L) return 0L
    val elapsed = nowMs - lastApplyMs
    return if (elapsed < 0L || elapsed >= minIntervalMs) 0L else minIntervalMs - elapsed
}

internal fun shouldRunOverlayComposition(
    visible: Boolean,
    screenOn: Boolean,
    displayState: Int,
    hideOnAod: Boolean,
): Boolean {
    if (!visible) return false
    if (screenOn) return true
    return (displayState == Display.STATE_DOZE || displayState == Display.STATE_DOZE_SUSPEND) && !hideOnAod
}

internal fun shouldSampleGlassTilt(
    visible: Boolean,
    contentVisible: Boolean,
    liquidGlass: Boolean,
    enabled: Boolean,
    reduceEffects: Boolean,
    screenOn: Boolean,
): Boolean = visible && contentVisible && liquidGlass && enabled && !reduceEffects && screenOn

internal fun requestedOverlayFrameRate(moving: Boolean, fxActive: Boolean, fxFps: Int): Float = when {
    moving -> 120f
    fxActive && fxFps > 0 -> fxFps.toFloat()
    fxActive -> 60f
    else -> 0f
}
