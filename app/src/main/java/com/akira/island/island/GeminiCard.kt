package com.akira.island.island

import android.content.Context
import android.os.Build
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
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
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
import com.akira.island.core.IslandBus
import com.akira.island.core.Tints
import com.akira.island.core.formatDuration
import com.akira.island.core.tr
import com.akira.island.data.IslandSettings
import kotlin.math.PI
import kotlin.math.cos

// Классическая палитра Gemini — запасная: Android < 12 или нет системных цветов
internal val GeminiBlue = Color(0xFF4285F4)
internal val GeminiCyan = Color(0xFF24C1E0)
internal val GeminiPurple = Color(0xFF9B72CB)
internal val GeminiPink = Color(0xFFD96570)

/** Акценты Gemini, синхронизированные с цветами темы (Material You), как у самого Gemini. */
@Immutable
internal data class GeminiPalette(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val highlight: Color,
    val container: Color,
    val onContainer: Color,
    val outerGlow: Color,
)

internal val DefaultGeminiPalette = GeminiPalette(
    primary = GeminiBlue,
    secondary = GeminiCyan,
    tertiary = GeminiPurple,
    highlight = Color(0xFF9EC5FF),
    container = GeminiBlue.copy(alpha = 0.22f),
    onContainer = Color.White,
    outerGlow = GeminiBlue,
)

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

internal fun geminiPaletteFromScheme(scheme: ColorScheme?): GeminiPalette {
    if (scheme == null) return DefaultGeminiPalette
    val highlight = if (scheme.onPrimaryContainer.luminance() >= scheme.primary.luminance()) scheme.onPrimaryContainer
    else lerp(scheme.primary, Color.White, 0.35f)
    val container = if (scheme.secondaryContainer.luminance() <= 0.35f) scheme.secondaryContainer
    else lerp(Color(0xFF1A181C), scheme.secondary, 0.28f)
    val onContainer = if (contrastRatio(scheme.onSecondaryContainer, container) >= 4.5f) scheme.onSecondaryContainer
    else onAccent(container)
    return GeminiPalette(
        primary = scheme.primary,
        secondary = scheme.secondary,
        tertiary = scheme.tertiary,
        highlight = highlight,
        container = container,
        onContainer = onContainer,
        outerGlow = lerp(scheme.primary, scheme.tertiary, 0.28f),
    )
}

internal fun resolveGeminiPalette(context: Context): GeminiPalette {
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { dynamicDarkColorScheme(context) }.getOrNull()
    } else null
    return geminiPaletteFromScheme(scheme)
}

@Composable
internal fun rememberGeminiPalette(): GeminiPalette {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val revision by IslandBus.themeRevision.collectAsState()
    return remember(context, configuration, revision) { resolveGeminiPalette(context) }
}

/** Светящаяся полоса у нижнего края капсулы цветами темы — как нижнее свечение у Gemini. */
internal fun DrawScope.geminiBottomGlow(
    palette: GeminiPalette,
    phaseAngle: Float,
    pulse: Float,
    intensity: Float = 0.85f,
) {
    if (intensity <= 0.01f || size.width <= 0f || size.height <= 0f) return
    val strength = (intensity * (0.72f + 0.28f * pulse)).coerceIn(0f, 1f)
    val rad = phaseAngle * PI / 180.0
    val cx = size.width * (0.5f + 0.16f * cos(rad).toFloat())
    val bottomY = size.height

    val washCenter = Offset(cx, bottomY * 1.08f)
    val washRadius = maxOf(size.width * 0.58f, size.height * 1.05f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to palette.primary.copy(alpha = 0.42f * strength),
            0.45f to palette.tertiary.copy(alpha = 0.22f * strength),
            0.78f to palette.secondary.copy(alpha = 0.08f * strength),
            1f to Color.Transparent,
            center = washCenter,
            radius = washRadius,
        ),
        radius = washRadius,
        center = washCenter,
    )

    val coreRadius = minOf(size.height * 0.85f, 88.dp.toPx()).coerceAtLeast(1f)
    val scaleX = (size.width * 0.44f / coreRadius).coerceIn(0.8f, 4.0f)
    val coreCenter = Offset(cx, bottomY)
    scale(scaleX = scaleX, scaleY = 0.56f, pivot = coreCenter) {
        drawCircle(
            brush = Brush.radialGradient(
                0f to palette.highlight.copy(alpha = 0.76f * strength),
                0.35f to palette.primary.copy(alpha = 0.46f * strength),
                0.72f to palette.secondary.copy(alpha = 0.14f * strength),
                1f to Color.Transparent,
                center = coreCenter,
                radius = coreRadius,
            ),
            radius = coreRadius,
            center = coreCenter,
        )
    }
}

@Composable
internal fun MaterialAccentIcon(
    icon: ImageVector,
    contentDescription: String?,
    palette: GeminiPalette,
    modifier: Modifier = Modifier,
    emphasizeTertiary: Boolean = false,
) {
    val colors = remember(palette, emphasizeTertiary) {
        if (emphasizeTertiary) {
            listOf(palette.highlight, palette.tertiary, palette.primary)
        } else {
            listOf(palette.highlight, palette.primary, palette.tertiary)
        }
    }
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = Color.White,
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (size.width > 0f && size.height > 0f) {
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = colors,
                            start = Offset.Zero,
                            end = Offset(size.width, size.height),
                        ),
                        blendMode = BlendMode.SrcIn,
                    )
                }
            },
    )
}

@Composable
fun GeminiOverlayCompact(g: GeminiOverlayState, s: IslandSettings) {
    val palette = rememberGeminiPalette()
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val tint = if (g.phase == GeminiPhase.SPEAKING) palette.tertiary else palette.primary
    CompactRow(
        h, gap, side * 1.4f,
        left = {
            MaterialAccentIcon(Ios.gemini, "Gemini", palette, Modifier.size(h * 0.56f), emphasizeTertiary = g.phase == GeminiPhase.SPEAKING)
        },
        right = {
            if (g.phase == GeminiPhase.INVOKING || g.phase == GeminiPhase.THINKING) {
                ProgressRing(null, palette.highlight, Modifier.size(h * 0.48f), stroke = 2.4.dp, animate = !s.reduceEffects)
            } else {
                Equalizer(tint, true, s.liveEqualizer, Modifier.size(h * 0.65f, h * 0.42f), bars = 5)
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun GeminiOverlayExpanded(g: GeminiOverlayState, s: IslandSettings) {
    val palette = rememberGeminiPalette()
    val context = LocalContext.current
    val now = rememberAlignedWallNow(g.startedAt, countDown = false, active = true)
    val statusText = when (g.phase) {
        GeminiPhase.INVOKING -> tr("Вызов Gemini…", "Summoning Gemini…")
        GeminiPhase.LISTENING -> tr("Слушает…", "Listening…")
        GeminiPhase.THINKING -> tr("Думает…", "Thinking…")
        GeminiPhase.SPEAKING -> tr("Отвечает…", "Speaking…")
    }
    val tint = if (g.phase == GeminiPhase.SPEAKING) palette.tertiary else palette.primary
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(palette.container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Ios.gemini, null, tint = palette.onContainer, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Gemini", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold.island)
                Text(statusText, color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                bg = palette.container,
                fg = palette.onContainer,
                compact = true,
            ) { Controls.openGemini(context) }
            PillButton(
                icon = Icons.Rounded.Screenshot,
                text = tr("Экран", "Screen"),
                modifier = Modifier.weight(1f),
                bg = palette.container.copy(alpha = 0.72f),
                fg = palette.onContainer,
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
    val palette = rememberGeminiPalette()
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val fraction = if (t.max > 0) (t.progress.toFloat() / t.max).coerceIn(0f, 1f) else null
    CompactRow(
        h, gap, side * 1.4f,
        left = {
            MaterialAccentIcon(Ios.gemini, "Gemini", palette, Modifier.size(h * 0.56f))
        },
        right = {
            if (t.kind == GeminiTaskKind.AUDIO_OVERVIEW && t.playing) {
                Equalizer(palette.tertiary, true, s.liveEqualizer, Modifier.size(h * 0.65f, h * 0.42f), bars = 5)
            } else {
                ProgressRing(
                    progress = if (t.indeterminate) null else fraction,
                    color = palette.secondary,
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
    val palette = rememberGeminiPalette()
    val context = LocalContext.current
    val badge = when (t.kind) {
        GeminiTaskKind.DEEP_RESEARCH -> "Deep Research"
        GeminiTaskKind.GENERATION -> tr("Генерация", "Generating")
        GeminiTaskKind.AUDIO_OVERVIEW -> "Audio Overview"
        GeminiTaskKind.BACKGROUND -> tr("Задача Gemini", "Gemini task")
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(palette.container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Ios.gemini, null, tint = palette.onContainer, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(badge, color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.Medium.island)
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
                    color = palette.primary,
                    trackColor = palette.container.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
            } else {
                LinearProgressIndicator(
                    progress = { (t.progress.toFloat() / t.max).coerceIn(0f, 1f) },
                    color = palette.primary,
                    trackColor = palette.container.copy(alpha = 0.65f),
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
                    bg = palette.container,
                    fg = palette.onContainer,
                    compact = true,
                ) { Controls.toggleGeminiAudioPlayback() }
            }
            PillButton(
                icon = Icons.Rounded.OpenInNew,
                text = tr("Открыть", "Open"),
                modifier = Modifier.weight(1f),
                bg = palette.container,
                fg = palette.onContainer,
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
    val palette = rememberGeminiPalette()
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val paused = g.status == GeminiLiveStatus.PAUSED
    val tint = if (g.status == GeminiLiveStatus.SPEAKING) palette.tertiary else palette.primary
    CompactRow(
        h, gap, side * 1.4f,
        left = {
            MaterialAccentIcon(Ios.gemini, "Gemini Live", palette, Modifier.size(h * 0.56f), emphasizeTertiary = g.status == GeminiLiveStatus.SPEAKING)
        },
        right = {
            if (paused) {
                Icon(Ios.pause, tr("Пауза", "Paused"), tint = palette.secondary, modifier = Modifier.size(h * 0.46f))
            } else {
                Equalizer(tint, true, s.liveEqualizer, Modifier.size(h * 0.65f, h * 0.42f), bars = 5)
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun GeminiLiveExpanded(g: GeminiLiveState, s: IslandSettings) {
    val palette = rememberGeminiPalette()
    val context = LocalContext.current
    val now = rememberAlignedWallNow(g.startedAt, countDown = false, active = g.status != GeminiLiveStatus.PAUSED)
    val statusText = when (g.status) {
        GeminiLiveStatus.LISTENING -> tr("Слушает…", "Listening…")
        GeminiLiveStatus.SPEAKING -> tr("Отвечает…", "Speaking…")
        GeminiLiveStatus.PAUSED -> tr("На паузе", "Paused")
    }
    val tint = if (g.status == GeminiLiveStatus.SPEAKING) palette.tertiary else palette.primary
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(palette.container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Ios.gemini, null, tint = palette.onContainer, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(g.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold.island,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    g.subtitle.ifBlank { statusText },
                    color = palette.secondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                formatDuration((now - g.startedAt).coerceAtLeast(0L)),
                color = tint,
                fontSize = 16.sp,
                style = Digits,
            )
        }
        Spacer(Modifier.height(14.dp))
        Equalizer(
            color = tint,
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
                    bg = palette.container,
                    fg = palette.onContainer,
                    compact = true,
                ) { Controls.send(context, action) }
            }
            PillButton(
                icon = Icons.Rounded.OpenInNew,
                text = tr("Открыть", "Open"),
                modifier = Modifier.weight(1f),
                bg = palette.container.copy(alpha = 0.72f),
                fg = palette.onContainer,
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
