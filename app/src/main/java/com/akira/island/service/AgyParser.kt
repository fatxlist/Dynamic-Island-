package com.akira.island.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.compose.ui.graphics.ImageBitmap
import com.akira.island.core.AgyAgentState
import com.akira.island.core.AgyFeedEntry
import com.akira.island.core.AgyPhase
import com.akira.island.core.IslandBus
import com.akira.island.data.SettingsRepo
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray

internal const val AGY_DONE_HOLD_MS = 30_000L
private const val AGY_MAX_THINKING_CHARS = 600
private const val AGY_MAX_RESPONSE_CHARS = 1400
private const val AGY_MAX_ENTRIES = 4
private const val AGY_MAX_ENTRIES_JSON_CHARS = 16_384

private const val EXTRA_VERSION = "agy.island.version"
private const val EXTRA_CONV_ID = "agy.island.conv_id"
private const val EXTRA_TITLE = "agy.island.title"
private const val EXTRA_PHASE = "agy.island.phase"
private const val EXTRA_STAGE = "agy.island.stage"
private const val EXTRA_STARTED_AT = "agy.island.started_at"
private const val EXTRA_SEQ = "agy.island.seq"
private const val EXTRA_ACTIVE_ID = "agy.island.active_id"
private const val EXTRA_THINKING = "agy.island.thinking"
private const val EXTRA_RESPONSE = "agy.island.response"
private const val EXTRA_TRUNCATED = "agy.island.truncated"
private const val EXTRA_OTHER_COUNT = "agy.island.other_count"
private const val EXTRA_ENTRIES_JSON = "agy.island.entries_json"

internal data class AgyRawExtras(
    val version: Int = 0,
    val convId: String? = null,
    val title: String? = null,
    val phase: String? = null,
    val stage: String? = null,
    val startedAt: Long = 0L,
    val seq: Long = 0L,
    val activeId: String? = null,
    val thinking: String? = null,
    val response: String? = null,
    val truncated: Boolean = false,
    val otherCount: Int = 0,
    val entriesJson: String? = null,
)

internal fun isAgyPackage(pkg: String): Boolean =
    pkg == AgyParser.PKG_AGY || pkg == AgyParser.PKG_AGY_DEV

internal fun isAgyIslandNotification(pkg: String, channelId: String?, version: Int): Boolean =
    isAgyPackage(pkg) && (version >= 1 || channelId == AgyParser.CHANNEL_WORKING || channelId == AgyParser.CHANNEL_FINISHED)

internal fun parseAgyPhase(raw: String?, channelId: String?): AgyPhase =
    when (raw?.trim()?.uppercase(Locale.ROOT)) {
        "THINKING" -> AgyPhase.THINKING
        "TOOLS" -> AgyPhase.TOOLS
        "RESPONSE" -> AgyPhase.RESPONSE
        "WAITING_APPROVAL" -> AgyPhase.WAITING_APPROVAL
        "COMPACTING" -> AgyPhase.COMPACTING
        "DONE" -> AgyPhase.DONE
        else -> if (channelId == AgyParser.CHANNEL_FINISHED) AgyPhase.DONE else AgyPhase.TOOLS
    }

internal fun parseAgyEntriesJson(raw: String?): List<AgyFeedEntry> {
    if (raw.isNullOrBlank() || raw.length > AGY_MAX_ENTRIES_JSON_CHARS) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        val total = array.length()
        if (total == 0) return@runCatching emptyList()
        val start = (total - AGY_MAX_ENTRIES).coerceAtLeast(0)
        buildList(total - start) {
            for (i in start until total) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val kind = obj.optString("kind", "").trim()
                val label = obj.optString("label", "").trim()
                val text = obj.optString("text", "").trim()
                if (label.isNotEmpty() || text.isNotEmpty()) {
                    add(
                        AgyFeedEntry(
                            id = id.ifEmpty { "$i:$kind:$label" },
                            kind = kind,
                            label = label,
                            text = text,
                        ),
                    )
                }
            }
        }
    }.getOrDefault(emptyList())
}

internal fun parseAgyStructured(
    key: String,
    pkg: String,
    channelId: String?,
    raw: AgyRawExtras,
    fallbackTitle: String,
    fallbackText: String,
    whenMs: Long,
    postTime: Long,
    open: PendingIntent?,
    icon: ImageBitmap?,
    existing: AgyAgentState? = null,
    nowMs: Long = System.currentTimeMillis(),
): AgyAgentState {
    val convId = raw.convId?.trim()?.takeIf { it.isNotEmpty() } ?: key
    val phase = parseAgyPhase(raw.phase, channelId)
    val startedAt = raw.startedAt.takeIf { it > 0L }
        ?: whenMs.takeIf { it > 0L }
        ?: existing?.takeIf { it.convId == convId }?.startedAt
        ?: postTime.takeIf { it > 0L }
        ?: nowMs
    val title = raw.title?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackTitle.trim().takeIf { it.isNotEmpty() }
        ?: "Antigravity"
    val activeId = raw.activeId?.trim()?.takeIf { it.isNotEmpty() } ?: "$convId:$startedAt"
    val entries = parseAgyEntriesJson(raw.entriesJson)
    val stage = raw.stage?.trim().orEmpty().ifEmpty {
        if (raw.version < 1 && phase != AgyPhase.DONE) fallbackText.trim() else ""
    }
    val thinking = raw.thinking?.trim().orEmpty().take(AGY_MAX_THINKING_CHARS)
    val rawResponse = raw.response?.trim().orEmpty()
    val response = when {
        rawResponse.isNotEmpty() -> rawResponse
        raw.version < 1 || phase == AgyPhase.DONE || phase == AgyPhase.RESPONSE || phase == AgyPhase.WAITING_APPROVAL -> {
            fallbackText.trim().ifEmpty {
                if (phase == AgyPhase.DONE || phase == AgyPhase.RESPONSE) {
                    entries.lastOrNull { it.kind.equals("response", ignoreCase = true) && it.text.isNotBlank() }?.text.orEmpty()
                } else {
                    ""
                }
            }.ifEmpty {
                if (phase == AgyPhase.DONE) {
                    existing?.takeIf { it.convId == convId && it.startedAt == startedAt }?.response.orEmpty()
                } else {
                    ""
                }
            }
        }
        else -> ""
    }.take(AGY_MAX_RESPONSE_CHARS)

    return AgyAgentState(
        key = key,
        pkg = pkg,
        convId = convId,
        title = title,
        phase = phase,
        stage = stage,
        startedAt = startedAt,
        seq = raw.seq,
        activeId = activeId,
        thinking = thinking,
        response = response,
        truncated = raw.truncated,
        otherCount = raw.otherCount.coerceAtLeast(0),
        entries = entries,
        postTime = postTime,
        open = open,
        icon = icon,
    )
}

@Suppress("DEPRECATION")
private fun Bundle.readIntCompat(key: String, default: Int = 0): Int = when (val v = get(key)) {
    is Number -> v.toInt()
    is String -> v.toIntOrNull() ?: default
    else -> default
}

@Suppress("DEPRECATION")
private fun Bundle.readLongCompat(key: String, default: Long = 0L): Long = when (val v = get(key)) {
    is Number -> v.toLong()
    is String -> v.toLongOrNull() ?: default
    else -> default
}

@Suppress("DEPRECATION")
private fun Bundle.readBooleanCompat(key: String, default: Boolean = false): Boolean = when (val v = get(key)) {
    is Boolean -> v
    is String -> v.toBooleanStrictOrNull() ?: default
    else -> default
}

@Suppress("DEPRECATION")
private fun Bundle.readStringCompat(key: String): String? = when (val v = get(key)) {
    is String -> v
    is CharSequence -> v.toString()
    else -> null
}

internal fun extractAgyExtras(ex: Bundle): AgyRawExtras = AgyRawExtras(
    version = ex.readIntCompat(EXTRA_VERSION, 0),
    convId = ex.readStringCompat(EXTRA_CONV_ID),
    title = ex.readStringCompat(EXTRA_TITLE),
    phase = ex.readStringCompat(EXTRA_PHASE),
    stage = ex.readStringCompat(EXTRA_STAGE),
    startedAt = ex.readLongCompat(EXTRA_STARTED_AT, 0L),
    seq = ex.readLongCompat(EXTRA_SEQ, 0L),
    activeId = ex.readStringCompat(EXTRA_ACTIVE_ID),
    thinking = ex.readStringCompat(EXTRA_THINKING),
    response = ex.readStringCompat(EXTRA_RESPONSE),
    truncated = ex.readBooleanCompat(EXTRA_TRUNCATED, false),
    otherCount = ex.readIntCompat(EXTRA_OTHER_COUNT, 0),
    entriesJson = ex.readStringCompat(EXTRA_ENTRIES_JSON),
)

internal class AgyCoordinator(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AgyAgentState?>,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
) {
    private val lock = Any()
    private var doneJob: Job? = null

    fun current(): AgyAgentState? = state.value

    fun onState(next: AgyAgentState, initial: Boolean = false) {
        val scheduled: Pair<AgyAgentState, Long>?
        synchronized(lock) {
            val existing = state.value
            if (existing != null &&
                existing.convId == next.convId &&
                existing.startedAt == next.startedAt &&
                next.seq > 0L &&
                existing.seq > 0L &&
                next.seq < existing.seq
            ) {
                return
            }
            doneJob?.cancel()
            doneJob = null
            if (next.phase == AgyPhase.DONE) {
                val rem = if (initial) {
                    val age = (nowMs() - next.postTime).coerceAtLeast(0L)
                    AGY_DONE_HOLD_MS - age
                } else {
                    AGY_DONE_HOLD_MS
                }
                if (rem <= 0L) {
                    if (existing?.key == next.key || existing?.convId == next.convId) {
                        state.value = null
                    }
                    return
                }
                val finishedAt = if (existing?.convId == next.convId &&
                    existing.startedAt == next.startedAt &&
                    existing.phase == AgyPhase.DONE &&
                    existing.finishedAt != null
                ) {
                    existing.finishedAt
                } else {
                    next.finishedAt
                        ?: next.postTime.takeIf { it >= next.startedAt }
                        ?: nowMs().coerceAtLeast(next.startedAt)
                }
                val published = next.copy(finishedAt = finishedAt)
                state.value = published
                scheduled = published to rem
            } else {
                state.value = next.copy(finishedAt = null)
                scheduled = null
            }
        }
        val (target, waitMs) = scheduled ?: return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            delayFn(waitMs)
            synchronized(lock) {
                val cur = state.value
                if (cur != null && cur.convId == target.convId && cur.seq == target.seq && cur.phase == AgyPhase.DONE) {
                    state.value = null
                }
                if (doneJob === coroutineContext[Job]) {
                    doneJob = null
                }
            }
        }
        synchronized(lock) {
            if (state.value === target) {
                doneJob?.cancel()
                doneJob = job
                job.start()
            } else {
                job.cancel()
            }
        }
    }

    fun onRemoved(key: String) {
        synchronized(lock) {
            if (state.value?.key == key) {
                doneJob?.cancel()
                doneJob = null
                state.value = null
            }
        }
    }

    fun dismiss() {
        synchronized(lock) {
            doneJob?.cancel()
            doneJob = null
            state.value = null
        }
    }

    fun onForeground(pkg: String) {
        if (!isAgyPackage(pkg)) return
        synchronized(lock) {
            val cur = state.value ?: return
            if (cur.pkg == pkg && cur.phase == AgyPhase.DONE) {
                doneJob?.cancel()
                doneJob = null
                state.value = null
            }
        }
    }

    fun onDisconnected() {
        dismiss()
    }
}

object AgyParser {
    const val PKG_AGY = "com.agy"
    const val PKG_AGY_DEV = "com.agy.dev"
    const val CHANNEL_WORKING = "agy_agent_working_v1"
    const val CHANNEL_FINISHED = "agy_agent_finished_v1"

    private val coordinator = AgyCoordinator(IslandBus.scope, IslandBus.agyAgent)

    fun onPosted(context: Context, sbn: StatusBarNotification, initial: Boolean = false): Boolean {
        if (!isAgyPackage(sbn.packageName)) return false
        val n = sbn.notification ?: return false
        val ex = n.extras ?: return false
        val raw = extractAgyExtras(ex)
        val channel = n.channelId
        if (!isAgyIslandNotification(sbn.packageName, channel, raw.version)) return false

        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0 && raw.version < 1) {
            return true
        }
        if (!SettingsRepo.current.cardAgy) {
            coordinator.onRemoved(sbn.key)
            return true
        }

        val fallbackTitle = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val fallbackText = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()

        val parsed = parseAgyStructured(
            key = sbn.key,
            pkg = sbn.packageName,
            channelId = channel,
            raw = raw,
            fallbackTitle = fallbackTitle,
            fallbackText = fallbackText,
            whenMs = n.`when`,
            postTime = sbn.postTime,
            open = n.contentIntent,
            icon = NotificationParser.icon(context, sbn.packageName),
            existing = coordinator.current(),
        )
        coordinator.onState(parsed, initial = initial)
        return true
    }

    fun onRemoved(key: String) {
        coordinator.onRemoved(key)
    }

    fun dismiss() {
        coordinator.dismiss()
    }

    fun onForeground(pkg: String) {
        coordinator.onForeground(pkg)
    }

    fun onAppOpened(pkg: String) {
        coordinator.onForeground(pkg)
    }

    fun onDisconnected() {
        coordinator.onDisconnected()
    }
}
