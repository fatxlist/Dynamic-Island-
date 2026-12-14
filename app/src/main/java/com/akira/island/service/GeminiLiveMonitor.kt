package com.akira.island.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.service.notification.StatusBarNotification
import com.akira.island.core.GeminiLiveState
import com.akira.island.core.GeminiLiveStatus
import com.akira.island.core.IslandBus
import com.akira.island.core.tr
import com.akira.island.data.SettingsRepo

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

object GeminiLiveMonitor {
    const val PKG_BARD = "com.google.android.apps.bard"
    const val PKG_GSA = "com.google.android.googlequicksearchbox"

    fun onPosted(context: Context, sbn: StatusBarNotification): Boolean {
        if (!SettingsRepo.current.cardGemini) {
            if (IslandBus.geminiLive.value?.key == sbn.key) IslandBus.geminiLive.value = null
            return false
        }
        val n = sbn.notification ?: return false
        val ex = n.extras ?: return false
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))
            ?.toString()?.trim().orEmpty()
        val actions = n.actions.orEmpty().filter { it.actionIntent != null }
        val status = parseGeminiLiveFields(
            pkg = sbn.packageName,
            channelId = n.channelId,
            ongoing = ongoing,
            title = title,
            text = text,
            actionTitles = actions.mapNotNull { it.title?.toString() },
        ) ?: run {
            if (IslandBus.geminiLive.value?.key == sbn.key) IslandBus.geminiLive.value = null
            return false
        }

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

    fun onRemoved(key: String) {
        if (IslandBus.geminiLive.value?.key == key) {
            IslandBus.geminiLive.value = null
        }
    }
}
