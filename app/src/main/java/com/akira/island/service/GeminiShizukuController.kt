package com.akira.island.service

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Process
import com.akira.island.core.IslandBus
import com.akira.island.data.SettingsRepo
import com.akira.island.gemini.IGeminiEvents
import com.akira.island.gemini.IGeminiSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

enum class GeminiShizukuStatus {
    OFF,
    SHIZUKU_STOPPED,
    PERMISSION_NEEDED,
    BACKEND_UNSUPPORTED,
    CONNECTING,
    CONNECTED,
    FAILED,
}

object GeminiShizukuState {
    val status = MutableStateFlow(GeminiShizukuStatus.OFF)
    internal val revision = MutableStateFlow(0L)

    fun refresh() {
        revision.update { it + 1 }
    }

    fun reconnect() {
        refresh()
    }

    fun access(): GeminiShizukuStatus = runCatching {
        when {
            !Shizuku.pingBinder() -> GeminiShizukuStatus.SHIZUKU_STOPPED
            Shizuku.isPreV11() || Shizuku.getVersion() < 13 -> GeminiShizukuStatus.BACKEND_UNSUPPORTED
            Shizuku.getUid() != 2000 -> GeminiShizukuStatus.BACKEND_UNSUPPORTED
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> GeminiShizukuStatus.PERMISSION_NEEDED
            else -> GeminiShizukuStatus.CONNECTING
        }
    }.getOrDefault(GeminiShizukuStatus.SHIZUKU_STOPPED)
}

class GeminiShizukuController(
    private val context: Context,
    parent: CoroutineScope,
    private val onSession: (Boolean) -> Unit,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private var connection: ServiceConnection? = null
    private var source: IGeminiSource? = null
    private var bindingTimeout: Job? = null
    private var generation = 0L
    private var started = false
    private val args = Shizuku.UserServiceArgs(ComponentName(context, GeminiShizukuService::class.java))
        .tag("island-gemini-v1")
        .version(1)
        .daemon(false)
        .debuggable(false)
        .processNameSuffix("gemini_viss")

    private val binderReceived = Shizuku.OnBinderReceivedListener { GeminiShizukuState.refresh() }
    private val binderDead = Shizuku.OnBinderDeadListener { GeminiShizukuState.refresh() }
    private val permission = Shizuku.OnRequestPermissionResultListener { _, _ -> GeminiShizukuState.refresh() }

    fun start() {
        if (started) return
        started = true
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permission)
        scope.launch {
            combine(
                SettingsRepo.state.map { it.enabled && it.cardGemini && it.geminiShizuku }.distinctUntilChanged(),
                GeminiShizukuState.revision,
            ) { enabled, _ -> enabled }
                .collect { enabled ->
                    if (!enabled) {
                        disconnect()
                        GeminiShizukuState.status.value = GeminiShizukuStatus.OFF
                        return@collect
                    }
                    val access = GeminiShizukuState.access()
                    if (access == GeminiShizukuStatus.CONNECTING) {
                        if (connection == null) connect()
                    } else {
                        disconnect()
                        GeminiShizukuState.status.value = access
                    }
                }
        }
    }

    fun showAssistant(): Boolean = runCatching {
        source?.showAssistant() == true
    }.getOrDefault(false)

    fun hideAssistant(): Boolean = runCatching {
        val ok = source?.hideAssistant() == true
        if (ok) onSession(false)
        ok
    }.getOrDefault(false)

    private fun connect() {
        val token = ++generation
        GeminiShizukuState.status.value = GeminiShizukuStatus.CONNECTING
        val events = object : IGeminiEvents.Stub() {
            override fun onSessionState(state: Int, elapsedMillis: Long) {
                scope.launch {
                    if (token != generation || !SettingsRepo.current.cardGemini || !SettingsRepo.current.geminiShizuku) return@launch
                    onSession(state == 1)
                }
            }

            override fun onSourceState(state: Int) {
                scope.launch {
                    if (token != generation) return@launch
                    if (state == 1) {
                        bindingTimeout?.cancel()
                        GeminiShizukuState.status.value = GeminiShizukuStatus.CONNECTED
                    } else {
                        fail(GeminiShizukuStatus.FAILED)
                    }
                }
            }
        }
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (token != generation) return
                runCatching {
                    binder.linkToDeath({ scope.launch { if (token == generation) fail(GeminiShizukuStatus.FAILED) } }, 0)
                    val s = IGeminiSource.Stub.asInterface(binder)
                    source = s
                    val userId = Process.myUserHandle().hashCode().takeIf { it >= 0 } ?: 0
                    scope.launch(Dispatchers.IO) {
                        runCatching { s.start(events, userId) }
                            .onFailure { scope.launch { if (token == generation) fail(GeminiShizukuStatus.FAILED) } }
                    }
                }.onFailure { fail(GeminiShizukuStatus.FAILED) }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                if (token != generation) return
                source = null
                connection = null
                GeminiShizukuState.status.value = GeminiShizukuState.access()
                    .let { if (it == GeminiShizukuStatus.CONNECTING) GeminiShizukuStatus.FAILED else it }
            }
        }
        connection = conn
        bindingTimeout?.cancel()
        bindingTimeout = scope.launch {
            delay(6_000)
            if (token == generation && source == null) fail(GeminiShizukuStatus.FAILED)
        }
        runCatching { Shizuku.bindUserService(args, conn) }.onFailure { fail(GeminiShizukuStatus.FAILED) }
    }

    private fun fail(status: GeminiShizukuStatus) {
        disconnect()
        GeminiShizukuState.status.value = status
    }

    private fun disconnect() {
        generation++
        bindingTimeout?.cancel()
        bindingTimeout = null
        val s = source
        val conn = connection
        source = null
        connection = null
        onSession(false)
        if (s != null) runCatching { s.stop() }
        if (conn != null) {
            runCatching { Shizuku.unbindUserService(args, conn, true) }
        }
        if (IslandBus.geminiOverlay.value?.source == com.akira.island.core.GeminiOverlaySource.SHIZUKU) {
            IslandBus.geminiOverlay.value = null
        }
    }

    fun stop() {
        if (!started) return
        started = false
        disconnect()
        runCatching { Shizuku.removeBinderReceivedListener(binderReceived) }
        runCatching { Shizuku.removeBinderDeadListener(binderDead) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permission) }
        scope.cancel()
        GeminiShizukuState.status.value = GeminiShizukuStatus.OFF
    }
}
