package com.akira.island.island

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

const val ISLANDCN_CORNER_SMOOTHING = 0.72f
const val ISLANDCN_EXPANDED_RADIUS_DP = 47.9f
const val ISLANDCN_EXPANDED_SIDE_INSET_DP = 13.83f
const val ISLANDCN_SPLIT_GAP_DP = 7.82f
const val ISLANDCN_BRIDGE_MAX_GAP_DP = 5f
const val ISLANDCN_BRIDGE_HANDLE_SIZE = 2.4f
const val ISLANDCN_BRIDGE_SPREAD = 0.3f

internal interface PathSink {
    fun rewind()
    fun moveTo(x: Float, y: Float)
    fun lineTo(x: Float, y: Float)
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float)
    fun arcTo(rect: Rect, startAngleDegrees: Float, sweepAngleDegrees: Float)
    fun addRect(rect: Rect)
    fun close()
}

private class ComposePathSink(private val path: Path) : PathSink {
    override fun rewind() = path.rewind()
    override fun moveTo(x: Float, y: Float) = path.moveTo(x, y)
    override fun lineTo(x: Float, y: Float) = path.lineTo(x, y)
    override fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
        path.cubicTo(x1, y1, x2, y2, x3, y3)
    override fun arcTo(rect: Rect, startAngleDegrees: Float, sweepAngleDegrees: Float) =
        path.arcTo(rect, startAngleDegrees, sweepAngleDegrees, forceMoveTo = false)
    override fun addRect(rect: Rect) = path.addRect(rect)
    override fun close() = path.close()
}

private data class EdgeEase(
    val s: Float,
    val p: Float,
    val a: Float,
    val b: Float,
    val along: Float,
    val across: Float,
)

private fun edgeEase(r: Float, smoothing: Float, room: Float): EdgeEase {
    if (r <= 1e-4f) return EdgeEase(0f, 0f, 0f, 0f, 0f, 0f)
    val s = smoothing.coerceIn(0f, (room / r - 1f).coerceAtLeast(0f))
    val angle = (PI / 4.0 * s).toFloat()
    val p = (1f + s) * r
    val along = r * (1f - sin(angle))
    val across = r * (1f - cos(angle))
    val c = r * tan(angle / 2f) * cos(angle)
    val b = maxOf(0f, (p - c - along) / 3f)
    return EdgeEase(s = s, p = p, a = 2f * b, b = b, along = along, across = across)
}

/**
 * Populates [path] with a continuous squircle rounded rectangle (`islandcn` `continuousRectPath`),
 * easing circular corner arcs smoothly into straight edges.
 */
fun buildContinuousRectPath(
    path: Path,
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    topRadius: Float,
    bottomRadius: Float,
    smoothing: Float = ISLANDCN_CORNER_SMOOTHING,
) = buildContinuousRect(ComposePathSink(path), x, y, width, height, topRadius, bottomRadius, smoothing)

internal fun buildContinuousRect(
    sink: PathSink,
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    topRadius: Float,
    bottomRadius: Float,
    smoothing: Float = ISLANDCN_CORNER_SMOOTHING,
) {
    sink.rewind()
    val w = width.coerceAtLeast(0f)
    val h = height.coerceAtLeast(0f)
    if (w <= 0f || h <= 0f) return
    val maxR = minOf(w, h) * 0.5f
    val rt = topRadius.coerceIn(0f, maxR)
    val rb = bottomRadius.coerceIn(0f, maxR)
    if (rt < 1e-3f && rb < 1e-3f) {
        sink.addRect(Rect(x, y, x + w, y + h))
        return
    }
    val topAcross = edgeEase(rt, smoothing, w * 0.5f)
    val topDown = edgeEase(rt, smoothing, h * 0.5f)
    val botAcross = if (rb == rt) topAcross else edgeEase(rb, smoothing, w * 0.5f)
    val botDown = if (rb == rt) topDown else edgeEase(rb, smoothing, h * 0.5f)

    fun addCorner(
        kx: Float,
        ky: Float,
        ux: Float,
        uy: Float,
        vx: Float,
        vy: Float,
        inc: EdgeEase,
        out: EdgeEase,
        rc: Float,
        baseStartDeg: Float,
    ) {
        if (rc < 1e-3f) {
            sink.lineTo(kx, ky)
            return
        }
        sink.lineTo(kx + ux * inc.p, ky + uy * inc.p)
        sink.cubicTo(
            kx + ux * (inc.p - inc.a),
            ky + uy * (inc.p - inc.a),
            kx + ux * (inc.p - inc.a - inc.b),
            ky + uy * (inc.p - inc.a - inc.b),
            kx + ux * inc.along + vx * inc.across,
            ky + uy * inc.along + vy * inc.across,
        )
        val cx = kx + (ux + vx) * rc
        val cy = ky + (uy + vy) * rc
        val sweep = (90f - 45f * (inc.s + out.s)).coerceAtLeast(0f)
        if (sweep > 0.01f) {
            sink.arcTo(
                Rect(cx - rc, cy - rc, cx + rc, cy + rc),
                startAngleDegrees = baseStartDeg + 45f * inc.s,
                sweepAngleDegrees = sweep,
            )
        }
        sink.cubicTo(
            kx + vx * (out.p - out.a - out.b),
            ky + vy * (out.p - out.a - out.b),
            kx + vx * (out.p - out.a),
            ky + vy * (out.p - out.a),
            kx + vx * out.p,
            ky + vy * out.p,
        )
    }

    val right = x + w
    val bottom = y + h
    sink.moveTo(x + (if (rt < 1e-3f) 0f else topAcross.p), y)
    addCorner(right, y, -1f, 0f, 0f, 1f, topAcross, topDown, rt, -90f)
    addCorner(right, bottom, 0f, -1f, -1f, 0f, botDown, botAcross, rb, 0f)
    addCorner(x, bottom, 1f, 0f, 0f, -1f, botAcross, botDown, rb, 90f)
    addCorner(x, y, 0f, 1f, 1f, 0f, topDown, topAcross, rt, 180f)
    sink.close()
}

/** Shape using continuous corners matching `islandcn` (`smoothing = 0.72`). */
class ContinuousRoundedShape(
    private val radius: Dp,
    private val smoothing: Float = ISLANDCN_CORNER_SMOOTHING,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx().coerceAtLeast(0f) }
        if (r < 1e-3f || smoothing <= 0f) {
            return RoundedCornerShape(radius).createOutline(size, layoutDirection, density)
        }
        val path = Path()
        buildContinuousRectPath(path, 0f, 0f, size.width, size.height, r, r, smoothing)
        return Outline.Generic(path)
    }
}

/**
 * Gooey metaball neck connecting two circular capsule ends (`islandcn` `bridgePath`),
 * thinning smoothly to nothing as the gap approaches [maxGap].
 */
fun buildMetaballBridgePath(
    path: Path,
    ax: Float,
    ay: Float,
    ar: Float,
    bx: Float,
    by: Float,
    br: Float,
    handleSize: Float = ISLANDCN_BRIDGE_HANDLE_SIZE,
    spread: Float = ISLANDCN_BRIDGE_SPREAD,
    maxGap: Float = 15f,
    power: Float = 1.5f,
): Boolean = buildMetaballBridge(ComposePathSink(path), ax, ay, ar, bx, by, br, handleSize, spread, maxGap, power)

internal fun buildMetaballBridge(
    sink: PathSink,
    ax: Float,
    ay: Float,
    ar: Float,
    bx: Float,
    by: Float,
    br: Float,
    handleSize: Float = ISLANDCN_BRIDGE_HANDLE_SIZE,
    spread: Float = ISLANDCN_BRIDGE_SPREAD,
    maxGap: Float = 15f,
    power: Float = 1.5f,
): Boolean {
    val dx = bx - ax
    val dy = by - ay
    val d = hypot(dx, dy)
    if (ar <= 0f || br <= 0f || d <= abs(ar - br) || maxGap <= 0f) return false
    val gap = d - ar - br
    if (gap >= maxGap) return false

    val reach = gap.coerceAtLeast(0f) / maxGap
    val v = spread * (1f - reach).pow(power)
    if (v <= 1e-4f) return false

    var u1 = 0f
    var u2 = 0f
    if (d < ar + br) {
        u1 = acos(((ar * ar + d * d - br * br) / (2f * ar * d)).coerceIn(-1f, 1f))
        u2 = acos(((br * br + d * d - ar * ar) / (2f * br * d)).coerceIn(-1f, 1f))
    }
    val between = atan2(dy, dx)
    val maxSpread = acos(((ar - br) / d).coerceIn(-1f, 1f))

    val angle1 = between + u1 + (maxSpread - u1) * v
    val angle2 = between - u1 - (maxSpread - u1) * v
    val angle3 = between + PI.toFloat() - u2 - (PI.toFloat() - u2 - maxSpread) * v
    val angle4 = between - PI.toFloat() + u2 + (PI.toFloat() - u2 - maxSpread) * v

    val p1x = ax + ar * cos(angle1)
    val p1y = ay + ar * sin(angle1)
    val p2x = ax + ar * cos(angle2)
    val p2y = ay + ar * sin(angle2)
    val p3x = bx + br * cos(angle3)
    val p3y = by + br * sin(angle3)
    val p4x = bx + br * cos(angle4)
    val p4y = by + br * sin(angle4)

    val total = ar + br
    val handle = minOf(v * handleSize, hypot(p1x - p3x, p1y - p3y) / total) * minOf(1f, (d * 2f) / total)
    val halfPi = (PI / 2.0).toFloat()

    val h1x = p1x + ar * handle * cos(angle1 - halfPi)
    val h1y = p1y + ar * handle * sin(angle1 - halfPi)
    val h2x = p2x + ar * handle * cos(angle2 + halfPi)
    val h2y = p2y + ar * handle * sin(angle2 + halfPi)
    val h3x = p3x + br * handle * cos(angle3 + halfPi)
    val h3y = p3y + br * handle * sin(angle3 + halfPi)
    val h4x = p4x + br * handle * cos(angle4 - halfPi)
    val h4y = p4y + br * handle * sin(angle4 - halfPi)

    sink.rewind()
    sink.moveTo(p1x, p1y)
    sink.cubicTo(h1x, h1y, h3x, h3y, p3x, p3y)
    sink.lineTo(p4x, p4y)
    sink.cubicTo(h4x, h4y, h2x, h2y, p2x, p2y)
    sink.close()
    return true
}
