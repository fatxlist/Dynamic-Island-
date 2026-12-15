package com.akira.island.island

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akira.island.core.Controls
import com.akira.island.core.GeminiLiveState
import com.akira.island.core.GeminiLiveStatus
import com.akira.island.core.GeminiOverlayState
import com.akira.island.core.GeminiPhase
import com.akira.island.core.GeminiTaskKind
import com.akira.island.core.GeminiTaskState
import com.akira.island.core.Tints
import com.akira.island.core.formatDuration
import com.akira.island.core.tr
import com.akira.island.data.IslandSettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val GeminiBlue = Color(0xFF4285F4)
internal val GeminiCyan = Color(0xFF24C1E0)
internal val GeminiPurple = Color(0xFF9B72CB)
internal val GeminiPink = Color(0xFFD96570)

internal fun DrawScope.geminiRim(
    corner: Float,
    notch: Boolean,
    phaseAngle: Float,
    pulse: Float,
    intensity: Float = 0.85f,
) {
    if (intensity <= 0.01f) return
    val w = (1.6f + 1.2f * pulse).dp.toPx()
    val rad = (phaseAngle * PI / 180.0)
    val rx = (size.width * 0.45f) * cos(rad).toFloat()
    val ry = (size.height * 0.45f) * sin(rad).toFloat()
    val brush = Brush.linearGradient(
        colors = listOf(GeminiBlue, GeminiCyan, GeminiPurple, GeminiPink, GeminiBlue),
        start = Offset(center.x - rx, center.y - ry),
        end = Offset(center.x + rx, center.y + ry),
    )
    drawIslandRect(
        brush = brush,
        topLeft = Offset(w / 2f, w / 2f),
        size = Size(size.width - w, size.height - w),
        corner = (corner - w / 2f).coerceAtLeast(0f),
        notch = notch,
        style = Stroke(w),
        alpha = (intensity * (0.62f + 0.38f * pulse)).coerceIn(0f, 1f),
    )
}

@Composable
fun GeminiOverlayCompact(g: GeminiOverlayState, s: IslandSettings) {
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val tint = if (g.phase == GeminiPhase.SPEAKING) GeminiPurple else GeminiBlue
    CompactRow(
        h, gap, side * 1.4f,
        left = {
            Icon(Icons.Rounded.AutoAwesome, "Gemini", tint = tint, modifier = Modifier.size(h * 0.54f))
        },
        right = {
            if (g.phase == GeminiPhase.INVOKING || g.phase == GeminiPhase.THINKING) {
                ProgressRing(null, GeminiCyan, Modifier.size(h * 0.48f), stroke = 2.4.dp, animate = !s.reduceEffects)
            } else {
                Equalizer(tint, true, s.liveEqualizer, Modifier.size(h * 0.65f, h * 0.42f), bars = 5)
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun GeminiOverlayExpanded(g: GeminiOverlayState, s: IslandSettings) {
    val context = LocalContext.current
    val now = rememberAlignedWallNow(g.startedAt, countDown = false, active = true)
    val statusText = when (g.phase) {
        GeminiPhase.INVOKING -> tr("Вызов Gemini…", "Summoning Gemini…")
        GeminiPhase.LISTENING -> tr("Слушает…", "Listening…")
        GeminiPhase.THINKING -> tr("Думает…", "Thinking…")
        GeminiPhase.SPEAKING -> tr("Отвечает…", "Speaking…")
    }
    val tint = if (g.phase == GeminiPhase.SPEAKING) GeminiPurple else GeminiBlue
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(tint.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = tint, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Gemini", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold.island)
                Text(statusText, color = GeminiCyan, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                formatDuration((now - g.startedAt).coerceAtLeast(0L)),
                color = tint,
                fontSize = 15.sp,
                style = Digits,
            )
        }
        Spacer(Modifier.height(14.dp))
        Equalizer(
            color = tint,
            playing = g.phase == GeminiPhase.LISTENING || g.phase == GeminiPhase.SPEAKING,
            animate = s.liveEqualizer && !s.reduceEffects,
            modifier = Modifier.fillMaxWidth().height(26.dp),
            bars = 11,
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(
                icon = Icons.Rounded.OpenInNew,
                text = tr("Открыть", "Open"),
                modifier = Modifier.weight(1f),
                bg = GeminiBlue.copy(alpha = 0.22f),
                fg = Color.White,
                compact = true,
            ) { Controls.openGemini(context) }
            PillButton(
                icon = Icons.Rounded.Screenshot,
                text = tr("Экран", "Screen"),
                modifier = Modifier.weight(1f),
                compact = true,
            ) { Controls.askGeminiAboutScreen() }
            PillButton(
                icon = Ios.close,
                text = tr("Скрыть", "Hide"),
                modifier = Modifier.weight(1f),
                bg = Tints.Red.copy(alpha = 0.22f),
                fg = Tints.Red,
                compact = true,
            ) { Controls.hideGeminiOverlay() }
        }
    }
}

@Composable
fun GeminiTaskCompact(t: GeminiTaskState, s: IslandSettings) {
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val fraction = if (t.max > 0) (t.progress.toFloat() / t.max).coerceIn(0f, 1f) else null
    CompactRow(
        h, gap, side * 1.4f,
        left = {
            Icon(Icons.Rounded.AutoAwesome, "Gemini", tint = GeminiBlue, modifier = Modifier.size(h * 0.54f))
        },
        right = {
            if (t.kind == GeminiTaskKind.AUDIO_OVERVIEW && t.playing) {
                Equalizer(GeminiPurple, true, s.liveEqualizer, Modifier.size(h * 0.65f, h * 0.42f), bars = 5)
            } else {
                ProgressRing(
                    progress = if (t.indeterminate) null else fraction,
                    color = GeminiCyan,
                    modifier = Modifier.size(h * 0.5f),
                    stroke = 2.4.dp,
                    animate = !s.reduceEffects,
                )
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun GeminiTaskExpanded(t: GeminiTaskState, s: IslandSettings) {
    val context = LocalContext.current
    val badge = when (t.kind) {
        GeminiTaskKind.DEEP_RESEARCH -> "Deep Research"
        GeminiTaskKind.GENERATION -> tr("Генерация", "Generating")
        GeminiTaskKind.AUDIO_OVERVIEW -> "Audio Overview"
        GeminiTaskKind.BACKGROUND -> tr("Задача Gemini", "Gemini task")
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(t.icon, 42.dp, Icons.Rounded.AutoAwesome, GeminiBlue)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(badge, color = GeminiCyan, fontSize = 12.sp, fontWeight = FontWeight.Medium.island)
                Text(t.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold.island,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (t.subtitle.isNotBlank()) {
                    Text(t.subtitle, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (t.max > 0 || t.indeterminate) {
            Spacer(Modifier.height(12.dp))
            if (t.indeterminate || t.max <= 0) {
                LinearProgressIndicator(
                    color = GeminiCyan,
                    trackColor = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
            } else {
                LinearProgressIndicator(
                    progress = { (t.progress.toFloat() / t.max).coerceIn(0f, 1f) },
                    color = GeminiCyan,
                    trackColor = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (t.kind == GeminiTaskKind.AUDIO_OVERVIEW && Controls.geminiMediaController != null) {
                PillButton(
                    icon = if (t.playing) Ios.pause else Ios.play,
                    text = if (t.playing) tr("Пауза", "Pause") else tr("Играть", "Play"),
                    modifier = Modifier.weight(1f),
                    bg = GeminiPurple.copy(alpha = 0.24f),
                    fg = Color.White,
                    compact = true,
                ) { Controls.toggleGeminiAudioPlayback() }
            }
            PillButton(
                icon = Icons.Rounded.OpenInNew,
                text = tr("Открыть", "Open"),
                modifier = Modifier.weight(1f),
                bg = GeminiBlue.copy(alpha = 0.22f),
                fg = Color.White,
                compact = true,
            ) {
                if (!Controls.send(context, t.open)) Controls.openGemini(context) else Controls.collapse()
            }
            t.stop?.let { stopAction ->
                PillButton(
                    icon = Ios.stop,
                    text = tr("Стоп", "Stop"),
                    modifier = Modifier.weight(1f),
                    bg = Tints.Red.copy(alpha = 0.22f),
                    fg = Tints.Red,
                    compact = true,
                ) {
                    Controls.send(context, stopAction)
                    Controls.collapse()
                }
            }
        }
    }
}

@Composable
fun GeminiLiveCompact(g: GeminiLiveState, s: IslandSettings) {
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val paused = g.status == GeminiLiveStatus.PAUSED
    CompactRow(
        h, gap, side * 1.4f,
        left = {
            Icon(Icons.Rounded.AutoAwesome, "Gemini Live", tint = GeminiBlue, modifier = Modifier.size(h * 0.54f))
        },
        right = {
            if (paused) {
                Icon(Ios.pause, tr("Пауза", "Paused"), tint = GeminiPurple, modifier = Modifier.size(h * 0.46f))
            } else {
                Equalizer(GeminiBlue, true, s.liveEqualizer, Modifier.size(h * 0.65f, h * 0.42f), bars = 5)
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun GeminiLiveExpanded(g: GeminiLiveState, s: IslandSettings) {
    val context = LocalContext.current
    val now = rememberAlignedWallNow(g.startedAt, countDown = false, active = g.status != GeminiLiveStatus.PAUSED)
    val statusText = when (g.status) {
        GeminiLiveStatus.LISTENING -> tr("Слушает…", "Listening…")
        GeminiLiveStatus.SPEAKING -> tr("Отвечает…", "Speaking…")
        GeminiLiveStatus.PAUSED -> tr("На паузе", "Paused")
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(GeminiBlue.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = GeminiBlue, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(g.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold.island,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    g.subtitle.ifBlank { statusText },
                    color = GeminiPurple,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                formatDuration((now - g.startedAt).coerceAtLeast(0L)),
                color = GeminiBlue,
                fontSize = 16.sp,
                style = Digits,
            )
        }
        Spacer(Modifier.height(14.dp))
        Equalizer(
            color = GeminiBlue,
            playing = g.status != GeminiLiveStatus.PAUSED,
            animate = s.liveEqualizer && !s.reduceEffects,
            modifier = Modifier.fillMaxWidth().height(26.dp),
            bars = 11,
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            g.pauseOrMute?.let { action ->
                PillButton(
                    icon = if (g.status == GeminiLiveStatus.PAUSED) Ios.play else Ios.pause,
                    text = if (g.status == GeminiLiveStatus.PAUSED) tr("Продолжить", "Resume") else tr("Пауза", "Pause"),
                    modifier = Modifier.weight(1f),
                    bg = GeminiBlue.copy(alpha = 0.22f),
                    fg = Color.White,
                    compact = true,
                ) { Controls.send(context, action) }
            }
            PillButton(
                icon = Icons.Rounded.OpenInNew,
                text = tr("Открыть", "Open"),
                modifier = Modifier.weight(1f),
                compact = true,
            ) {
                if (!Controls.send(context, g.open)) Controls.openGemini(context) else Controls.collapse()
            }
            g.stop?.let { stopAction ->
                PillButton(
                    icon = Ios.stop,
                    text = tr("Завершить", "End"),
                    modifier = Modifier.weight(1f),
                    bg = Tints.Red.copy(alpha = 0.24f),
                    fg = Tints.Red,
                    compact = true,
                ) {
                    Controls.send(context, stopAction)
                    Controls.collapse()
                }
            }
        }
    }
}
