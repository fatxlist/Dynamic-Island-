package com.akira.island.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityWindowInfo
import com.akira.island.core.Controls
import com.akira.island.core.GeminiLiveStatus
import com.akira.island.core.GeminiOverlaySource
import com.akira.island.core.GeminiOverlayState
import com.akira.island.core.GeminiPhase
import com.akira.island.core.IslandBus
import com.akira.island.data.GeminiPowerMode
import com.akira.island.data.SettingsRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val GsaAssistantTokens = listOf(
    "voiceinteraction",
    "nga",
    "robin",
    "assistant",
    "opa",
    "assist",
    "gemini",
    "bard",
    "transcription",
)

private val BardOverlayTokens = GsaAssistantTokens + listOf(
    "overlay",
    "voice",
    "live",
    "modal",
    "sheet",
    "dialog",
    "translucent",
)

internal fun isGeminiAssistantWindow(pkg: String, cls: String, windowType: Int, title: String?): Boolean {
    if (pkg != GeminiLiveMonitor.PKG_GSA && pkg != GeminiLiveMonitor.PKG_BARD) return false
    val c = cls.lowercase()
    val t = title?.lowercase().orEmpty()
    if (pkg == GeminiLiveMonitor.PKG_GSA) {
        if (windowType == AccessibilityWindowInfo.TYPE_SYSTEM) return true
        return GsaAssistantTokens.any { it in c || it in t }
    }
    return windowType == AccessibilityWindowInfo.TYPE_SYSTEM || BardOverlayTokens.any { it in c || it in t }
}

internal fun resolveGeminiOverlayPhase(
    windowVisible: Boolean,
    shizukuActive: Boolean,
    micVoiceRec: Boolean,
    micComm: Boolean,
    assistantSpeaking: Boolean,
    previousPhase: GeminiPhase?,
): GeminiPhase? {
    if (!windowVisible && !shizukuActive) return null
    return when {
        assistantSpeaking -> GeminiPhase.SPEAKING
        micVoiceRec || micComm -> GeminiPhase.LISTENING
        previousPhase == GeminiPhase.LISTENING || previousPhase == GeminiPhase.THINKING -> GeminiPhase.THINKING
        else -> GeminiPhase.INVOKING
    }
}

internal fun resolveGeminiLiveAudioStatus(
    notifStatus: GeminiLiveStatus,
    micActive: Boolean,
    assistantSpeaking: Boolean,
    audioSyncEnabled: Boolean,
): GeminiLiveStatus {
    if (!audioSyncEnabled || notifStatus == GeminiLiveStatus.PAUSED) return notifStatus
    return when {
        assistantSpeaking -> GeminiLiveStatus.SPEAKING
        micActive -> GeminiLiveStatus.LISTENING
        else -> notifStatus
    }
}

class GeminiAssistantMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private var windowVisible = false
    private var shizukuActive = false
    private var micVoiceRec = false
    private var micComm = false
    private var assistantSpeaking = false
    private var hideJob: Job? = null
    private var shizukuTimeoutJob: Job? = null
    private var previewJob: Job? = null

    private val recordingCb = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            val list = configs.orEmpty()
            var voiceRec = false
            var comm = false
            for (cfg in list) {
                val src = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) cfg.clientAudioSource else continue
                when (src) {
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, 1999 /* HOTWORD */ -> voiceRec = true
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION -> comm = true
                }
            }
            if (micVoiceRec != voiceRec || micComm != comm) {
                micVoiceRec = voiceRec
                micComm = comm
                onAudioChanged()
            }
        }
    }

    private val playbackCb = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            val speaking = configs.orEmpty().any { cfg ->
                val usage = cfg.audioAttributes.usage
                usage == AudioAttributes.USAGE_ASSISTANT || usage == AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY
            }
            if (assistantSpeaking != speaking) {
                assistantSpeaking = speaking
                onAudioChanged()
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        syncHook = { raw -> syncLiveNotificationStatus(raw) }
        previewHook = { triggerPreview() }
        runCatching { audio?.registerAudioRecordingCallback(recordingCb, handler) }
        runCatching { audio?.registerAudioPlaybackCallback(playbackCb, handler) }
        runCatching { recordingCb.onRecordingConfigChanged(audio?.activeRecordingConfigurations?.toMutableList()) }
        runCatching { playbackCb.onPlaybackConfigChanged(audio?.activePlaybackConfigurations?.toMutableList()) }
    }

    fun stop() {
        if (!started) return
        started = false
        syncHook = null
        previewHook = null
        hideJob?.cancel()
        shizukuTimeoutJob?.cancel()
        previewJob?.cancel()
        runCatching { audio?.unregisterAudioRecordingCallback(recordingCb) }
        runCatching { audio?.unregisterAudioPlaybackCallback(playbackCb) }
        clearOverlay()
    }

    fun onWindowEvent(pkg: String, cls: String) {
        val s = SettingsRepo.current
        if (!s.cardGemini || !s.geminiPowerReact) return
        if (isGeminiAssistantWindow(pkg, cls, AccessibilityWindowInfo.TYPE_SYSTEM, null)) {
            onWindowScan(true)
        }
    }

    fun onWindowScan(visible: Boolean) {
        val s = SettingsRepo.current
        if (!s.cardGemini || !s.geminiPowerReact) {
            if (windowVisible) {
                windowVisible = false
                clearOverlay()
            }
            return
        }
        if (visible == windowVisible) {
            if (visible) hideJob?.cancel()
            return
        }
        windowVisible = visible
        if (visible) {
            hideJob?.cancel()
            recomputeOverlay()
        } else {
            scheduleHideIfNeeded()
        }
    }

    fun onShizukuSession(active: Boolean) {
        val s = SettingsRepo.current
        if (!s.cardGemini || !s.geminiPowerReact || !s.geminiShizuku) {
            shizukuActive = false
            return
        }
        shizukuActive = active
        shizukuTimeoutJob?.cancel()
        if (active) {
            hideJob?.cancel()
            recomputeOverlay()
            shizukuTimeoutJob = scope.launch {
                delay(30_000)
                if (shizukuActive && !windowVisible && !micVoiceRec && !micComm && !assistantSpeaking) {
                    shizukuActive = false
                    recomputeOverlay()
                }
            }
        } else {
            scheduleHideIfNeeded()
        }
    }

    fun clearOverlay() {
        hideJob?.cancel()
        shizukuTimeoutJob?.cancel()
        previewJob?.cancel()
        windowVisible = false
        shizukuActive = false
        val hadOverlay = IslandBus.geminiOverlay.value != null
        IslandBus.geminiOverlay.value = null
        if (hadOverlay && IslandBus.focus.value == "gemini-overlay") {
            Controls.collapse()
        }
    }

    fun triggerPreview() {
        previewJob?.cancel()
        val startedAt = System.currentTimeMillis()
        previewJob = scope.launch {
            val stages = listOf(
                GeminiPhase.INVOKING to 700L,
                GeminiPhase.LISTENING to 1_300L,
                GeminiPhase.THINKING to 900L,
                GeminiPhase.SPEAKING to 1_300L,
            )
            for ((phase, waitMs) in stages) {
                IslandBus.geminiOverlay.value = GeminiOverlayState(phase, startedAt, GeminiOverlaySource.PREVIEW)
                delay(waitMs)
            }
            if (IslandBus.geminiOverlay.value?.source == GeminiOverlaySource.PREVIEW) {
                IslandBus.geminiOverlay.value = null
                if (IslandBus.focus.value == "gemini-overlay") Controls.collapse()
            }
        }
    }

    fun syncLiveNotificationStatus(notifStatus: GeminiLiveStatus): GeminiLiveStatus =
        resolveGeminiLiveAudioStatus(
            notifStatus = notifStatus,
            micActive = micVoiceRec || micComm,
            assistantSpeaking = assistantSpeaking,
            audioSyncEnabled = SettingsRepo.current.cardGemini && SettingsRepo.current.geminiAudioSync,
        )

    private fun onAudioChanged() {
        recomputeOverlay()
        val live = IslandBus.geminiLive.value
        val s = SettingsRepo.current
        if (live != null && s.cardGemini && s.geminiAudioSync) {
            val baseStatus = GeminiLiveMonitor.lastNotifStatus ?: live.status
            val synced = syncLiveNotificationStatus(baseStatus)
            if (synced != live.status) {
                IslandBus.geminiLive.value = live.copy(status = synced)
            }
        }
    }

    private fun scheduleHideIfNeeded() {
        if (windowVisible || shizukuActive) return
        if (previewJob?.isActive == true) return
        hideJob?.cancel()
        hideJob = scope.launch {
            delay(450)
            if (!windowVisible && !shizukuActive) {
                val hadOverlay = IslandBus.geminiOverlay.value != null
                IslandBus.geminiOverlay.value = null
                if (hadOverlay && IslandBus.focus.value == "gemini-overlay") {
                    Controls.collapse()
                }
            }
        }
    }

    private fun recomputeOverlay() {
        val s = SettingsRepo.current
        if (!s.cardGemini || !s.geminiPowerReact) return
        val cur = IslandBus.geminiOverlay.value
        if (cur?.source == GeminiOverlaySource.PREVIEW && !windowVisible && !shizukuActive) return
        val phase = resolveGeminiOverlayPhase(
            windowVisible = windowVisible,
            shizukuActive = shizukuActive,
            micVoiceRec = micVoiceRec,
            micComm = micComm,
            assistantSpeaking = assistantSpeaking,
            previousPhase = cur?.phase,
        ) ?: return
        val source = if (windowVisible) GeminiOverlaySource.WINDOW else GeminiOverlaySource.SHIZUKU
        val wasNull = cur == null
        IslandBus.geminiOverlay.value = GeminiOverlayState(
            phase = phase,
            startedAt = cur?.startedAt ?: System.currentTimeMillis(),
            source = source,
        )
        if (wasNull && s.geminiPowerMode == GeminiPowerMode.HIDE_CLUTTER) {
            IslandBus.notice.value = null
            IslandBus.messageDetail.value = false
            if (IslandBus.expanded.value && IslandBus.focus.value != "gemini-overlay") {
                Controls.collapse()
            }
        }
    }

    companion object {
        @Volatile
        private var syncHook: ((GeminiLiveStatus) -> GeminiLiveStatus)? = null
        @Volatile
        private var previewHook: (() -> Unit)? = null

        internal fun syncLiveStatus(notifStatus: GeminiLiveStatus): GeminiLiveStatus =
            syncHook?.invoke(notifStatus) ?: notifStatus

        fun startPreview() {
            previewHook?.invoke()
        }
    }
}
