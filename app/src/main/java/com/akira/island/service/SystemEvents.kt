package com.akira.island.service

import android.Manifest
import android.content.pm.PackageManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.akira.island.core.BatteryInfo
import com.akira.island.core.Controls
import com.akira.island.core.IslandBus
import com.akira.island.core.Notice
import com.akira.island.data.SettingsRepo
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Системные события, которые остров показывает короткими уведомлениями. */
class SystemEvents(private val context: Context) {
    private val notices = SystemEventNotices(context)

    private val main = Handler(Looper.getMainLooper())
    private val startedAt = SystemClock.elapsedRealtime()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private var active = false
    private val chargeEta = com.akira.island.core.AdaptiveChargeEta()
    private val batterySample = object : Runnable {
        override fun run() {
            if (!active || !IslandBus.screenOn.value) return
            refreshBattery()
            val interval = batterySampleIntervalMs(
                active, IslandBus.screenOn.value, IslandBus.battery.value.charging,
                IslandBus.expanded.value, s.adaptiveChargeEta,
            )
            if (interval > 0L) main.postDelayed(this, interval)
        }
    }
    private var vpnState: Boolean? = null
    private var debugState: Pair<Boolean?, Boolean?>? = null
    private var observersJob: kotlinx.coroutines.Job? = null
    private var expandedJob: kotlinx.coroutines.Job? = null
    private var wifiRegistered = false
    private var vpnRegistered = false
    private var debuggingRegistered = false
    private var brightnessRegistered = false
    private var lastBatteryLevel = -2
    private var lastBatteryPlugged = -1
    private var lastRemainingMs: Long? = null
    private val s get() = SettingsRepo.current
    private val chargeCue = Runnable {
        if (active && s.evCharging && IslandBus.screenOn.value && !IslandBus.expanded.value) {
            IslandBus.showChargingPulse(IslandBus.battery.value)
        }
    }

    private var lowWarned = false
    private var usbConnected: Boolean? = null
    private var brightnessMode = -1
    private var dnd: Boolean? = null
    private val headsetBattery = HeadsetBatteryTracker()
    private var headsetNoticeJob: kotlinx.coroutines.Job? = null
    private val wifiNetworks = HashSet<Network>()
    private val vpnNetworks = HashSet<Network>()
    /** Когда подключили или отключили зарядку — кабель от компьютера не должен давать вторую плашку «USB» */
    private var lastPowerChange = 0L

    /** Первые секунды после запуска система присылает текущее состояние — это не события. */
    private val warmingUp get() = SystemClock.elapsedRealtime() - startedAt < 3000

    private fun notice(enabled: Boolean, n: Notice) {
        if (active && enabled && !warmingUp) IslandBus.post(n)
    }

    // These sources have an explicit baseline; do not lose genuine changes during startup warmup.
    private fun connectionNotice(enabled: Boolean, n: Notice) {
        if (active && enabled) IslandBus.post(n)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = handle(intent, isInitialStickyBroadcast)
    }

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post {
                val wasEmpty = wifiNetworks.isEmpty()
                wifiNetworks += network
                if (wasEmpty) notice(s.evWifi, notices.wifi(true))
            }
        }

        override fun onLost(network: Network) {
            main.post {
                if (wifiNetworks.remove(network) && wifiNetworks.isEmpty()) {
                    notice(s.evWifi, notices.wifi(false))
                }
            }
        }
    }

    private val vpnCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post {
                if (!active) return@post
                vpnNetworks += network
                applyVpn(vpnNetworks.isNotEmpty(), announce = true)
            }
        }
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            main.post {
                if (!active) return@post
                if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) vpnNetworks += network
                else vpnNetworks.remove(network)
                applyVpn(vpnNetworks.isNotEmpty(), announce = true)
            }
        }
        override fun onLost(network: Network) {
            main.post {
                if (!active) return@post
                vpnNetworks.remove(network)
                applyVpn(vpnNetworks.isNotEmpty(), announce = true)
            }
        }
    }

    private fun applyVpn(next: Boolean?, announce: Boolean) {
        val previous = vpnState
        vpnState = next
        SystemEventObservation.state.update { it.copy(vpn = next) }
        if (announce && eventChanged(previous, next)) connectionNotice(s.evVpn, ConnectionEvent.VPN.notice(next == true))
    }

    @Suppress("DEPRECATION")
    private fun readVpnAsync(announce: Boolean) {
        IslandBus.scope.launch {
            val activeVpns = withContext(Dispatchers.IO) {
                runCatching {
                    val manager = connectivity ?: return@runCatching null
                    manager.allNetworks.filter { network ->
                        manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                    }
                }.getOrNull()
            }
            if (!active) return@launch
            vpnNetworks.clear()
            if (activeVpns != null) vpnNetworks.addAll(activeVpns)
            applyVpn(activeVpns?.isNotEmpty(), announce)
        }
    }

    private val debuggingObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = readDebuggingAsync(announce = true)
    }

    private val brightnessObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            val mode = Settings.System.getInt(
                context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0,
            )
            if (mode == brightnessMode) return
            brightnessMode = mode
            val auto = mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            notice(s.evBrightness, notices.brightness(auto))
        }
    }

    fun start() {
        if (active) return
        active = true
        headsetNoticeJob = IslandBus.scope.launch { IslandBus.notice.collect { updateVisibleHeadsetBattery() } }
        SystemEventObservation.state.update { it.copy(observing = true) }
        HotspotMonitor.broadcastStarted()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BT_BATTERY_CHANGED)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(USB_STATE)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            // Optional OEM broadcast: no hidden API calls or control of tethering.
            addAction(WIFI_AP_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)

        dnd = isDnd()
        IslandBus.dnd.value = dnd == true
        IslandBus.ringer.value = audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        IslandBus.screenOn.value = power?.isInteractive ?: true
        refreshBattery()
        IslandBus.powerSave.value = power?.isPowerSaveMode == true
        IslandBus.locked.value = isLocked()
        IslandBus.keyguard.value = isKeyguard()
        brightnessMode = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
        readVpnAsync(announce = false)
        readDebuggingAsync(announce = false)
        expandedJob = IslandBus.scope.launch {
            IslandBus.expanded.collect { exp ->
                if (!active) return@collect
                if (exp && IslandBus.screenOn.value && IslandBus.battery.value.charging) refreshBattery()
                scheduleBatterySample()
            }
        }
        observersJob = IslandBus.scope.launch {
            SettingsRepo.state
                .map { listOf(it.evWifi, it.evVpn, it.evDebugging, it.evBrightness) }
                .distinctUntilChanged()
                .collect { (wifi, vpn, debug, bright) ->
                    if (!active) return@collect
                    syncWifiCallback(wifi)
                    syncVpnCallback(vpn)
                    syncDebuggingObserver(debug)
                    syncBrightnessObserver(bright)
                }
        }
    }

    private fun syncWifiCallback(enabled: Boolean) {
        if (enabled == wifiRegistered) return
        if (enabled) {
            runCatching {
                connectivity?.registerNetworkCallback(
                    NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                    wifiCallback,
                )
            }.onSuccess { wifiRegistered = true }
        } else {
            runCatching { connectivity?.unregisterNetworkCallback(wifiCallback) }
            wifiNetworks.clear()
            wifiRegistered = false
        }
    }

    private fun syncVpnCallback(enabled: Boolean) {
        if (enabled == vpnRegistered) return
        if (enabled) {
            runCatching {
                connectivity?.registerNetworkCallback(
                    // Defaults also require TRUSTED and NOT_RESTRICTED, excluding some VPNs.
                    NetworkRequest.Builder().apply {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) clearCapabilities()
                        else {
                            removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                            removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
                            removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                        }
                    }.addTransportType(NetworkCapabilities.TRANSPORT_VPN).build(), vpnCallback,
                )
            }.onSuccess {
                vpnRegistered = true
                readVpnAsync(announce = false)
            }
        } else {
            runCatching { connectivity?.unregisterNetworkCallback(vpnCallback) }
            vpnNetworks.clear()
            vpnRegistered = false
        }
    }

    private fun syncDebuggingObserver(enabled: Boolean) {
        if (enabled == debuggingRegistered) return
        if (enabled) {
            var ok = false
            listOf(Settings.Global.ADB_ENABLED, WIRELESS_DEBUGGING).forEach { key ->
                runCatching {
                    context.contentResolver.registerContentObserver(Settings.Global.getUriFor(key), false, debuggingObserver)
                }.onSuccess { ok = true }
            }
            debuggingRegistered = ok
            if (ok) readDebuggingAsync(announce = false)
        } else {
            runCatching { context.contentResolver.unregisterContentObserver(debuggingObserver) }
            debuggingRegistered = false
        }
    }

    private fun syncBrightnessObserver(enabled: Boolean) {
        if (enabled == brightnessRegistered) return
        if (enabled) {
            brightnessMode = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
            runCatching {
                context.contentResolver.registerContentObserver(
                    Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), false, brightnessObserver,
                )
            }.onSuccess { brightnessRegistered = true }
        } else {
            runCatching { context.contentResolver.unregisterContentObserver(brightnessObserver) }
            brightnessRegistered = false
        }
    }

    fun stop() {
        active = false
        main.removeCallbacks(chargeCue)
        IslandBus.chargingPulse.value = null
        HotspotMonitor.broadcastStopped()
        SystemEventObservation.state.update { it.copy(observing = false) }
        observersJob?.cancel(); observersJob = null
        expandedJob?.cancel(); expandedJob = null
        headsetNoticeJob?.cancel(); headsetNoticeJob = null
        headsetBattery.clear()
        main.removeCallbacks(batterySample)
        runCatching { context.unregisterReceiver(receiver) }
        syncBrightnessObserver(false)
        syncWifiCallback(false)
        syncVpnCallback(false)
        syncDebuggingObserver(false)
    }

    private fun handle(intent: Intent, initialSticky: Boolean) {
        when (intent.action) {
            WIFI_AP_STATE_CHANGED -> {
                val state = intent.getIntExtra("wifi_state", -1)
                // Enabled/disabled only: intermediate or unknown OEM states are not events.
                val enabled = when (state) { 13 -> true; 11 -> false; else -> return }
                val old = HotspotMonitor.state.value.enabled
                HotspotMonitor.onBroadcast(enabled)
                // On is a persistent activity now. Only a confirmed transition to Off is a banner.
                if (!initialSticky && old == true && !enabled) {
                    notice(s.evHotspot, ConnectionEvent.HOTSPOT.notice(enabled))
                }
            }
            Intent.ACTION_BATTERY_CHANGED -> {
                onBattery(intent)
                scheduleBatterySample()
            }

            Intent.ACTION_POWER_CONNECTED -> {
                lastPowerChange = SystemClock.elapsedRealtime()
                refreshBattery()
                if (active && s.evCharging && !warmingUp && !initialSticky &&
                    IslandBus.screenOn.value && !IslandBus.expanded.value) {
                    main.removeCallbacks(chargeCue)
                    main.postDelayed(chargeCue, s.noticeDelayMs.coerceIn(0, 3_000).toLong())
                }
            }

            Intent.ACTION_POWER_DISCONNECTED -> {
                main.removeCallbacks(chargeCue)
                IslandBus.chargingPulse.value = null
                lastPowerChange = SystemClock.elapsedRealtime()
                refreshBattery()
                val level = IslandBus.battery.value.level
                notice(s.evCharging, notices.unplugged(level))
            }

            Intent.ACTION_USER_PRESENT -> onUnlocked()

            Intent.ACTION_SCREEN_OFF -> {
                IslandBus.screenOn.value = false
                main.removeCallbacks(chargeCue)
                IslandBus.chargingPulse.value = null
                main.removeCallbacks(batterySample)
                // Блокировка может включиться чуть позже экрана — заранее прячем тексты, если она вообще есть
                if (keyguard?.isDeviceSecure == true) IslandBus.locked.value = true
                IslandBus.reply.value = null
                // Как на iPhone: кнопка питания выключает звонящий таймер
                if (IslandBus.timer.value?.ringing == true) Controls.cancelTimer()
                Controls.collapse()
            }

            Intent.ACTION_SCREEN_ON -> {
                // Read sticky state before drawing; ACTION_BATTERY_CHANGED can be delayed through doze.
                refreshBattery()
                IslandBus.screenOn.value = true
                IslandBus.screenWakeRevision.value++
                scheduleBatterySample()
                IslandBus.locked.value = isLocked()
                IslandBus.keyguard.value = isKeyguard()
                if (s.evVpn) readVpnAsync(announce = true)
                if (s.evDebugging) readDebuggingAsync(announce = true)
            }

            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED ->
                IslandBus.powerSave.value = power?.isPowerSaveMode == true

            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
                val on = isDnd()
                if (on == dnd) return
                dnd = on
                IslandBus.dnd.value = on
                // Как фокус «Не беспокоить» на iPhone: луна и состояние
                notice(s.evDnd, notices.doNotDisturb(on))
            }

            Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                val on = intent.getBooleanExtra("state", false)
                notice(s.evAirplane, notices.airplane(on))
            }

            AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                val mode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1)
                if (mode >= 0) IslandBus.ringer.value = mode
                notices.ringer(mode)?.let { notice(s.evRinger, it) }
            }


            BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                ) { headsetBattery.invalidateAll(); updateVisibleHeadsetBattery(); return }
                val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    ?: return
                // Без разрешения BLUETOOTH_CONNECT имени и класса устройства не узнать
                val name = runCatching { device.name }.getOrNull()
                // Класс не прочитать — не знаем, наушники ли это (могут быть часы или машина), молчим
                val isAudio = runCatching {
                    device.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO
                }.getOrDefault(false)
                if (!isAudio) return
                val address = runCatching { device.address }.getOrNull() ?: return
                if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) {
                    val n = notices.headset(on = true, name = name)
                    val battery = headsetBattery.connect(address, n.id)
                    notice(s.evHeadset, n.copy(ring = HeadsetBatteryTracker.ring(battery)))
                } else {
                    headsetBattery.disconnect(address)
                    updateVisibleHeadsetBattery()
                    notice(s.evHeadset, notices.headset(on = false, name = name))
                }
            }

            BT_BATTERY_CHANGED -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                ) { headsetBattery.invalidateAll(); updateVisibleHeadsetBattery(); return }
                val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    ?: return
                val level = intent.getIntExtra(EXTRA_BT_BATTERY, -1)
                val address = runCatching { device.address }.getOrNull() ?: return
                headsetBattery.battery(address, level)
                updateVisibleHeadsetBattery()
            }

            UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                val dev = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                notice(s.evUsb, notices.usb(on = true, name = dev?.productName))
            }

            UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                val dev = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                notice(s.evUsb, notices.usb(on = false, name = dev?.productName))
            }

            USB_STATE -> {
                val connected = intent.getBooleanExtra("connected", false)
                val prev = usbConnected
                usbConnected = connected
                if (initialSticky || prev == null || prev == connected) return
                // Кабель от компьютера ещё и заряжает: плашки «Зарядка» достаточно. Порядок сообщений
                // системы не определён, поэтому смотрим чуть позже, менялась ли зарядка рядом по времени
                main.postDelayed({
                    if (abs(SystemClock.elapsedRealtime() - lastPowerChange) < 3000) return@postDelayed
                    notice(s.evUsb, notices.usb(connected, name = "USB"))
                }, 1500)
            }
        }
    }

    private var lastUnlock = 0L

    /**
     * Разблокировали. Сообщение системы USER_PRESENT доходит с задержкой, поэтому служба острова
     * зовёт это раньше — как только видит, что экран блокировки ушёл. Второй вызов подряд ничего не делает.
     */
    fun onUnlocked() {
        refreshBattery()
        IslandBus.locked.value = false
        IslandBus.keyguard.value = false
        val now = SystemClock.elapsedRealtime()
        if (now - lastUnlock < 3_000) return
        lastUnlock = now
        notice(s.evUnlock && !s.faceUnlockOnly, notices.unlocked())
    }

    private fun updateVisibleHeadsetBattery() {
        val current = IslandBus.notice.value ?: return
        val (matches, level) = headsetBattery.levelForNotice(current.id)
        if (!matches) return
        val ring = HeadsetBatteryTracker.ring(level)
        if (current.ring != ring) IslandBus.notice.value = current.copy(ring = ring)
    }

    /** Заблокирован ли телефон так, что для входа нужен PIN-код, ключ или пароль. */
    private fun isLocked(): Boolean = keyguard?.isDeviceLocked == true

    /** На экране экран блокировки — с PIN-кодом или просто «проведите, чтобы разблокировать». */
    private fun isKeyguard(): Boolean = keyguard?.isKeyguardLocked == true

    private fun isDnd(): Boolean {
        val filter = notifications?.currentInterruptionFilter ?: return false
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    private fun readDebuggingAsync(announce: Boolean) {
        // A missing/denied setting is unknown. A default false hid unsupported readings.
        fun read(key: String): Boolean? = runCatching { Settings.Global.getInt(context.contentResolver, key) != 0 }.getOrNull()
        IslandBus.scope.launch {
            val next = withContext(Dispatchers.IO) {
                read(Settings.Global.ADB_ENABLED) to read(WIRELESS_DEBUGGING)
            }
            if (!active) return@launch
            val old = debugState
            debugState = next
            SystemEventObservation.state.update { it.copy(usbDebug = next.first, wirelessDebug = next.second) }
            if (!announce || old == null) return@launch
            if (eventChanged(old.first, next.first)) connectionNotice(s.evDebugging, ConnectionEvent.USB_DEBUG.notice(next.first == true))
            if (eventChanged(old.second, next.second)) connectionNotice(s.evDebugging, ConnectionEvent.WIRELESS_DEBUG.notice(next.second == true))
        }
    }

    private fun scheduleBatterySample() {
        main.removeCallbacks(batterySample)
        val interval = batterySampleIntervalMs(
            active, IslandBus.screenOn.value, IslandBus.battery.value.charging,
            IslandBus.expanded.value, s.adaptiveChargeEta,
        )
        if (interval > 0L) main.postDelayed(batterySample, interval)
    }

    private fun refreshBattery() {
        runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()?.let(::onBattery)
    }

    private fun onBattery(intent: Intent) {
        val level = BatteryReadings.percent(intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100))
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val charging = plugged != 0 &&
            (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
        val expanded = IslandBus.expanded.value
        val screenOn = IslandBus.screenOn.value
        val levelOrPlugChanged = level != lastBatteryLevel || plugged != lastBatteryPlugged
        lastBatteryLevel = level
        lastBatteryPlugged = plugged
        val readTelemetry = shouldReadBatteryTelemetry(expanded, screenOn, charging)
        val current = if (readTelemetry) BatteryReadings.currentMa(runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
        }.getOrDefault(Int.MIN_VALUE), charging) else null
        val voltage = if (readTelemetry) BatteryReadings.voltageV(intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)) else null
        val remaining = when {
            !charging || level >= 100 -> null
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                shouldQueryChargeTimeRemaining(expanded, screenOn, charging, level, s.adaptiveChargeEta, levelOrPlugChanged) ->
                BatteryReadings.remainingMs(runCatching { batteryManager?.computeChargeTimeRemaining() ?: -1L }.getOrDefault(-1L), charging)
            else -> lastRemainingMs
        }
        lastRemainingMs = remaining
        val fallback = if (s.adaptiveChargeEta) chargeEta.observe(SystemClock.elapsedRealtime(), level,
            charging, plugged, remaining) else { chargeEta.reset(); null }
        val chargeLimited = isChargeLimited(plugged, status, level)
        IslandBus.battery.value = BatteryInfo(level, charging, current, voltage,
            if (current != null && voltage != null) current * voltage / 1000f else null,
            remaining ?: fallback?.remainingMs,
            remainingApproximate = remaining == null && fallback?.source == com.akira.island.core.ChargeEtaSource.OBSERVED,
            chargeLimited = chargeLimited)

        if (charging || level > LOW_BATTERY_THRESHOLD) {
            lowWarned = false
        } else if (level >= 0 && !lowWarned) {
            lowWarned = true
            notice(s.evLowBattery, notices.lowBattery(level))
        }
    }

    private companion object {
        // Скрытые, но давно стабильные широковещательные сообщения системы
        const val BT_BATTERY_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BT_BATTERY = "android.bluetooth.device.extra.BATTERY_LEVEL"
        const val USB_STATE = "android.hardware.usb.action.USB_STATE"
        const val WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        const val WIRELESS_DEBUGGING = "adb_wifi_enabled"
    }
}

internal fun shouldReadBatteryTelemetry(expanded: Boolean, screenOn: Boolean, charging: Boolean): Boolean =
    expanded && screenOn && charging

internal fun shouldQueryChargeTimeRemaining(
    expanded: Boolean,
    screenOn: Boolean,
    charging: Boolean,
    level: Int,
    adaptiveEta: Boolean,
    levelOrPlugChanged: Boolean,
): Boolean {
    if (!charging || level >= 100) return false
    if (expanded && screenOn) return true
    return adaptiveEta && screenOn && levelOrPlugChanged
}

internal fun batterySampleIntervalMs(
    active: Boolean,
    screenOn: Boolean,
    charging: Boolean,
    expanded: Boolean,
    adaptiveEta: Boolean,
): Long = when {
    !active || !screenOn || !charging -> 0L
    expanded -> 15_000L
    adaptiveEta -> 60_000L
    else -> 0L
}

internal fun isChargeLimited(plugged: Int, status: Int, level: Int): Boolean =
    plugged != 0 && status == BatteryManager.BATTERY_STATUS_NOT_CHARGING && level in 79..81
