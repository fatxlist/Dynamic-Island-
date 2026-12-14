package com.akira.island.island

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akira.island.core.Controls
import com.akira.island.core.PairlyInfo
import com.akira.island.core.PairlyState
import com.akira.island.core.Tints
import com.akira.island.core.formatDuration
import com.akira.island.core.tr
import com.akira.island.core.trf
import com.akira.island.data.IslandSettings

@Composable
fun PairlyCompact(p: PairlyInfo, s: IslandSettings) {
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val active = p.endMs > 0L && p.state != PairlyState.FINISHED
    val now = rememberAlignedWallNow(p.endMs, countDown = true, active = active)
    val remaining = (p.endMs - now).coerceAtLeast(0L)

    CompactRow(
        h, gap, side * 1.6f,
        left = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.state == PairlyState.FINISHED) {
                    Icon(Icons.Rounded.Schedule, null, tint = p.accent, modifier = Modifier.size(h * 0.5f))
                } else {
                    val label = if (p.pairNumber.isNotBlank()) tr("${p.pairNumber}п", "#${p.pairNumber}") else "П"
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.accent.copy(alpha = 0.22f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold.island, maxLines = 1)
                    }
                    if (p.isReplaced) {
                        Spacer(Modifier.width(4.dp))
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Tints.Orange))
                    }
                }
            }
        },
        right = {
            when {
                p.state == PairlyState.FINISHED -> Icon(Icons.Rounded.Check, null, tint = p.accent, modifier = Modifier.size(h * 0.48f))
                p.endMs > 0L && remaining > 0L -> Text(
                    formatDuration(remaining + 999L),
                    color = if (p.state == PairlyState.RECESS) Tints.Teal else p.accent,
                    fontSize = 15.sp,
                    style = Digits,
                    maxLines = 1,
                )
                p.room.isNotBlank() -> Text(
                    p.room,
                    color = p.accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold.island,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                else -> Icon(Icons.Rounded.Schedule, null, tint = p.accent, modifier = Modifier.size(h * 0.48f))
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun PairlyExpanded(p: PairlyInfo, s: IslandSettings) {
    val context = LocalContext.current
    val active = p.endMs > 0L && p.state != PairlyState.FINISHED
    val now = rememberAlignedWallNow(p.endMs, countDown = true, active = active)
    val remaining = (p.endMs - now).coerceAtLeast(0L)
    val liveProgress = if (p.startMs > 0L && p.endMs > p.startMs) {
        ((now - p.startMs).toFloat() / (p.endMs - p.startMs).toFloat()).coerceIn(0f, 1f)
    } else {
        p.progress
    }

    val statusText = when (p.state) {
        PairlyState.ONGOING -> if (p.pairNumber.isNotBlank()) trf("Идёт {0} пара", "Class {0} now", p.pairNumber)
            else tr("Идёт пара", "Class in progress")
        PairlyState.RECESS -> tr("Перемена", "Break")
        PairlyState.GAP -> tr("Окно", "Gap")
        PairlyState.UPCOMING_FIRST -> if (p.pairNumber.isNotBlank()) trf("Скоро {0} пара", "Class {0} soon", p.pairNumber)
            else tr("Скоро пара", "Class soon")
        PairlyState.FINISHED -> tr("Пары закончились", "Done for today")
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(p.accent))
            Spacer(Modifier.width(7.dp))
            Text(statusText, color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold.island)
            if (p.isReplaced) {
                Spacer(Modifier.width(8.dp))
                Text(
                    tr("Замена", "Changed"),
                    color = Tints.Orange,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold.island,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Tints.Orange.copy(alpha = 0.2f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (p.state != PairlyState.FINISHED && p.endMs > 0L && remaining > 0L) {
                Text(formatDuration(remaining + 999L), color = Color.White, fontSize = 15.sp, style = Digits)
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            p.discipline.ifBlank { tr("Расписание Pairly", "Pairly schedule") },
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold.island,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        val meta = buildList {
            if (p.room.isNotBlank()) add(trf("каб. {0}", "rm. {0}", p.room))
            if (p.teacher.isNotBlank()) add(p.teacher)
            if (p.timeStart.isNotBlank() && p.timeEnd.isNotBlank()) add("${p.timeStart}–${p.timeEnd}")
        }.joinToString(" · ")
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(meta, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        if (p.isReplaced && !p.oldDiscipline.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                trf("Было: {0}", "Was: {0}", p.oldDiscipline),
                color = Tints.Orange.copy(alpha = 0.85f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (p.state == PairlyState.ONGOING || p.state == PairlyState.RECESS || p.state == PairlyState.UPCOMING_FIRST) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f))) {
                Box(
                    Modifier
                        .fillMaxWidth(liveProgress.coerceIn(0.03f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(p.accent),
                )
            }
        }

        val detailLine = when {
            !p.homework.isNullOrBlank() -> trf("ДЗ: {0}", "HW: {0}", p.homework)
            !p.topic.isNullOrBlank() -> p.topic
            else -> null
        }
        if (!detailLine.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(detailLine, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        if (!p.nextDiscipline.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            val nextPrefix = if (!p.nextPairNumber.isNullOrBlank()) trf("{0}п · ", "#{0} · ", p.nextPairNumber) else ""
            val nextRoom = if (!p.nextRoom.isNullOrBlank()) " (${p.nextRoom})" else ""
            Text(
                trf("Далее: {0}{1}{2}", "Next: {0}{1}{2}", nextPrefix, p.nextDiscipline, nextRoom),
                color = Color.White.copy(alpha = 0.56f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(
                icon = Icons.Rounded.Schedule,
                text = tr("Расписание", "Schedule"),
                modifier = Modifier.weight(1f),
                bg = p.accent.copy(alpha = 0.22f),
                fg = Color.White,
                compact = true,
            ) {
                if (!Controls.send(context, p.open)) Controls.openApp(context, p.pkg) else Controls.collapse()
            }
            p.addTaskAction?.let { addHw ->
                PillButton(
                    icon = Icons.Rounded.Add,
                    text = tr("+ ДЗ", "+ HW"),
                    compact = true,
                ) {
                    Controls.send(context, addHw)
                    Controls.collapse()
                }
            }
            when {
                p.isReplaced && p.replacementsAction != null -> PillButton(
                    icon = Icons.Rounded.SwapHoriz,
                    text = tr("Замены", "Changes"),
                    bg = Tints.Orange.copy(alpha = 0.2f),
                    fg = Tints.Orange,
                    compact = true,
                ) {
                    Controls.send(context, p.replacementsAction)
                    Controls.collapse()
                }
                p.state == PairlyState.FINISHED && p.attendanceAction != null -> PillButton(
                    icon = Icons.Rounded.Check,
                    text = tr("Журнал", "Log"),
                    compact = true,
                ) {
                    Controls.send(context, p.attendanceAction)
                    Controls.collapse()
                }
                p.isPreview && p.dismissAction != null -> PillButton(
                    icon = Ios.close,
                    text = tr("Скрыть", "Dismiss"),
                    compact = true,
                ) {
                    Controls.send(context, p.dismissAction)
                    Controls.collapse()
                }
            }
        }
    }
}
