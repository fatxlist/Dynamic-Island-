package com.akira.island.island

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.akira.island.core.IslandBus
import com.akira.island.core.MediaInfo
import com.akira.island.data.IslandSettings
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Обложка-пластинка.
 *
 *  - «Вращающаяся обложка»: привычная круглая обложка, которая крутится, с отверстием посередине.
 *  - «Виниловая пластинка»: настоящая пластинка — дорожки, обложка как наклейка, отверстие и объёмный
 *    торец. Блик не вращается вместе с диском (как на настоящем проигрывателе: свет неподвижен, а
 *    пластинка идёт под ним) — этот контраст и даёт глубину. С жидким стеклом блик и тень
 *    смещаются при наклоне телефона.
 *
 * В обоих на паузе диск плавно тормозит, а при воспроизведении разгоняется, как проигрыватель.
 */

/**
 * Угол диска. При воспроизведении разгоняется до своей скорости за ~1 с, на паузе тормозит за ~1,6 с.
 * Угол читается только при отрисовке, поэтому вращение не перекомпоновывает плеер.
 */
internal fun vinylCacheKey(diameterPx: Int, density: Float): Long =
    (diameterPx.toLong() shl 32) or (density.toBits().toLong() and 0xFFFFFFFFL)

internal class SpinIntegrator(private val periodMs: Float) {
    private var lastMs = 0L
    var angle = 0f
        private set

    fun advance(nowMs: Long, speed: Float): Float {
        val dt = if (lastMs == 0L || nowMs <= lastMs) 0L else min(nowMs - lastMs, 100L)
        lastMs = nowMs
        if (dt > 0L && speed > 0f) {
            angle = (angle + dt * 360f / periodMs * speed) % 360f
        }
        return angle
    }
}

internal object VinylDiscCache {
    private val cache = object : LinkedHashMap<Long, ImageBitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ImageBitmap>?) = size > 4
    }

    fun get(diameterPx: Int, density: Float): ImageBitmap {
        val key = vinylCacheKey(diameterPx, density)
        synchronized(cache) { cache[key]?.let { return it } }
        val rendered = renderDisc(diameterPx, density)
        synchronized(cache) { cache.put(key, rendered) }
        return rendered
    }

    fun clear() {
        synchronized(cache) { cache.clear() }
    }

    private fun renderDisc(diameterPx: Int, density: Float): ImageBitmap {
        val side = diameterPx.coerceAtLeast(2)
        val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        val r = side / 2f
        val c = r
        val label = r * 0.43f
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(c, c, r, 0xFF232326.toInt(), 0xFF0B0B0C.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(c, c, r, fillPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val inner = label + 1.2f * density
        val outer = r - 1.4f * density
        val step = 1.1f * density
        val hair = 0.5f * density
        strokePaint.strokeWidth = hair
        var radius = inner
        var i = 0
        while (radius < outer) {
            val alpha = ((0.03f + 0.045f * (0.5f + 0.5f * sin(i * 2.399f))) * 255f).roundToInt().coerceIn(0, 255)
            strokePaint.color = (alpha shl 24) or 0xFFFFFF
            canvas.drawCircle(c, c, radius, strokePaint)
            radius += step
            i++
        }
        val gapW = 1.3f * density
        for (f in floatArrayOf(0.38f, 0.7f)) {
            val gap = inner + (outer - inner) * f
            strokePaint.strokeWidth = gapW
            strokePaint.color = (0.7f * 255f).roundToInt() shl 24
            canvas.drawCircle(c, c, gap, strokePaint)
            strokePaint.strokeWidth = hair
            strokePaint.color = (0.10f * 255f).roundToInt() shl 24 or 0xFFFFFF
            canvas.drawCircle(c, c, gap + 0.9f * density, strokePaint)
        }
        strokePaint.strokeWidth = 1.4f * density
        strokePaint.color = 0xFF151517.toInt()
        canvas.drawCircle(c, c, r - 0.7f * density, strokePaint)
        return bmp.asImageBitmap()
    }
}

/** Виниловая пластинка с дорожками, наклейкой, торцом и неподвижным бликом. */
@Composable
internal fun VinylRecord(m: MediaInfo, s: IslandSettings, size: Dp) {
    val spinning = m.playing && !s.reduceEffects
    val speed = animateFloatAsState(if (spinning) 1f else 0f,
        tween(if (spinning) 1_000 else 1_600, easing = FastOutSlowInEasing), label = "vinylSpeed")
    val clock = rememberFxClock(!s.reduceEffects && (spinning || speed.value > 0.002f))
    val spin = remember { SpinIntegrator(RECORD_PERIOD_MS) }
    val tilt = if (s.liquidGlass && !s.reduceEffects) IslandBus.glassTilt.collectAsState()
        else remember { mutableStateOf(com.akira.island.core.GlassTilt.Zero) }
    val art = m.art
    val labelTint = m.accent
    // Наклейка сменяется на новую обложку плавно, не сбрасывая вращение
    val labelAlpha = remember { Animatable(1f) }
    var previousLabel by remember { mutableStateOf(art) }
    var currentLabel by remember { mutableStateOf(art) }
    LaunchedEffect(art, s.reduceEffects) {
        if (s.reduceEffects) {
            labelAlpha.snapTo(1f)
            currentLabel = art
            previousLabel = art
        } else if (art !== currentLabel || labelAlpha.value < 1f) {
            if (art !== currentLabel) {
                previousLabel = currentLabel
                labelAlpha.snapTo(0f)
                currentLabel = art
            }
            labelAlpha.animateTo(1f, tween(350))
            previousLabel = currentLabel
        }
    }
    Spacer(Modifier.size(size).drawWithCache {
        val diamPx = this.size.minDimension.roundToInt().coerceAtLeast(2)
        val disc = VinylDiscCache.get(diamPx, density)
        val r = this.size.minDimension / 2f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val label = r * 0.43f
        val labelPath = Path().apply { addOval(Rect(c, label)) }
        val shadowBrush = Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
            center = Offset.Zero, radius = r * 1.12f)
        val labelFallbackBrush = Brush.radialGradient(listOf(labelTint, labelTint.copy(alpha = 0.6f)), c, label)
        val labelVignetteBrush = Brush.radialGradient(0.75f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f), center = c, radius = label)
        val labelBorderStroke = Stroke(0.9.dp.toPx())
        val sheenBrush = Brush.sweepGradient(
            0.00f to Color.Transparent,
            0.07f to Color.White.copy(alpha = 0.28f),
            0.14f to Color.Transparent,
            0.50f to Color.Transparent,
            0.57f to Color.White.copy(alpha = 0.22f),
            0.64f to Color.Transparent,
            1.00f to Color.Transparent,
            center = c,
        )
        val sheenRingStroke = Stroke(r - label)
        val edgeVignetteBrush = Brush.radialGradient(0.82f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f), center = c, radius = r)
        val rimInset = 0.6.dp.toPx()
        val rimTopLeft = c - Offset(r - rimInset, r - rimInset)
        val rimSize = Size((r - rimInset) * 2f, (r - rimInset) * 2f)
        val rimStroke = Stroke(0.8.dp.toPx())
        val holeStroke = Stroke(0.6.dp.toPx())
        val holeRadius = r * 0.065f
        val dstOffset = IntOffset((c.x - label).toInt(), (c.y - label).toInt())
        val dstSize = IntSize((label * 2).toInt() + 1, (label * 2).toInt() + 1)

        fun DrawScope.drawCachedLabel(img: ImageBitmap?, alpha: Float = 1f) {
            clipPath(labelPath) {
                if (img != null) {
                    val side = min(img.width, img.height)
                    drawImage(img, srcOffset = IntOffset((img.width - side) / 2, (img.height - side) / 2),
                        srcSize = IntSize(side, side), dstOffset = dstOffset, dstSize = dstSize, alpha = alpha)
                } else {
                    drawCircle(labelFallbackBrush, label, c, alpha = alpha)
                }
                drawCircle(labelVignetteBrush, label, c)
            }
            drawCircle(Color.Black.copy(alpha = 0.6f), label, c, style = labelBorderStroke)
        }

        onDrawBehind {
            val t = if (s.reduceEffects) com.akira.island.core.GlassTilt.Zero else tilt.value
            val angle = spin.advance(clock.value, speed.value)
            val sx = c.x + t.x * r * 0.10f
            val sy = c.y + r * 0.07f + t.y * r * 0.06f
            translate(sx, sy) {
                drawCircle(shadowBrush, radius = r * 1.12f, center = Offset.Zero)
            }
            rotate(angle, c) {
                drawImage(disc, dstSize = IntSize(diamPx, diamPx))
                if (labelAlpha.value < 1f) drawCachedLabel(previousLabel)
                drawCachedLabel(currentLabel, alpha = labelAlpha.value)
            }
            rotate(30f + t.x * 40f, c) {
                val ring = (r - label) / 2f
                drawCircle(sheenBrush, label + ring, c, style = sheenRingStroke)
                drawCircle(sheenBrush, label, c, alpha = 0.35f)
            }
            drawCircle(edgeVignetteBrush, r, c)
            drawArc(Color.White.copy(alpha = 0.22f), startAngle = 195f + t.x * 25f, sweepAngle = 95f, useCenter = false,
                topLeft = rimTopLeft, size = rimSize, style = rimStroke)
            drawCircle(Color(0xFF050505), holeRadius, c)
            drawCircle(Color.White.copy(alpha = 0.28f), holeRadius, c, style = holeStroke)
        }
    })
}

/** Один оборот: классическая обложка — медленно, пластинка — быстрее, чтобы было видно, что крутится. */
private const val RECORD_PERIOD_MS = 7_000f
