package com.akira.island.island

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.akira.island.data.Elasticity
import com.akira.island.data.ExpandStyle
import com.akira.island.data.IslandSettings
import kotlin.math.PI
import kotlin.math.pow

/** Transitions fitted from iOS simulator recordings in `islandcn` (`lib/island/motion.ts`). */
enum class IslandTransitionKind {
    APPEAR,
    EXPAND,
    PRESS_EXPAND,
    APPEAR_EXPAND,
    SWAP,
    COLLAPSE,
    DISMISS,
    SPLIT,
    UNSPLIT,
    RESIZE,
}

data class IslandCnSpring(val response: Float, val dampingFraction: Float) {
    fun stiffness(speedScale: Float = 1f): Float {
        val r = (response * speedScale).coerceAtLeast(0.05f)
        return ((2.0 * PI) / r).pow(2).toFloat()
    }

    fun <T> toSpec(speedScale: Float = 1f, dampingScale: Float = 1f, settle: Boolean = false): FiniteAnimationSpec<T> =
        spring(
            dampingRatio = if (settle) 1f else (dampingFraction * dampingScale).coerceIn(0.45f, 1f),
            stiffness = stiffness(speedScale),
        )
}

object IslandCnMotion {
    val SHAPE_APPEAR = IslandCnSpring(0.483f, 0.62f)
    val SHAPE_EXPAND = IslandCnSpring(0.517f, 0.824f)
    val SHAPE_PRESS_EXPAND = IslandCnSpring(0.387f, 0.792f)
    val SHAPE_APPEAR_EXPAND = IslandCnSpring(0.54f, 0.811f)
    val SHAPE_SWAP = IslandCnSpring(0.498f, 0.829f)
    val SHAPE_COLLAPSE = IslandCnSpring(0.479f, 0.894f)
    val SHAPE_DISMISS = IslandCnSpring(0.432f, 1.0f)
    val SHAPE_SPLIT = IslandCnSpring(0.505f, 0.815f)
    val SHAPE_UNSPLIT = IslandCnSpring(0.487f, 0.794f)
    val SHAPE_RESIZE = IslandCnSpring(0.5f, 0.82f)

    val CORNER_EXPAND = IslandCnSpring(0.448f, 0.87f)
    val CORNER_PRESS_EXPAND = IslandCnSpring(0.32f, 0.831f)
    val CORNER_APPEAR_EXPAND = IslandCnSpring(0.452f, 0.865f)
    val CORNER_SWAP = IslandCnSpring(0.41f, 0.888f)
    val CORNER_COLLAPSE = IslandCnSpring(0.449f, 0.94f)

    val BUBBLE_SPLIT = IslandCnSpring(0.376f, 0.811f)
    val BUBBLE_UNSPLIT = IslandCnSpring(0.25f, 1.0f)

    val PRESS_SWELL = IslandCnSpring(0.803f, 0.641f)
    val PRESS_RELEASE = IslandCnSpring(0.30f, 1.0f)
    val PRESS_IDLE_RELEASE = IslandCnSpring(0.53f, 0.77f)
    val BUBBLE_SWELL = IslandCnSpring(0.509f, 0.45f)

    val SHADOW_RAMP = IslandCnSpring(0.36f, 1.0f)
    val SHADOW_RAMP_PRESS = IslandCnSpring(0.507f, 0.839f)

    const val PRESS_SWELL_TARGET = 1.187f
    const val PRESS_SWELL_VISUAL = 1.12f
    const val BUBBLE_SWELL_TARGET = 1.0622f
    const val LONG_PRESS_MS = 216L
    const val IDLE_HOLD_RETURN_MS = 236L
    const val COLLAPSE_LIFT_DP = 1.4f
    const val REDUCED_DURATION_MS = 200
}

fun classifyTransition(
    fromIdle: Boolean,
    fromExpanded: Boolean,
    toIdle: Boolean,
    toExpanded: Boolean,
    fromPress: Boolean = false,
): IslandTransitionKind = when {
    fromExpanded && toIdle -> IslandTransitionKind.DISMISS
    fromExpanded && !toExpanded -> IslandTransitionKind.COLLAPSE
    fromExpanded && toExpanded -> IslandTransitionKind.SWAP
    fromIdle && toExpanded -> IslandTransitionKind.APPEAR_EXPAND
    !fromExpanded && toExpanded -> if (fromPress) IslandTransitionKind.PRESS_EXPAND else IslandTransitionKind.EXPAND
    fromIdle && !toIdle -> IslandTransitionKind.APPEAR
    !fromIdle && toIdle -> IslandTransitionKind.DISMISS
    else -> IslandTransitionKind.RESIZE
}

/** 1.0 at the default durationPercent (35); faster toward 0%, slower toward 100%. */
fun islandSpeedScale(s: IslandSettings): Float {
    val t = s.durationPercent.coerceIn(0, 100) / 100f
    return if (t <= 0.35f) {
        0.55f * (1f / 0.55f).pow(t / 0.35f)
    } else {
        1.85f.pow((t - 0.35f) / 0.65f)
    }
}

/** 1.0 at default Elasticity.LOW so `islandcn` damping ratios apply verbatim. */
fun islandElasticityScale(s: IslandSettings): Float = when (s.elasticity) {
    Elasticity.NONE -> 1.35f
    Elasticity.LOW -> 1f
    Elasticity.MEDIUM -> 0.85f
    Elasticity.HIGH -> 0.72f
}

private fun baseSpringFor(kind: IslandTransitionKind, isCorner: Boolean): IslandCnSpring = when (kind) {
    IslandTransitionKind.APPEAR -> IslandCnMotion.SHAPE_APPEAR
    IslandTransitionKind.EXPAND -> if (isCorner) IslandCnMotion.CORNER_EXPAND else IslandCnMotion.SHAPE_EXPAND
    IslandTransitionKind.PRESS_EXPAND -> if (isCorner) IslandCnMotion.CORNER_PRESS_EXPAND else IslandCnMotion.SHAPE_PRESS_EXPAND
    IslandTransitionKind.APPEAR_EXPAND -> if (isCorner) IslandCnMotion.CORNER_APPEAR_EXPAND else IslandCnMotion.SHAPE_APPEAR_EXPAND
    IslandTransitionKind.SWAP -> if (isCorner) IslandCnMotion.CORNER_SWAP else IslandCnMotion.SHAPE_SWAP
    IslandTransitionKind.COLLAPSE -> if (isCorner) IslandCnMotion.CORNER_COLLAPSE else IslandCnMotion.SHAPE_COLLAPSE
    IslandTransitionKind.DISMISS -> IslandCnMotion.SHAPE_DISMISS
    IslandTransitionKind.SPLIT -> IslandCnMotion.SHAPE_SPLIT
    IslandTransitionKind.UNSPLIT -> IslandCnMotion.SHAPE_UNSPLIT
    IslandTransitionKind.RESIZE -> IslandCnMotion.SHAPE_RESIZE
}

fun <T> islandTransitionSpec(
    s: IslandSettings,
    kind: IslandTransitionKind,
    settle: Boolean = false,
    isCorner: Boolean = false,
): FiniteAnimationSpec<T> {
    if (s.expandStyle == ExpandStyle.INSTANT) return snap()
    if (s.reduceEffects) return tween(IslandCnMotion.REDUCED_DURATION_MS, easing = FastOutSlowInEasing)
    return when (s.expandStyle) {
        ExpandStyle.INSTANT -> snap()
        ExpandStyle.SOFT -> softExpansionSpec(s)
        ExpandStyle.HYPEROS -> tween(animDurationMs(s).coerceIn(160, 380), easing = ExpoOut)
        ExpandStyle.SPRING -> islandSpec(s, settle)
        ExpandStyle.FRUIT -> {
            val base = baseSpringFor(kind, isCorner)
            base.toSpec(
                speedScale = islandSpeedScale(s),
                dampingScale = islandElasticityScale(s),
                settle = settle || s.notch,
            )
        }
    }
}

data class IslandContentTiming(
    val enterResponse: Float,
    val exitResponse: Float,
    val enterBlurDp: Float,
    val exitBlurDp: Float,
    val sharpen: Float,
    val enterScale: Float,
    val exitScale: Float,
)

fun contentTimingFor(kind: IslandTransitionKind): IslandContentTiming = when (kind) {
    IslandTransitionKind.APPEAR -> IslandContentTiming(0.28f, 0.14f, 8f, 4.5f, 1.4f, 0.85f, 0.90f)
    IslandTransitionKind.EXPAND,
    IslandTransitionKind.PRESS_EXPAND,
    IslandTransitionKind.APPEAR_EXPAND, -> IslandContentTiming(0.30f, 0.16f, 8f, 5.5f, 1.5f, 0.82f, 0.92f)
    IslandTransitionKind.COLLAPSE -> IslandContentTiming(0.30f, 0.14f, 8f, 5.5f, 1.6f, 0.85f, 0.88f)
    IslandTransitionKind.DISMISS -> IslandContentTiming(0.22f, 0.18f, 6f, 6.0f, 1.3f, 0.82f, 0.82f)
    IslandTransitionKind.SWAP -> IslandContentTiming(0.32f, 0.15f, 8f, 5.5f, 1.5f, 0.85f, 0.88f)
    IslandTransitionKind.SPLIT,
    IslandTransitionKind.UNSPLIT -> IslandContentTiming(0.28f, 0.16f, 8f, 5.5f, 1.4f, 0.84f, 0.88f)
    IslandTransitionKind.RESIZE -> IslandContentTiming(0.28f, 0.15f, 7f, 5.0f, 1.3f, 0.88f, 0.90f)
}
