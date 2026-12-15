package com.akira.island.island

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.akira.island.core.GlassTilt
import com.akira.island.core.glassBodyDensity
import com.akira.island.data.IslandMaterial
import com.akira.island.data.IslandSettings
import com.akira.island.data.resolveOutline

/** Shared by the overlay and local previews: fill, glass, gradient, border and shadow. */
fun Modifier.islandSurface(
    s: IslandSettings,
    card: Boolean,
    shape: Shape,
    accent: Color? = null,
    tilt: () -> GlassTilt = { GlassTilt.Zero },
    sheen: () -> Float = { -1f },
    artworkBackdrop: Modifier = Modifier,
    touchHighlight: Modifier = Modifier,
    rotation: Int = 0,
    shadowStrength: () -> Float = { if (card) 1f else 0f },
    autoKeyline: Boolean = false,
    keylineAlpha: () -> Float = { 1f },
): Modifier {
    val outline = s.resolveOutline(card)
    val base = Color(if (card && s.expandedColorEnabled) s.expandedColor else s.color)
    val fill = base.copy(alpha = base.alpha * s.islandOpacity.coerceIn(20, 100) / 100f)
    val balance = if (outline.fromActivity && accent != null && s.glowBalance) glowBalance(accent, compact = !card) else 1f
    val color = (if (outline.fromActivity) accent ?: Color(outline.color) else Color(outline.color)).let {
        it.copy(alpha = it.alpha * outline.opacity / 100f * balance)
    }
    val edgeShift = when (rotation) {
        -90 -> 3
        90 -> 1
        else -> 0
    }
    fun widthAt(edge: Int) = outline.edges[(edge + edgeShift) % 4].dp
    val shadow = when {
        s.usesBackdropBlur && !s.reduceEffects -> Modifier.outsideSurfaceShadow(shape, 6.dp)
        s.material == IslandMaterial.PLAIN && s.shadow && !s.reduceEffects ->
            Modifier.expandedIslandShadow(shape, shadowStrength)
        else -> Modifier
    }
    val keyline = when {
        outline.visible -> Modifier.islandEdgeOutline(shape, color, widthAt(0), widthAt(1), widthAt(2), widthAt(3))
        autoKeyline && s.material == IslandMaterial.PLAIN && !s.reduceEffects ->
            Modifier.autoIslandKeyline(shape, card, keylineAlpha)
        else -> Modifier
    }
    return this
        .then(shadow)
        .clip(shape)
        .then(when (s.material) {
            IslandMaterial.GLASS -> Modifier.glassSurface(shape, base, s.glassOpacity / 100f,
                tilt = { if (s.reduceEffects) GlassTilt.Zero else tilt() },
                sheen = { if (s.reduceEffects) -1f else sheen() })
            IslandMaterial.FROSTED -> Modifier.frostedSurface(shape, base, s.glassOpacity / 100f)
            IslandMaterial.PLAIN -> Modifier.background(fill)
        })
        .then(artworkBackdrop)
        .then(if (s.bottomGradient > 0) Modifier.background(screenVerticalGradient(rotation,
            0f to Color.Transparent, 1f to Color.Black.copy(alpha = s.bottomGradient.coerceIn(0, 80) / 100f))) else Modifier)
        .then(touchHighlight)
        .then(keyline)
}

/**
 * Two-layer expanded-only soft shadow (`islandcn` `expanded.shadow`), silent on idle/compact/bubble
 * and clipped outside the island shape.
 */
private fun Modifier.expandedIslandShadow(
    shape: Shape,
    shadowStrength: () -> Float,
): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = when (outline) {
        is Outline.Generic -> outline.path
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
    }
    val keyRadius = 15.dp.toPx()
    val keyOffsetY = 9.dp.toPx()
    val tailRadius = 26.dp.toPx()
    val tailOffsetY = 16.dp.toPx()
    val keyFractions = floatArrayOf(0.025f, 0.06f, 0.12f, 0.20f)
    val keyStrokes = Array(keyFractions.size) { i ->
        Stroke(width = keyRadius * 2f * (1f - i / keyFractions.size.toFloat()))
    }
    val tailFractions = floatArrayOf(0.015f, 0.032f, 0.055f)
    val tailStrokes = Array(tailFractions.size) { i ->
        Stroke(width = tailRadius * 2f * (1f - i / tailFractions.size.toFloat()))
    }
    onDrawWithContent {
        val strength = shadowStrength().coerceIn(0f, 1f)
        if (strength > 0.01f && size.width > 0f && size.height > 0f) {
            clipPath(path, clipOp = ClipOp.Difference) {
                translate(top = tailOffsetY) {
                    for (i in tailStrokes.indices) {
                        drawOutline(outline, Color.Black, alpha = tailFractions[i] * strength, style = tailStrokes[i])
                    }
                }
                translate(top = keyOffsetY) {
                    for (i in keyStrokes.indices) {
                        drawOutline(outline, Color.Black, alpha = keyFractions[i] * strength, style = keyStrokes[i])
                    }
                }
            }
        }
        drawContent()
    }
}

/** Thin crisp keyline (`islandcn` `metrics.keyline`), 16% on compact/split and 7% softer when expanded. */
private fun Modifier.autoIslandKeyline(
    shape: Shape,
    card: Boolean,
    keylineAlpha: () -> Float,
): Modifier = drawWithCache {
    val w = 1.25.dp.toPx()
    val outline = shape.createOutline(size, layoutDirection, this)
    val outer = Path()
    val inner = Path()
    val hasInside = size.width > 2f * w && size.height > 2f * w
    when (outline) {
        is Outline.Rounded -> {
            val rr = outline.roundRect
            outer.addRoundRect(rr)
            if (hasInside) {
                fun inset(c: CornerRadius) = CornerRadius((c.x - w).coerceAtLeast(0f), (c.y - w).coerceAtLeast(0f))
                inner.addRoundRect(RoundRect(
                    w, w, size.width - w, size.height - w,
                    inset(rr.topLeftCornerRadius), inset(rr.topRightCornerRadius),
                    inset(rr.bottomRightCornerRadius), inset(rr.bottomLeftCornerRadius),
                ))
            }
        }
        is Outline.Rectangle -> {
            outer.addRect(outline.rect)
            if (hasInside) inner.addRect(Rect(w, w, size.width - w, size.height - w))
        }
        is Outline.Generic -> {
            outer.addPath(outline.path)
            if (hasInside) {
                if (shape is AnimatedIslandShape) inner.addPath(shape.createInsetPath(size, this, w, w, w, w))
                else inner.addRect(Rect(w, w, size.width - w, size.height - w))
            }
        }
    }
    val baseAlpha = if (card) 0.148f else 0.16f
    onDrawWithContent {
        drawContent()
        val a = (baseAlpha * keylineAlpha()).coerceIn(0f, 1f)
        if (a > 0.005f && size.width > 0f && size.height > 0f) {
            val color = Color.White.copy(alpha = a)
            if (hasInside) clipPath(inner, clipOp = ClipOp.Difference) { drawPath(outer, color) }
            else drawPath(outer, color)
        }
    }
}
