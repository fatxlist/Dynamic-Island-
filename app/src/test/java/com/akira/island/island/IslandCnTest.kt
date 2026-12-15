package com.akira.island.island

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.geometry.Rect
import com.akira.island.data.Elasticity
import com.akira.island.data.ExpandStyle
import com.akira.island.data.IslandSettings
import com.akira.island.data.TapAction
import com.akira.island.data.fittedToCutout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class RecordingPathSink : PathSink {
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var ops = 0
    var closed = false

    private fun record(x: Float, y: Float) {
        minX = minOf(minX, x)
        minY = minOf(minY, y)
        maxX = maxOf(maxX, x)
        maxY = maxOf(maxY, y)
        ops++
    }

    override fun rewind() {
        minX = Float.POSITIVE_INFINITY
        minY = Float.POSITIVE_INFINITY
        maxX = Float.NEGATIVE_INFINITY
        maxY = Float.NEGATIVE_INFINITY
        ops = 0
        closed = false
    }

    override fun moveTo(x: Float, y: Float) = record(x, y)
    override fun lineTo(x: Float, y: Float) = record(x, y)
    override fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        record(x1, y1); record(x2, y2); record(x3, y3)
    }
    override fun arcTo(rect: Rect, startAngleDegrees: Float, sweepAngleDegrees: Float) {
        record(rect.left, rect.top); record(rect.right, rect.bottom)
    }
    override fun addRect(rect: Rect) {
        record(rect.left, rect.top); record(rect.right, rect.bottom)
    }
    override fun close() {
        closed = true
    }
}

class IslandCnTest {
    @Test
    fun continuousRectPathHandlesCapsuleExpandedNotchAndZeroBounds() {
        val sink = RecordingPathSink()
        buildContinuousRect(sink, 0f, 0f, 150f, 37f, 18.5f, 18.5f)
        assertTrue(sink.ops > 0 && sink.closed)
        assertEquals(0f, sink.minX, 0.2f)
        assertEquals(0f, sink.minY, 0.2f)
        assertEquals(150f, sink.maxX, 0.2f)
        assertEquals(37f, sink.maxY, 0.2f)

        buildContinuousRect(sink, 0f, 0f, 374f, 105f, 47.9f, 47.9f)
        assertTrue(sink.ops > 0 && sink.closed)
        assertEquals(374f, sink.maxX, 0.2f)
        assertEquals(105f, sink.maxY, 0.2f)

        buildContinuousRect(sink, 0f, 0f, 120f, 37f, 0f, 18.5f)
        assertTrue(sink.ops > 0 && sink.closed)

        buildContinuousRect(sink, 0f, 0f, 0f, 37f, 18.5f, 18.5f)
        assertEquals(0, sink.ops)
    }

    @Test
    fun metaballBridgeConnectsWithinMaxGapAndBreaksBeyondIt() {
        val sink = RecordingPathSink()
        assertTrue(buildMetaballBridge(sink, 100f, 20f, 18.5f, 140f, 20f, 18.5f, maxGap = 15f))
        assertTrue(sink.ops > 0 && sink.closed)

        assertFalse(buildMetaballBridge(sink, 100f, 20f, 18.5f, 155f, 20f, 18.5f, maxGap = 15f))
    }

    @Test
    fun transitionClassificationAndSpringsMatchIslandCnSpecs() {
        assertEquals(IslandTransitionKind.APPEAR, classifyTransition(fromIdle = true, fromExpanded = false, toIdle = false, toExpanded = false))
        assertEquals(IslandTransitionKind.DISMISS, classifyTransition(fromIdle = false, fromExpanded = false, toIdle = true, toExpanded = false))
        assertEquals(IslandTransitionKind.EXPAND, classifyTransition(fromIdle = false, fromExpanded = false, toIdle = false, toExpanded = true, fromPress = false))
        assertEquals(IslandTransitionKind.PRESS_EXPAND, classifyTransition(fromIdle = false, fromExpanded = false, toIdle = false, toExpanded = true, fromPress = true))
        assertEquals(IslandTransitionKind.APPEAR_EXPAND, classifyTransition(fromIdle = true, fromExpanded = false, toIdle = false, toExpanded = true))
        assertEquals(IslandTransitionKind.COLLAPSE, classifyTransition(fromIdle = false, fromExpanded = true, toIdle = false, toExpanded = false))
        assertEquals(IslandTransitionKind.SWAP, classifyTransition(fromIdle = false, fromExpanded = true, toIdle = false, toExpanded = true))

        val s = IslandSettings(expandStyle = ExpandStyle.FRUIT, elasticity = Elasticity.LOW, durationPercent = 35)
        val appear = islandTransitionSpec<Float>(s, IslandTransitionKind.APPEAR) as SpringSpec<Float>
        assertEquals(0.62f, appear.dampingRatio, 0.001f)
        assertEquals(IslandCnMotion.SHAPE_APPEAR.stiffness(1f), appear.stiffness, 0.1f)

        val settled = islandTransitionSpec<Float>(s, IslandTransitionKind.COLLAPSE, settle = true) as SpringSpec<Float>
        assertEquals(1f, settled.dampingRatio, 0.001f)

        val reduced = islandTransitionSpec<Float>(s.copy(reduceEffects = true), IslandTransitionKind.EXPAND) as TweenSpec<Float>
        assertEquals(IslandCnMotion.REDUCED_DURATION_MS, reduced.durationMillis)
    }

    @Test
    fun pixel10DefaultsAndCutoutFitMatchIphoneProportions() {
        val d = IslandSettings()
        assertEquals(120, d.width)
        assertEquals(37, d.height)
        assertEquals(10, d.offsetY)
        assertEquals(0, d.activeExtra)
        assertEquals(56, d.activeWidth)
        assertTrue(d.shadow)
        assertEquals(TapAction.OPEN_APP, d.tapAction)
        assertEquals(TapAction.EXPAND, d.longPressAction)
        assertTrue(d.collapseOnShade)
        assertFalse(d.playerGradient)

        val fitted = d.fittedToCutout(
            cutoutLeftPx = 504,
            cutoutTopPx = 28,
            cutoutRightPx = 576,
            cutoutBottomPx = 100,
            screenWidthPx = 1080,
            density = 2.625f,
        )
        assertEquals(368, fitted.fineHeight)
        assertEquals(1200, fitted.fineWidth)
        assertEquals(0, fitted.fineOffsetX)
    }
}
