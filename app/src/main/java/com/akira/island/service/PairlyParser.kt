package com.akira.island.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.os.BundleCompat
import com.akira.island.R
import com.akira.island.core.IslandBus
import com.akira.island.core.Notice
import com.akira.island.core.NoticeStyle
import com.akira.island.core.PairlyInfo
import com.akira.island.core.PairlyState
import com.akira.island.core.Tints
import com.akira.island.core.tr
import com.akira.island.data.SettingsRepo
import com.akira.island.island.Ios
import java.util.concurrent.ConcurrentHashMap

internal enum class PairlyRouteResult {
    NONE,
    HANDLED_LIVE,
    HANDLED_BANNER,
    SUPPRESS_DUPLICATE,
}

private const val EXTRA_VERSION = "pairly.island.version"
private const val EXTRA_STATE = "pairly.island.state"
private const val EXTRA_PAIR_NUMBER = "pairly.island.pair_number"
private const val EXTRA_DISCIPLINE = "pairly.island.discipline"
private const val EXTRA_TEACHER = "pairly.island.teacher"
private const val EXTRA_ROOM = "pairly.island.room"
private const val EXTRA_ADDRESS = "pairly.island.address"
private const val EXTRA_MODE = "pairly.island.mode"
private const val EXTRA_TIME_START = "pairly.island.time_start"
private const val EXTRA_TIME_END = "pairly.island.time_end"
private const val EXTRA_START_MS = "pairly.island.start_ms"
private const val EXTRA_END_MS = "pairly.island.end_ms"
private const val EXTRA_PROGRESS = "pairly.island.progress"
private const val EXTRA_IS_REPLACED = "pairly.island.is_replaced"
private const val EXTRA_OLD_DISCIPLINE = "pairly.island.old_discipline"
private const val EXTRA_HOMEWORK = "pairly.island.homework"
private const val EXTRA_TOPIC = "pairly.island.topic"
private const val EXTRA_ACCENT_ARGB = "pairly.island.accent_argb"
private const val EXTRA_NEXT_PAIR_NUMBER = "pairly.island.next_pair_number"
private const val EXTRA_NEXT_DISCIPLINE = "pairly.island.next_discipline"
private const val EXTRA_NEXT_ROOM = "pairly.island.next_room"
private const val EXTRA_NEXT_TIME_START = "pairly.island.next_time_start"
private const val EXTRA_TODAY_COUNT = "pairly.island.today_count"
private const val EXTRA_IS_PREVIEW = "pairly.island.is_preview"
private const val EXTRA_ACTION_ADD_TASK = "pairly.island.action_add_task"
private const val EXTRA_ACTION_REPLACEMENTS = "pairly.island.action_replacements"
private const val EXTRA_ACTION_ATTENDANCE = "pairly.island.action_attendance"

private val DEFAULT_PAIRLY_ACCENT = Color(0xFF4285F4)

internal data class PairlyStructuredFields(
    val stateStr: String?,
    val pairNumber: String,
    val discipline: String,
    val teacher: String,
    val room: String,
    val address: String,
    val mode: String,
    val timeStart: String,
    val timeEnd: String,
    val startMs: Long,
    val endMs: Long,
    val progress: Float,
    val isReplaced: Boolean,
    val oldDiscipline: String?,
    val homework: String?,
    val topic: String?,
    val accentArgb: Int,
    val nextPairNumber: String?,
    val nextDiscipline: String?,
    val nextRoom: String?,
    val nextTimeStart: String?,
    val todayCount: Int,
    val isPreview: Boolean,
)

internal fun parsePairlyStructured(
    key: String,
    pkg: String,
    f: PairlyStructuredFields,
    fallbackTitle: String,
    whenMs: Long,
    postTime: Long,
    open: PendingIntent?,
    addTaskAction: PendingIntent?,
    replacementsAction: PendingIntent?,
    attendanceAction: PendingIntent?,
    dismissAction: PendingIntent?,
    icon: ImageBitmap?,
): PairlyInfo {
    val state = when (f.stateStr) {
        "UPCOMING_FIRST" -> PairlyState.UPCOMING_FIRST
        "RECESS" -> PairlyState.RECESS
        "GAP" -> PairlyState.GAP
        "FINISHED" -> PairlyState.FINISHED
        else -> PairlyState.ONGOING
    }
    val accent = if (f.accentArgb != 0) Color(f.accentArgb) else DEFAULT_PAIRLY_ACCENT
    return PairlyInfo(
        key = key,
        pkg = pkg,
        state = state,
        pairNumber = f.pairNumber,
        discipline = f.discipline.ifBlank { fallbackTitle },
        teacher = f.teacher,
        room = f.room,
        address = f.address,
        mode = f.mode,
        timeStart = f.timeStart,
        timeEnd = f.timeEnd,
        startMs = f.startMs,
        endMs = if (f.endMs > 0L) f.endMs else whenMs,
        progress = f.progress.coerceIn(0f, 1f),
        isReplaced = f.isReplaced,
        oldDiscipline = f.oldDiscipline?.takeIf { it.isNotBlank() },
        homework = f.homework?.takeIf { it.isNotBlank() },
        topic = f.topic?.takeIf { it.isNotBlank() },
        accent = accent,
        nextPairNumber = f.nextPairNumber?.takeIf { it.isNotBlank() },
        nextDiscipline = f.nextDiscipline?.takeIf { it.isNotBlank() },
        nextRoom = f.nextRoom?.takeIf { it.isNotBlank() },
        nextTimeStart = f.nextTimeStart?.takeIf { it.isNotBlank() },
        todayCount = f.todayCount,
        isPreview = f.isPreview,
        postTime = postTime,
        open = open,
        addTaskAction = addTaskAction,
        replacementsAction = replacementsAction,
        attendanceAction = attendanceAction,
        dismissAction = dismissAction,
        icon = icon,
    )
}

internal fun parsePairlyFallback(
    key: String,
    pkg: String,
    title: String,
    text: String,
    progress: Int,
    progressMax: Int,
    whenMs: Long,
    postTime: Long,
    open: PendingIntent?,
    dismissAction: PendingIntent?,
    icon: ImageBitmap?,
): PairlyInfo? {
    if (title.isBlank() && text.isBlank()) return null
    val low = (title + "\n" + text).lowercase()
    val state = when {
        "перемен" in low || "break" in low -> PairlyState.RECESS
        "окно" in low || "gap" in low -> PairlyState.GAP
        "скоро" in low || "soon" in low -> PairlyState.UPCOMING_FIRST
        "законч" in low || "done" in low || "нет пар" in low || "no classes" in low -> PairlyState.FINISHED
        else -> PairlyState.ONGOING
    }
    val fraction = (progress.toFloat() / progressMax.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    return PairlyInfo(
        key = key,
        pkg = pkg,
        state = state,
        pairNumber = Regex("""\b(\d+)\b""").find(title)?.groupValues?.getOrNull(1).orEmpty(),
        discipline = title,
        teacher = "",
        room = text,
        address = "",
        mode = "",
        timeStart = "",
        timeEnd = "",
        startMs = 0L,
        endMs = whenMs,
        progress = fraction,
        isReplaced = "замен" in low || "replac" in low,
        oldDiscipline = null,
        homework = null,
        topic = null,
        accent = DEFAULT_PAIRLY_ACCENT,
        nextPairNumber = null,
        nextDiscipline = null,
        nextRoom = null,
        nextTimeStart = null,
        todayCount = 0,
        isPreview = false,
        postTime = postTime,
        open = open,
        addTaskAction = null,
        replacementsAction = null,
        attendanceAction = null,
        dismissAction = dismissAction,
        icon = icon,
    )
}

internal fun parsePairlyLiveData(
    key: String,
    pkg: String,
    extras: Bundle,
    title: String,
    text: String,
    whenMs: Long,
    postTime: Long,
    open: PendingIntent?,
    dismissAction: PendingIntent?,
    icon: ImageBitmap?,
): PairlyInfo? {
    val version = extras.getInt(EXTRA_VERSION, 0)
    if (version >= 1) {
        return parsePairlyStructured(
            key = key,
            pkg = pkg,
            f = PairlyStructuredFields(
                stateStr = extras.getString(EXTRA_STATE),
                pairNumber = extras.getString(EXTRA_PAIR_NUMBER).orEmpty(),
                discipline = extras.getString(EXTRA_DISCIPLINE).orEmpty(),
                teacher = extras.getString(EXTRA_TEACHER).orEmpty(),
                room = extras.getString(EXTRA_ROOM).orEmpty(),
                address = extras.getString(EXTRA_ADDRESS).orEmpty(),
                mode = extras.getString(EXTRA_MODE).orEmpty(),
                timeStart = extras.getString(EXTRA_TIME_START).orEmpty(),
                timeEnd = extras.getString(EXTRA_TIME_END).orEmpty(),
                startMs = extras.getLong(EXTRA_START_MS, 0L),
                endMs = extras.getLong(EXTRA_END_MS, whenMs),
                progress = extras.getFloat(EXTRA_PROGRESS, 0f),
                isReplaced = extras.getBoolean(EXTRA_IS_REPLACED, false),
                oldDiscipline = extras.getString(EXTRA_OLD_DISCIPLINE),
                homework = extras.getString(EXTRA_HOMEWORK),
                topic = extras.getString(EXTRA_TOPIC),
                accentArgb = extras.getInt(EXTRA_ACCENT_ARGB, 0),
                nextPairNumber = extras.getString(EXTRA_NEXT_PAIR_NUMBER),
                nextDiscipline = extras.getString(EXTRA_NEXT_DISCIPLINE),
                nextRoom = extras.getString(EXTRA_NEXT_ROOM),
                nextTimeStart = extras.getString(EXTRA_NEXT_TIME_START),
                todayCount = extras.getInt(EXTRA_TODAY_COUNT, 0),
                isPreview = extras.getBoolean(EXTRA_IS_PREVIEW, false),
            ),
            fallbackTitle = title,
            whenMs = whenMs,
            postTime = postTime,
            open = open,
            addTaskAction = parcelableIntent(extras, EXTRA_ACTION_ADD_TASK),
            replacementsAction = parcelableIntent(extras, EXTRA_ACTION_REPLACEMENTS),
            attendanceAction = parcelableIntent(extras, EXTRA_ACTION_ATTENDANCE),
            dismissAction = dismissAction,
            icon = icon,
        )
    }

    return parsePairlyFallback(
        key = key,
        pkg = pkg,
        title = title,
        text = text,
        progress = extras.getInt(Notification.EXTRA_PROGRESS, 0),
        progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 1000),
        whenMs = whenMs,
        postTime = postTime,
        open = open,
        dismissAction = dismissAction,
        icon = icon,
    )
}

private fun parcelableIntent(extras: Bundle, key: String): PendingIntent? = runCatching {
    BundleCompat.getParcelable(extras, key, PendingIntent::class.java)
}.getOrNull()

object PairlyParser {
    const val PAIRLY_PACKAGE = "com.fatalist.schedulessa16"
    const val CHANNEL_LIVE = "live_lesson_updates_channel_v2"
    const val CHANNEL_REPLACEMENTS = "schedule_replacements_channel"
    const val CHANNEL_REMINDERS = "lesson_reminders_channel"

    private val seenReplacements = ConcurrentHashMap<String, Long>()

    internal fun onPosted(context: Context, sbn: StatusBarNotification, initial: Boolean): PairlyRouteResult {
        if (sbn.packageName != PAIRLY_PACKAGE) return PairlyRouteResult.NONE
        val n = sbn.notification ?: return PairlyRouteResult.NONE
        val ex = n.extras ?: return PairlyRouteResult.NONE
        val channel = n.channelId.orEmpty()
        val enabled = SettingsRepo.current.cardPairly

        if (channel == CHANNEL_LIVE) {
            if (!enabled) {
                if (IslandBus.pairly.value?.key == sbn.key) IslandBus.pairly.value = null
                return PairlyRouteResult.HANDLED_LIVE
            }
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))
                ?.toString()?.trim().orEmpty()
            val dismissAction = n.actions?.firstOrNull { a ->
                val label = a.title?.toString()?.lowercase().orEmpty()
                "dismiss" in label || "скрыть" in label || "закрыть" in label
            }?.actionIntent
            val info = parsePairlyLiveData(
                key = sbn.key,
                pkg = sbn.packageName,
                extras = ex,
                title = title,
                text = text,
                whenMs = n.`when`,
                postTime = sbn.postTime,
                open = n.contentIntent,
                dismissAction = dismissAction,
                icon = NotificationParser.icon(context, sbn.packageName),
            )
            if (info != null) {
                IslandBus.pairly.value = info
            }
            return PairlyRouteResult.HANDLED_LIVE
        }

        if (!enabled) return PairlyRouteResult.NONE

        if (channel == CHANNEL_REPLACEMENTS) {
            if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return PairlyRouteResult.SUPPRESS_DUPLICATE
            if (!initial) {
                val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val text = (ex.getCharSequence(Notification.EXTRA_TEXT) ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT))
                    ?.toString()?.trim().orEmpty()
                val sig = "${sbn.key}|$title|$text"
                val now = System.currentTimeMillis()
                val prev = seenReplacements[sig]
                if (prev == null || now - prev > 30_000L) {
                    seenReplacements[sig] = now
                    IslandBus.post(
                        Notice(
                            title = title.ifBlank { tr("Замена в расписании", "Schedule change") },
                            state = text.takeIf { it.isNotBlank() },
                            icon = Ios.load(context, R.drawable.ios_refresh),
                            tint = Tints.Orange,
                            style = NoticeStyle.WIDE,
                            extraMs = 1500L,
                            appIcon = NotificationParser.icon(context, sbn.packageName),
                            openPkg = PAIRLY_PACKAGE,
                        ),
                    )
                }
            }
            return PairlyRouteResult.HANDLED_BANNER
        }

        if (channel == CHANNEL_REMINDERS) {
            val activeState = IslandBus.pairly.value?.state
            if (activeState == PairlyState.RECESS || activeState == PairlyState.UPCOMING_FIRST) {
                return PairlyRouteResult.SUPPRESS_DUPLICATE
            }
        }

        return PairlyRouteResult.NONE
    }

    fun onRemoved(key: String) {
        if (IslandBus.pairly.value?.key == key) {
            IslandBus.pairly.value = null
        }
    }
}
