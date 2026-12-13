package com.akira.island.island

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader.TileMode
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.akira.island.core.GlassTilt
import com.akira.island.core.GlassOptics
import com.akira.island.core.glassBodyDensity
import kotlin.math.sqrt

internal val LocalGlassTilt = staticCompositionLocalOf<GlassTilt?> { null }

/** A translucent surface must not expose Android's rectangular shadow occluder. */
internal fun Modifier.outsideSurfaceShadow(shape: Shape, elevation: Dp): Modifier = composed {
    val shadowShader = remember {
        if (Build.VERSION.SDK_INT >= 33) try { OutsideShadowShader() } catch (_: IllegalArgumentException) { null }
        else null
    }
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val radius = elevation.toPx().coerceAtLeast(0f)
        val originAligned = when (outline) {
            is Outline.Rounded -> outline.roundRect.let {
                it.left == 0f && it.top == 0f && it.right == size.width && it.bottom == size.height
            }
            is Outline.Rectangle -> outline.rect.let {
                it.left == 0f && it.top == 0f && it.right == size.width && it.bottom == size.height
            }
            is Outline.Generic -> false
        }
        val path = when (outline) {
            is Outline.Generic -> outline.path
            is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
            is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
        }
        val alpha = floatArrayOf(0.012f, 0.030f, 0.062f, 0.105f)
        val strokes = Array(alpha.size) { Stroke(width = radius * 2f * (1f - it / alpha.size.toFloat())) }
        if (Build.VERSION.SDK_INT >= 33 && shadowShader != null && originAligned) {
            val yOff = radius * 0.25f
            shadowShader.configure(size, outline, radius, yOff)
            val padTop = radius * 0.75f
            val shadowTopLeft = Offset(-radius, -padTop)
            val shadowSize = Size(size.width + 2f * radius, size.height + radius + yOff + padTop)
            return@drawWithCache onDrawWithContent {
                if (radius > 0f && size.width > 0f && size.height > 0f) {
                    if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                        drawRect(shadowShader, topLeft = shadowTopLeft, size = shadowSize)
                    } else {
                        clipPath(path, clipOp = ClipOp.Difference) {
                            translate(top = yOff) {
                                for (i in strokes.indices) drawOutline(outline, Color.Black, alpha = alpha[i], style = strokes[i])
                            }
                        }
                    }
                }
                drawContent()
            }
        }
        onDrawWithContent {
            if (radius > 0f && size.width > 0f && size.height > 0f) {
                clipPath(path, clipOp = ClipOp.Difference) {
                    translate(top = radius * 0.25f) {
                        for (i in strokes.indices) drawOutline(outline, Color.Black, alpha = alpha[i], style = strokes[i])
                    }
                }
            }
            drawContent()
        }
    }
}

/**
 * Матовое стекло: полупрозрачная заливка с мягким матовым слоем и тонкой кромкой,
 * без бликов, линзы и реакции на наклон.
 */
fun Modifier.frostedSurface(
    shape: Shape,
    base: Color,
    opacity: Float,
): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = when (outline) {
        is Outline.Generic -> outline.path
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
    }
    val density = glassBodyDensity(opacity)
    val body = base.copy(alpha = base.alpha * density)
    val frost = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.08f * (1f - density * 0.45f)), Color.White.copy(alpha = 0.02f)),
    )
    val edge = Color.White.copy(alpha = 0.14f)
    val stroke = Stroke(width = 0.75.dp.toPx())
    onDrawWithContent {
        if (size.width > 0f && size.height > 0f) {
            clipPath(path) {
                drawRect(body)
                drawRect(frost)
                drawOutline(outline, edge, style = stroke)
            }
        }
        drawContent()
    }
}

/**
 * A tinted optical surface: quiet center, a convex rim and coherent two-axis lighting.
 * This does not sample other apps' windows. All light is behind the content; it never
 * blurs text or washes out controls. The path also clips circles and the camera notch.
 */
fun Modifier.glassSurface(
    shape: Shape,
    base: Color,
    opacity: Float,
    tilt: () -> GlassTilt = { GlassTilt.Zero },
    sheen: () -> Float = { -1f },
): Modifier = composed {
    // Keep compilation outside drawWithCache: resizing must never compile a shader per frame.
    val lens = remember {
        if (Build.VERSION.SDK_INT >= 33) try { GlassLensShader() } catch (_: IllegalArgumentException) { null }
        else null
    }
    drawWithCache {
        val w = size.width
        val h = size.height
        val optics = GlassOptics(w, h, 1.dp.toPx())
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = when (outline) {
            is Outline.Generic -> outline.path
            is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
            is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
        }
        val density = glassBodyDensity(opacity)
        if (Build.VERSION.SDK_INT >= 33 && lens != null && outline !is Outline.Generic) {
            lens.configure(size, outline, base, density, optics.lensWidth, optics.lip)
            val softwareBody = base.copy(alpha = base.alpha * density)
            val softwareEdge = Color.White.copy(alpha = 0.22f)
            val softwareStroke = Stroke(width = optics.lip)
            val originAligned = when (outline) {
                is Outline.Rounded -> outline.roundRect.let {
                    it.left == 0f && it.top == 0f && it.right == w && it.bottom == h
                }
                is Outline.Rectangle -> outline.rect.let {
                    it.left == 0f && it.top == 0f && it.right == w && it.bottom == h
                }
                is Outline.Generic -> false
            }
            return@drawWithCache onDrawWithContent {
                if (optics.valid) {
                    val direction = tilt()
                    optics.update(direction.x, direction.y, sheen())
                    if (drawContext.canvas.nativeCanvas.isHardwareAccelerated && originAligned) {
                        lens.update(optics)
                        drawRect(lens)
                    } else {
                        clipPath(path) {
                            if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                                lens.update(optics)
                                drawRect(lens)
                            } else {
                                // Bitmap/software canvases cannot draw RuntimeShader.
                                drawRect(softwareBody)
                                drawOutline(outline, softwareEdge, style = softwareStroke)
                            }
                        }
                    }
                }
                drawContent()
            }
        }
        val lightFill = base.luminance().coerceIn(0f, 1f)
        // Density controls the body, independently of the decorative reflections.
        val body = base.copy(alpha = base.alpha * density)
        val veil = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.045f - lightFill * 0.01f),
            0.42f to Color.White.copy(alpha = 0.005f),
            1f to Color.Black.copy(alpha = 0.08f + lightFill * 0.025f),
        )
        val edgeSoft = Stroke(width = optics.softRim)
        val edgeInner = Stroke(width = optics.innerRim)
        val edgeLip = Stroke(width = optics.lip)
        val darkEdge = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f + lightFill * 0.04f)))
        // Each native gradient and its transform are allocated once for this geometry/color.
        val rim = GlassGradient(LinearGradient(0f, 0f, 1f, 0f, intArrayOf(
            Color.White.copy(alpha = 0.78f - lightFill * 0.24f).toArgb(),
            Color.White.copy(alpha = 0.26f - lightFill * 0.06f).toArgb(),
            Color.White.copy(alpha = 0.035f - lightFill * 0.015f).toArgb(),
            Color.White.copy(alpha = 0.14f - lightFill * 0.04f).toArgb(),
            Color(0xFFE0EDFF).copy(alpha = 0.50f - lightFill * 0.16f).toArgb(),
        ), floatArrayOf(0f, 0.22f, 0.50f, 0.78f, 1f), TileMode.CLAMP))
        val reflection = GlassGradient(RadialGradient(0f, 0f, 1f,
            Color.White.copy(alpha = 0.045f).toArgb(), Color.Transparent.toArgb(), TileMode.CLAMP))
        val caustic = GlassGradient(RadialGradient(0f, 0f, 1f,
            Color(0xFFDCEAFF).copy(alpha = 0.24f).toArgb(), Color.Transparent.toArgb(), TileMode.CLAMP))
        val sweep = GlassGradient(LinearGradient(0f, 0f, 1f, 0f,
            intArrayOf(Color.Transparent.toArgb(), Color.White.copy(alpha = 0.26f).toArgb(), Color.Transparent.toArgb()),
            floatArrayOf(0f, 0.5f, 1f), TileMode.CLAMP))
        onDrawWithContent {
            if (!optics.valid) {
                drawContent()
                return@onDrawWithContent
            }
            val direction = tilt()
            optics.update(direction.x, direction.y, sheen())
            rim.linear(optics.rimX, optics.rimY, optics.rimDx, optics.rimDy)
            reflection.radial(optics.reflectionX, optics.reflectionY, optics.reflectionRadius)
            caustic.radial(optics.causticX, optics.causticY, optics.causticRadius)
            clipPath(path) {
                drawRect(body)
                drawRect(veil)
                drawRect(reflection)
                drawOutline(outline, darkEdge, style = edgeInner)
                drawOutline(outline, rim, alpha = 0.14f, style = edgeSoft)
                drawOutline(outline, rim, alpha = 0.32f, style = edgeInner)
                drawOutline(outline, rim, alpha = 0.90f, style = edgeLip)
                drawOutline(outline, caustic, style = edgeInner)
                if (optics.sheenStrength > 0f) {
                    sweep.linear(optics.sheenX, -h * 0.1f, optics.sheenDx, optics.sheenDy)
                    drawOutline(outline, sweep, alpha = optics.sheenStrength, style = edgeInner)
                }
            }
            drawContent()
        }
    }
}

/**
 * Original analytical light model, not a backdrop sampler. The real window remains visible
 * through premultiplied transparency. Rounded bevel normals bend the incident light;
 * Fresnel reflection and a focused opposite rim give depth without touching foreground.
 * Generic outlines retain the clipped Canvas material; API 26–32 use that path too.
 */
@RequiresApi(33)
internal class GlassLensShader : ShaderBrush() {
    private val lens = RuntimeShader(SOURCE)
    override fun createShader(size: Size): Shader = lens

    fun configure(size: Size, outline: Outline, base: Color, density: Float, bevel: Float, lip: Float) {
        lens.setFloatUniform("bounds", size.width, size.height)
        val r = (outline as? Outline.Rounded)?.roundRect
        lens.setFloatUniform("corners", r?.topLeftCornerRadius?.x ?: 0f, r?.topRightCornerRadius?.x ?: 0f,
            r?.bottomRightCornerRadius?.x ?: 0f, r?.bottomLeftCornerRadius?.x ?: 0f)
        lens.setFloatUniform("tint", base.red, base.green, base.blue, base.alpha * density)
        lens.setFloatUniform("bevel", bevel)
        lens.setFloatUniform("edgeWidth", lip)
        val alpha = base.alpha * density
        val reflection = 0.00610723f
        val bodyMul = alpha * (1f - reflection)
        lens.setFloatUniform(
            "interior",
            base.red * bodyMul + 0.00550f,
            base.green * bodyMul + 0.00574f,
            base.blue * bodyMul + 0.00592f,
            alpha + (1f - alpha) * reflection,
        )
    }

    fun update(optics: GlassOptics) {
        // Normalize once per draw, rather than for every pixel. 0.7619393 = 1/sqrt(1+0.85^2).
        val scale = 0.7619393f / sqrt(optics.rimDx * optics.rimDx + optics.rimDy * optics.rimDy)
        lens.setFloatUniform("lightVector", -optics.rimDx * scale, -optics.rimDy * scale, 0.64764845f)
        lens.setFloatUniform("sweep", optics.sheenX, optics.sheenDx, optics.sheenDy, optics.sheenStrength)
    }

    private companion object {
        // No background image, time uniform, loops, textures, or screen capture.
        const val SOURCE = """
            uniform float2 bounds;
            uniform float4 corners;
            uniform float4 tint;
            uniform float bevel;
            uniform float edgeWidth;
            uniform float3 lightVector;
            uniform float4 sweep;
            uniform float4 interior;
            half4 main(float2 xy) {
                float2 p = xy - bounds * 0.5;
                float radius = p.x < 0.0 ? (p.y < 0.0 ? corners.x : corners.w)
                                             : (p.y < 0.0 ? corners.y : corners.z);
                float2 q = abs(p) - bounds * 0.5 + radius;
                float2 corner = max(q, 0.0);
                float cornerLength = length(corner);
                float distance = cornerLength + min(max(q.x, q.y), 0.0) - radius;
                if (distance >= 0.5) return half4(0.0);
                half edgeMask = half(smoothstep(0.5, -0.5, distance));
                float depth = -distance;
                if (depth >= bevel && depth >= edgeWidth) return half4(interior);
                half2 edgeNormal = half2(cornerLength > 0.001 ? corner / cornerLength
                    : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0)));
                edgeNormal *= half2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
                half wall = half(1.0 - smoothstep(0.0, bevel, max(depth, 0.0)));
                half lip = half(1.0 - smoothstep(0.0, edgeWidth, max(depth, 0.0)));
                half slope = wall * half(0.97);
                half3 normal = half3(edgeNormal * slope, sqrt(max(half(1.0) - slope * slope, half(0.0))));
                half3 light = half3(lightVector);
                half facing = max(dot(normal, light), half(0.0));
                half grazing = half(1.0) - normal.z;
                half fresnel = half(0.025) + half(0.975) * grazing * grazing * grazing;
                // Snell's law for the light ray (air -> glass, refractive index 1.46).
                half3 bentLight = refract(-light, normal, half(0.68493));
                half focus = max(dot(edgeNormal, -light.xy), half(0.0));
                half inner = half(smoothstep(half(0.08), half(0.38), wall)) * (half(1.0) - half(smoothstep(half(0.55), half(0.96), wall)));
                half caustic = inner * focus * focus * (half(0.3) + half(0.7) * abs(bentLight.z));
                half specular = facing * facing; specular *= specular * specular;
                half streak = half(1.0 - smoothstep(0.0, 0.5,
                    abs((xy.x - sweep.x) / max(sweep.y, 1.0) + xy.y * sweep.z / max(sweep.y * sweep.y, 1.0))));
                half reflection = clamp(fresnel * (half(0.20) + specular * half(0.60))
                    + wall * specular * half(0.36) + caustic * half(0.34) + lip * (half(0.22) + specular * half(0.45))
                    + streak * wall * half(sweep.w) * half(0.24), half(0.0), half(0.86));
                half dispersion = wall * (half(1.0) - wall) * half(0.12);
                half3 shine = mix(half3(1.0, 0.98, 0.95), half3(0.72, 0.86, 1.0), focus);
                shine += half3(dispersion, half(0.0), -dispersion) * edgeNormal.x;
                half shadow = inner * (half(1.0) - focus) * half(0.045);
                half alpha = half(tint.a) + (half(1.0) - half(tint.a)) * reflection;
                half3 rgb = half3(tint.rgb) * half(tint.a) * (half(1.0) - reflection) * (half(1.0) - shadow)
                    + clamp(shine, half(0.0), half(1.0)) * reflection;
                return half4(rgb * edgeMask, alpha * edgeMask);
            }
        """
    }
}

@RequiresApi(33)
internal class OutsideShadowShader : ShaderBrush() {
    private val shadow = RuntimeShader(SOURCE)
    override fun createShader(size: Size): Shader = shadow

    fun configure(size: Size, outline: Outline, radius: Float, yOffset: Float) {
        shadow.setFloatUniform("bounds", size.width, size.height)
        val maxR = minOf(size.width, size.height) * 0.5f
        val r = (outline as? Outline.Rounded)?.roundRect
        shadow.setFloatUniform(
            "corners",
            (r?.topLeftCornerRadius?.x ?: 0f).coerceIn(0f, maxR),
            (r?.topRightCornerRadius?.x ?: 0f).coerceIn(0f, maxR),
            (r?.bottomRightCornerRadius?.x ?: 0f).coerceIn(0f, maxR),
            (r?.bottomLeftCornerRadius?.x ?: 0f).coerceIn(0f, maxR),
        )
        shadow.setFloatUniform("radius", radius)
        shadow.setFloatUniform("yOffset", yOffset)
    }

    private companion object {
        const val SOURCE = """
            uniform float2 bounds;
            uniform float4 corners;
            uniform float radius;
            uniform float yOffset;
            float roundedSdf(float2 pt) {
                float2 p = pt - bounds * 0.5;
                float r = p.x < 0.0 ? (p.y < 0.0 ? corners.x : corners.w)
                                    : (p.y < 0.0 ? corners.y : corners.z);
                float2 q = abs(p) - bounds * 0.5 + r;
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
            }
            half4 main(float2 xy) {
                float dOrig = roundedSdf(xy);
                if (dOrig <= 0.0) return half4(0.0);
                float dShift = roundedSdf(float2(xy.x, xy.y - yOffset));
                if (dShift >= radius) return half4(0.0);
                half t = half(1.0 - clamp(max(dShift, 0.0) / max(radius, 0.001), 0.0, 1.0));
                half a = half(0.205) * t * t * t * half(smoothstep(0.0, 1.0, dOrig));
                return half4(0.0, 0.0, 0.0, a);
            }
        """
    }
}

/** Compose can cache the brush while the native shader reuses one local transform. */
private class GlassGradient(private val shader: Shader) : ShaderBrush() {
    private val transform = Matrix()
    private val values = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    override fun createShader(size: Size): Shader = shader

    fun linear(x: Float, y: Float, dx: Float, dy: Float) {
        values[0] = dx; values[1] = -dy; values[2] = x
        values[3] = dy; values[4] = dx; values[5] = y
        transform.setValues(values)
        shader.setLocalMatrix(transform)
    }

    fun radial(x: Float, y: Float, radius: Float) {
        transform.setScale(radius, radius)
        transform.postTranslate(x, y)
        shader.setLocalMatrix(transform)
    }
}
