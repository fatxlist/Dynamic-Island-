package com.akira.island.island

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akira.island.core.AgyAgentState
import com.akira.island.core.AgyFeedEntry
import com.akira.island.core.AgyPhase
import com.akira.island.core.Controls
import com.akira.island.core.IslandBus
import com.akira.island.core.Tints
import com.akira.island.core.formatDuration
import com.akira.island.core.tr
import com.akira.island.data.ExpandStyle
import com.akira.island.data.IslandSettings
import com.akira.island.service.AgyParser

private enum class AgyBlockMode { THINKING, WAITING, RESULT, LOCKED }

internal fun agyPhaseTint(phase: AgyPhase): Color = when (phase) {
    AgyPhase.THINKING -> Tints.Lavender
    AgyPhase.TOOLS -> Tints.Teal
    AgyPhase.RESPONSE -> Tints.Lavender
    AgyPhase.WAITING_APPROVAL -> Tints.Orange
    AgyPhase.COMPACTING -> Tints.Teal
    AgyPhase.DONE -> Tints.Green
}

private fun agyPhaseLabel(phase: AgyPhase): String = when (phase) {
    AgyPhase.THINKING -> tr("Думает…", "Thinking…")
    AgyPhase.TOOLS -> tr("Работает…", "Working…")
    AgyPhase.RESPONSE -> tr("Ответ…", "Responding…")
    AgyPhase.WAITING_APPROVAL -> tr("Ждёт одобрения", "Waiting approval")
    AgyPhase.COMPACTING -> tr("Сжимает…", "Compacting…")
    AgyPhase.DONE -> tr("Готово", "Done")
}

private fun formatAgyDuration(ms: Long): String {
    val totalSec = ms.coerceAtLeast(0L) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return when {
        h > 0L -> "${h}h ${m}m"
        m > 0L -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

private fun openAgyConversation(context: Context, a: AgyAgentState) {
    if (!Controls.send(context, a.open)) {
        Controls.openApp(context, a.pkg)
    }
    Controls.collapse()
    if (a.phase == AgyPhase.DONE) {
        AgyParser.onAppOpened(a.pkg)
    }
}

@Composable
internal fun AgyGlyph(icon: ImageBitmap?, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    if (icon != null) {
        Image(icon, null, modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
    } else {
        Icon(Icons.Rounded.RocketLaunch, "Antigravity", tint = tint, modifier = modifier.size(size))
    }
}

@Composable
internal fun AgyPulseDot(color: Color, size: Dp, animate: Boolean, modifier: Modifier = Modifier) {
    val clock = rememberFxClock(animate)
    Canvas(modifier.size(size * 1.9f)) {
        val k = if (animate) 0.55f + 0.45f * pingPong(clock.value, 950) else 1f
        val r = this.size.minDimension / 2f
        drawCircle(color.copy(alpha = 0.28f * k), radius = r * k)
        drawCircle(color, radius = r / 1.8f)
    }
}

@Composable
fun AgyCompact(a: AgyAgentState, s: IslandSettings) {
    val h = activeHeight(s)
    val gap = compactGap(s)
    val side = sideMax(s)
    val baseW = s.widthDp.dp + s.activeWidth.dp
    val tint = agyPhaseTint(a.phase)
    CompactRow(
        h, gap, side * 1.4f,
        left = {
            AgyGlyph(a.icon, h * 0.56f, tint)
        },
        right = {
            when (a.phase) {
                AgyPhase.THINKING, AgyPhase.COMPACTING -> {
                    val pulseClock = rememberFxClock(!s.reduceEffects)
                    ProgressRing(
                        progress = null,
                        color = tint,
                        modifier = Modifier
                            .size(h * 0.48f)
                            .graphicsLayer {
                                alpha = if (s.reduceEffects) 1f else 0.65f + 0.35f * pingPong(pulseClock.value, 900)
                            },
                        stroke = 2.4.dp,
                        animate = !s.reduceEffects,
                    )
                }
                AgyPhase.TOOLS, AgyPhase.RESPONSE -> {
                    val now = rememberAlignedWallNow(a.startedAt, countDown = false, active = true)
                    val elapsed = (now - a.startedAt).coerceAtLeast(0L)
                    Text(
                        text = formatDuration(elapsed),
                        color = if (a.phase == AgyPhase.TOOLS) Tints.Teal else Color.White,
                        fontSize = 15.sp,
                        style = Digits,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                AgyPhase.WAITING_APPROVAL -> {
                    AgyPulseDot(Tints.Orange, h * 0.25f, !s.reduceEffects)
                }
                AgyPhase.DONE -> {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = tr("Готово", "Done"),
                        tint = Tints.Green,
                        modifier = Modifier.size(h * 0.50f),
                    )
                }
            }
        },
        baseWidth = baseW,
    )
}

@Composable
fun AgyExpanded(a: AgyAgentState, s: IslandSettings) {
    val context = LocalContext.current
    val haptic = rememberHaptic()
    val locked by IslandBus.locked.collectAsState()
    val maxCardHeight = (s.expandedMaxHeight.dp - cameraInset(s) - 37.dp).coerceIn(120.dp, 168.dp)

    val speedScale = islandSpeedScale(s)
    val elasticityScale = islandElasticityScale(s)
    val instant = s.expandStyle == ExpandStyle.INSTANT
    val reduced = s.reduceEffects

    fun <T> swapSpec(settle: Boolean = false): FiniteAnimationSpec<T> = when {
        instant -> snap()
        reduced -> tween(IslandCnMotion.REDUCED_DURATION_MS, easing = FastOutSlowInEasing)
        else -> IslandCnMotion.SHAPE_SWAP.toSpec(speedScale, elasticityScale, settle = settle)
    }

    val now = rememberAlignedWallNow(a.startedAt, countDown = false, active = a.phase != AgyPhase.DONE)
    val endMs = if (a.phase == AgyPhase.DONE) {
        (a.finishedAt ?: a.postTime).coerceAtLeast(a.startedAt)
    } else {
        now
    }
    val elapsedMs = (endMs - a.startedAt).coerceAtLeast(0L)
    val phaseTint by animateColorAsState(agyPhaseTint(a.phase), swapSpec(), label = "agyPhaseTint")

    val blockMode = when {
        locked -> AgyBlockMode.LOCKED
        a.phase == AgyPhase.THINKING || a.phase == AgyPhase.COMPACTING -> AgyBlockMode.THINKING
        a.phase == AgyPhase.TOOLS && a.response.isBlank() -> AgyBlockMode.THINKING
        a.phase == AgyPhase.WAITING_APPROVAL && a.response.isBlank() -> AgyBlockMode.WAITING
        else -> AgyBlockMode.RESULT
    }

    val activeText = when {
        locked -> if (a.phase == AgyPhase.DONE) {
            tr("Ответ готов", "Response ready")
        } else {
            tr("Antigravity работает в фоне…", "Antigravity is working in background…")
        }
        a.phase == AgyPhase.THINKING -> a.thinking.ifBlank { a.stage.ifBlank { tr("Размышляет…", "Thinking…") } }
        a.phase == AgyPhase.COMPACTING -> a.stage.ifBlank { a.thinking.ifBlank { tr("Сжимает контекст…", "Compacting context…") } }
        a.phase == AgyPhase.WAITING_APPROVAL -> a.response.ifBlank {
            a.stage.ifBlank { tr("Требуется подтверждение в Antigravity", "Approval needed in Antigravity") }
        }
        a.phase == AgyPhase.TOOLS -> a.response.ifBlank {
            a.thinking.ifBlank { a.stage.ifBlank { tr("Выполняет шаги…", "Working…") } }
        }
        else -> a.response.ifBlank { a.stage.ifBlank { a.thinking.ifBlank { tr("Готово", "Done") } } }
    }

    val activeNormalized = activeText.trim()
    val feedEntries = if (blockMode == AgyBlockMode.THINKING) {
        a.entries
            .filterNot { it.text.trim().equals(activeNormalized, ignoreCase = true) }
            .takeLast(1)
    } else {
        emptyList()
    }
    val activeBlockKey = if (locked) "locked" else a.activeId
    val showCta = !locked && (a.truncated || a.phase == AgyPhase.WAITING_APPROVAL)

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxCardHeight)
            .clickable(remember { MutableInteractionSource() }, indication = null) {
                haptic()
                openAgyConversation(context, a)
            },
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AgyGlyph(a.icon, 32.dp, phaseTint)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val titleText = if (locked) "Antigravity" else a.title.ifBlank { "Antigravity" }
                    Text(
                        text = titleText,
                        color = Color.White,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold.island,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!locked && a.otherCount > 0) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "+${a.otherCount}",
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            style = Digits,
                            maxLines = 1,
                            softWrap = false,
                            customizable = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AgyPhaseBadge(
                        phase = a.phase,
                        tint = phaseTint,
                        s = s,
                        instant = instant,
                        reduced = reduced,
                        sizeSpec = swapSpec(),
                        bgSpec = swapSpec(),
                    )
                    Spacer(Modifier.width(8.dp))
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "Worked for ${formatAgyDuration(elapsedMs)}",
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        style = Digits.copy(fontWeight = FontWeight.Medium.island),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (feedEntries.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                feedEntries.forEach { entry -> AgyFeedRow(entry) }
            }
        }

        val isCapsule = blockMode == AgyBlockMode.THINKING || blockMode == AgyBlockMode.WAITING
        val targetBg = when (blockMode) {
            AgyBlockMode.THINKING -> Color.White.copy(alpha = 0.06f)
            AgyBlockMode.WAITING -> Tints.Orange.copy(alpha = 0.10f)
            AgyBlockMode.RESULT, AgyBlockMode.LOCKED -> Color.Transparent
        }
        val targetInk = when (blockMode) {
            AgyBlockMode.THINKING -> Color.White.copy(alpha = 0.68f)
            AgyBlockMode.WAITING -> Color.White.copy(alpha = 0.90f)
            AgyBlockMode.RESULT -> Color.White.copy(alpha = 0.94f)
            AgyBlockMode.LOCKED -> Color.White.copy(alpha = 0.72f)
        }
        val bgColor by animateColorAsState(targetBg, swapSpec(), label = "agyCapsuleBg")
        val inkColor by animateColorAsState(targetInk, swapSpec(), label = "agyCapsuleInk")
        val hPad by animateDpAsState(if (isCapsule) 10.dp else 0.dp, swapSpec(), label = "agyPadH")
        val vPad by animateDpAsState(if (isCapsule) 8.dp else 0.dp, swapSpec(), label = "agyPadV")

        val bodyFontSize = when {
            blockMode == AgyBlockMode.THINKING -> 12.5.sp
            activeText.length > 220 -> 13.sp
            else -> 13.5.sp
        }
        val bodyLineHeight = when {
            blockMode == AgyBlockMode.THINKING -> 16.5.sp
            activeText.length > 220 -> 17.5.sp
            else -> 18.sp
        }

        val scrollState = rememberScrollState()
        LaunchedEffect(activeBlockKey, blockMode) {
            scrollState.scrollTo(0)
        }

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .clip(RoundedCornerShape(14.dp))
                .background(bgColor)
                .padding(horizontal = hPad, vertical = vPad),
        ) {
            AnimatedVisibility(
                visible = blockMode == AgyBlockMode.THINKING,
                enter = if (instant) fadeIn(snap()) else fadeIn(swapSpec(settle = true)) + expandVertically(swapSpec()),
                exit = if (instant) fadeOut(snap()) else fadeOut(swapSpec(settle = true)) + shrinkVertically(swapSpec()),
                label = "agyThinkingPulse",
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AgyPulseDot(Tints.Lavender, 4.dp, !reduced)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (a.phase == AgyPhase.COMPACTING) tr("Сжатие", "Compacting")
                        else if (a.phase == AgyPhase.TOOLS) tr("Этап", "Step")
                        else tr("Размышления", "Thinking"),
                        color = Color.White.copy(alpha = 0.50f),
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium.island,
                        maxLines = 1,
                    )
                }
            }

            val showFade = scrollState.canScrollForward && !reduced
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .graphicsLayer {
                        compositingStrategy = if (showFade) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                    }
                    .drawWithContent {
                        drawContent()
                        if (showFade && size.height > 1f) {
                            val fadePx = 16.dp.toPx().coerceAtMost(size.height * 0.45f)
                            val topY = (size.height - fadePx).coerceAtLeast(0f)
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color.White, Color.Transparent),
                                    startY = topY,
                                    endY = size.height,
                                ),
                                topLeft = Offset(0f, topY),
                                size = Size(size.width, fadePx),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    },
            ) {
                Text(
                    text = activeText,
                    color = inkColor,
                    fontSize = bodyFontSize,
                    lineHeight = bodyLineHeight,
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState, enabled = scrollState.maxValue > 0),
                )
            }
        }

        if (showCta) {
            Spacer(Modifier.height(8.dp))
            PillButton(
                icon = Icons.Rounded.OpenInNew,
                text = if (a.phase == AgyPhase.WAITING_APPROVAL) {
                    tr("Подтвердить в Antigravity", "Approve in Antigravity")
                } else {
                    tr("Перейти в Antigravity", "Open Antigravity")
                },
                modifier = Modifier.fillMaxWidth().height(38.dp),
                bg = if (a.phase == AgyPhase.WAITING_APPROVAL) Tints.Orange.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.14f),
                fg = if (a.phase == AgyPhase.WAITING_APPROVAL) Tints.Orange else Color.White,
                compact = true,
            ) {
                openAgyConversation(context, a)
            }
        }
    }
}

@Composable
private fun AgyPhaseBadge(
    phase: AgyPhase,
    tint: Color,
    s: IslandSettings,
    instant: Boolean,
    reduced: Boolean,
    sizeSpec: FiniteAnimationSpec<IntSize>,
    bgSpec: FiniteAnimationSpec<Color>,
) {
    val bg by animateColorAsState(
        tint.copy(alpha = if (phase == AgyPhase.WAITING_APPROVAL || phase == AgyPhase.DONE) 0.18f else 0.12f),
        bgSpec,
        label = "agyBadgeBg",
    )
    Row(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (phase == AgyPhase.DONE) {
            Icon(Icons.Rounded.Check, null, tint = tint, modifier = Modifier.size(11.dp))
        } else {
            AgyPulseDot(tint, 3.5.dp, !s.reduceEffects)
        }
        Spacer(Modifier.width(4.dp))
        AnimatedContent(
            targetState = phase,
            transitionSpec = {
                if (instant || reduced) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    (fadeIn(tween(110, delayMillis = 60)) togetherWith fadeOut(tween(60)))
                        .using(SizeTransform(clip = true) { _, _ -> sizeSpec })
                }
            },
            label = "agyBadgeText",
        ) { targetPhase ->
            Text(
                text = agyPhaseLabel(targetPhase),
                color = tint,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium.island,
                maxLines = 1,
                softWrap = false,
                customizable = false,
            )
        }
    }
}

@Composable
private fun AgyFeedRow(entry: AgyFeedEntry) {
    val dotColor = when (entry.kind) {
        "tool" -> Tints.Teal.copy(alpha = 0.70f)
        "response" -> Color.White.copy(alpha = 0.55f)
        else -> Color.White.copy(alpha = 0.40f)
    }
    val line = remember(entry) {
        buildAnnotatedString {
            if (entry.label.isNotBlank() && entry.text.isNotBlank()) {
                withStyle(
                    SpanStyle(
                        color = Color.White.copy(alpha = 0.44f),
                        fontWeight = FontWeight.Medium.island,
                    ),
                ) {
                    append(entry.label)
                }
                append("  ")
                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.60f))) {
                    append(entry.text)
                }
            } else {
                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.54f))) {
                    append(entry.text.ifBlank { entry.label })
                }
            }
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(4.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(7.dp))
        Text(
            text = line,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
