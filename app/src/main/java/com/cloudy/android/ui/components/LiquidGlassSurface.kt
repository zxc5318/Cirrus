package com.cloudy.android.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.cloudy.android.model.GlassStyle
import kotlin.math.min
import kotlin.math.ceil
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize

/**
 * Pixel-level Android port of desktop Cloudy's liquid glass optics (`internal/app/ui_barglass.go`):
 * - Rounded-rect inward SDF & outward normal (`edge`)
 * - Circular Snell's-law bezel lens (`lens`, n = 1.5) with chromatic R/B dispersion (`Spread = 0.05`)
 * - Adaptive dark/light tone mapping (`barGlassDarkLight = 0.34`, `RimWide = 1.1dp`)
 * - 4-layer optical lighting from top-left: directional lit rim, inner hairline ring,
 *   soft inner bevel glow, diagonal slab sheen (`0.16` bar / `0.24` pane), and bottom shade.
 */
@Composable
fun LiquidGlassSurface(
    glassStyle: GlassStyle = LocalCloudyGlass.current.style,
    opacity: Float = LocalCloudyGlass.current.opacity,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    tintColor: Color = Color.Unspecified,
    cornerRadius: Dp = 22.dp,
    isBar: Boolean = false,
    lightweight: Boolean = false,
    glRefract: Boolean = isBar,
    content: @Composable () -> Unit,
) {
    val tint = if (tintColor == Color.Unspecified) MaterialTheme.colorScheme.surface else tintColor
    val alpha = if (opacity.isFinite()) opacity.coerceIn(0f, 1f) else 0.72f
    val liquid = glassStyle == GlassStyle.LIQUID
    val solid = glassStyle == GlassStyle.SOLID
    val light = tint.luminance() > .5f
    val effectiveCornerDp = if (shape == CircleShape) 999f else cornerRadius.value

    val backdrop = LocalGlassBackdrop.current
    val view = LocalView.current
    val screenLocation = remember { IntArray(2) }
    val palette = LocalCoverPalette.current
    val sceneHint = remember(palette) {
        val colors = palette.swatches.ifEmpty { listOf(palette.primary, palette.secondary, palette.tertiary) }.map { Color(it) }
        val luminances = colors.map { it.luminance() }
        floatArrayOf(luminances.average().toFloat(), (luminances.maxOrNull() ?: 0f) - (luminances.minOrNull() ?: 0f),
            colors.map { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) }.average().toFloat(), 1f)
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val useRefract = !solid && Build.VERSION.SDK_INT >= 33 && backdrop != null
    val useGlRefract = !solid && !lightweight && glRefract && Build.VERSION.SDK_INT in 26..32 && backdrop != null
    val useApi31Blur = !solid && !useGlRefract && Build.VERSION.SDK_INT in 31..32 && backdrop != null
    val rim = remember(light, liquid) { Brush.linearGradient(
        0f to Color.White.copy(alpha = when {
            light && liquid -> .94f
            light -> .78f
            liquid -> .46f
            else -> .28f
        }),
        .45f to Color.White.copy(alpha = if (light) .34f else .10f),
        1f to if (light) Color.Black.copy(alpha = .08f) else Color.White.copy(alpha = if (liquid) .20f else .12f),
    ) }
    Box(modifier.then(
        if (useRefract || useGlRefract || useApi31Blur) Modifier.onGloballyPositioned {
            view.getLocationOnScreen(screenLocation)
            origin = it.positionInRoot() + Offset(screenLocation[0].toFloat(), screenLocation[1].toFloat())
        } else Modifier
    ).graphicsLayer {
        this.shape = shape
        clip = true
        // Never cast shadowElevation on a translucent layer: HWUI renders the opaque shadow
        // behind the clip and it bleeds through as muddy gray on Android 12 & 13+.
        shadowElevation = if (solid) 2.dp.toPx() else 0f
    }) {
        if (useRefract) {
            RefractedBackdrop(backdrop!!, { origin }, tint, alpha, effectiveCornerDp, liquid, isBar, sceneHint, Modifier.matchParentSize())
        } else if (useGlRefract) {
            GlRefractedBackdrop(backdrop!!, { origin }, tint, alpha, effectiveCornerDp, liquid, isBar, sceneHint, Modifier.matchParentSize())
        } else if (useApi31Blur) {
            BlurredBackdropApi31(backdrop!!, { origin }, tint, alpha, liquid, isBar, Modifier.matchParentSize())
        } else {
            // Lightweight & fallback optical glass: matches global LIQUID / FROSTED / SOLID with zero offscreen RenderEffect cost.
            val fillAlpha = when {
                solid -> if (light) .96f else .88f
                lightweight && liquid -> if (light) (.54f + .24f * alpha) else (.16f + .26f * alpha)
                lightweight -> if (light) (.68f + .22f * alpha) else (.28f + .32f * alpha)
                liquid -> if (light) (.66f + .28f * alpha) else (.22f + .64f * alpha)
                else -> if (light) (.76f + .20f * alpha) else (.48f + .44f * alpha)
            }
            Box(Modifier.matchParentSize().background(tint.copy(alpha = fillAlpha.coerceIn(0f, 1f))))
        }
        Box(Modifier.then(if (solid) Modifier else Modifier.drawWithCache {
            val sheen = Brush.linearGradient(
                0f to Color.White.copy(alpha = when {
                    light && liquid -> .32f
                    light -> .20f
                    liquid -> .14f
                    else -> .07f
                }),
                .52f to Color.Transparent,
                1f to Color.Black.copy(alpha = if (light) .03f else .08f),
            )
            onDrawBehind { drawRect(sheen) }
        })) { content() }
        if (!solid && !useRefract && !useGlRefract) Box(Modifier.matchParentSize().border(if (liquid) .85.dp else .7.dp, rim, shape))
    }
}

/** Clear-center liquid glass with subtle lens magnification & specular rim for Android 12 (API 31–32). */
@androidx.annotation.RequiresApi(31)
@Composable
private fun BlurredBackdropApi31(
    source: GlassBackdrop, origin: () -> Offset, tint: Color, opacity: Float,
    liquid: Boolean, isBar: Boolean, modifier: Modifier,
) {
    val crop = rememberGraphicsLayer()
    val lensCrop = rememberGraphicsLayer()
    val light = tint.luminance() > .5f
    Box(modifier.drawWithCache {
        val pad = ceil(28.dp.toPx()).toInt()
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val clear = (1f - opacity).coerceIn(0f, 1f)
        // Desktop ui_barglass.go: liquid glass barely blurs in the flat middle so covers show through vividly.
        val centerBlurPx = (if (liquid) (if (isBar) 2.2f else 5.5f) * (0.45f + 0.55f * (1f - clear)) else 20f).dp.toPx().coerceAtLeast(1f)
        crop.renderEffect = android.graphics.RenderEffect
            .createBlurEffect(centerBlurPx, centerBlurPx, android.graphics.Shader.TileMode.CLAMP)
            .asComposeRenderEffect()
        if (liquid) {
            val edgeBlur = (if (isBar) 1.4f else 3.0f).dp.toPx().coerceAtLeast(1f)
            lensCrop.renderEffect = android.graphics.RenderEffect
                .createBlurEffect(edgeBlur, edgeBlur, android.graphics.Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        }
        val cropSize = IntSize(ceil(w).toInt() + pad * 2, ceil(h).toInt() + pad * 2)
        val veil = tint.copy(alpha = when {
            liquid && isBar && light -> (.18f + .26f * opacity).coerceIn(.16f, .44f)
            liquid && isBar -> (.18f + .30f * opacity).coerceIn(.16f, .48f)
            liquid && light -> (.44f + .36f * opacity).coerceIn(.36f, .80f)
            liquid -> (.26f + .44f * opacity).coerceIn(.22f, .72f)
            light -> (.62f + .30f * opacity).coerceIn(.55f, .92f)
            else -> (.46f + .40f * opacity).coerceIn(.40f, .88f)
        })
        val slabSheen = Brush.radialGradient(
            listOf(Color.White.copy(alpha = if (light) (if (isBar) .28f else .32f) else .11f), Color.Transparent),
            center = Offset(w * .14f, h * .05f),
            radius = maxOf(w, h) * .68f,
        )
        val bottomShade = Brush.verticalGradient(
            0f to Color.Transparent,
            .78f to Color.Transparent,
            1f to Color.Black.copy(alpha = if (light) .06f else .14f),
        )
        onDrawBehind {
            source.revision
            val offset = origin() - source.origin
            crop.record(size = cropSize) {
                translate(pad - offset.x, pad - offset.y) { drawLayer(source.layer) }
            }
            if (liquid && isBar) {
                // Slightly magnified background pass simulates thick curved-lens optical pull.
                lensCrop.record(size = cropSize) {
                    translate(pad - offset.x, pad - offset.y) { drawLayer(source.layer) }
                }
                scale(1.045f, 1.09f, pivot = Offset(w / 2f, h / 2f)) {
                    translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(lensCrop) }
                }
                drawRect(veil)
                drawRect(slabSheen)
                drawRect(bottomShade)
            } else {
                translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(crop) }
                drawRect(veil)
                if (liquid) {
                    drawRect(slabSheen)
                    drawRect(bottomShade)
                }
            }
        }
    })
}

/** A padded GPU crop retains pixels beyond the capsule for the curved lens to sample. */
@androidx.annotation.RequiresApi(33)
@Composable
private fun RefractedBackdrop(
    source: GlassBackdrop, origin: () -> Offset, tint: Color, opacity: Float,
    cornerDp: Float, liquid: Boolean, isBar: Boolean, sceneHint: FloatArray, modifier: Modifier,
) {
    val crop = rememberGraphicsLayer()
    val shader = remember { RuntimeShader(BAR_GLASS_SOURCE) }
    Box(modifier.drawWithCache {
        val pad = ceil(76.dp.toPx()).toInt()
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val clear = (1f - opacity).coerceIn(0f, 1f)
        val dark = tint.luminance() <= .5f
        shader.setFloatUniform("Resolution", w, h)
        // A scene summary is invariant across fragments. Taking sixty texture samples per
        // fragment for that summary made full-size panes prohibitively expensive.
        shader.setFloatUniform("Scene", sceneHint[0], sceneHint[1], sceneHint[2], sceneHint[3])
        shader.setFloatUniform("Padding", pad.toFloat())
        shader.setFloatUniform("Corner", min(cornerDp.dp.toPx(), min(w, h) * .5f))
        shader.setFloatUniform("Bend", if (liquid) (if (isBar) 72.dp else 144.dp).toPx() else 0f)
        shader.setFloatUniform("Sheen", if (isBar) .16f else .24f)
        shader.setFloatUniform("Bezel", .66f)
        shader.setFloatUniform("Spread", .05f)
        shader.setFloatUniform("Density", density)
        shader.setFloatUniform("Light", if (dark) .34f else 1f)
        shader.setFloatUniform("InkLum", if (dark) .95f else .12f)
        shader.setFloatUniform("Ink", if (dark) .05f else .97f, if (dark) .05f else .97f, if (dark) .06f else .98f, .85f)
        if (dark) {
            val high = .32f + .48f * clear
            shader.setFloatUniform("ToneThin", .03f, min(high * 1.1f, 1f), 1.5f, 2.4f)
            shader.setFloatUniform("ToneDense", .03f, high * .8f, 1.5f, 2.4f)
        } else {
            val low = .62f - .4f * clear
            shader.setFloatUniform("ToneThin", low * .5f, 1f, 1.2f, 1.9f)
            shader.setFloatUniform("ToneDense", min(low * 1.15f, .8f), 1f, 1.2f, 1.9f)
        }
        // Effects snapshot uniforms. Rebuild only for size/material changes, never each frame.
        val blur = (if (liquid) maxOf(.1f, 2.8f * (1f - clear) * (1f - clear)) else 18f).dp.toPx()
        val input = android.graphics.RenderEffect.createBlurEffect(blur, blur, android.graphics.Shader.TileMode.CLAMP)
        crop.renderEffect = android.graphics.RenderEffect.createChainEffect(
            android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "barGlassSource"), input,
        ).asComposeRenderEffect()
        val cropSize = IntSize(ceil(w).toInt() + pad * 2, ceil(h).toInt() + pad * 2)
        onDrawBehind {
            source.revision // Invalidate when page content, images or scrolling change.
            val offset = origin() - source.origin
            crop.record(size = cropSize) {
                translate(pad - offset.x, pad - offset.y) { drawLayer(source.layer) }
            }
            translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(crop) }
        }
    })
}

private const val GLASS_SDF_HELPER = """
// edge returns (outward normal.x, outward normal.y, inward distance t) of a rounded rect.
float3 glassEdge(float2 pos, float2 halfSize, float corner) {
    float2 q = pos - halfSize;
    float r = min(corner, min(halfSize.x, halfSize.y));
    float2 a = abs(q) - (halfSize - float2(r));
    float2 m = max(a, float2(0.0));
    float ml = length(m);
    float inside = r - ml - min(max(a.x, a.y), 0.0);
    float2 n = float2(0.0);
    if (ml > 0.0001) {
        n = sign(q) * m / ml;
    } else if (a.x > a.y) {
        n.x = sign(q.x);
    } else {
        n.y = sign(q.y);
    }
    return float3(n, max(inside, 0.0));
}

// lens returns Snell's-law refraction displacement (n = 1.5) over a circular bezel profile.
float glassLens(float x) {
    float u = clamp(1.0 - x, 0.0, 1.0);
    float v = sqrt(max(1.0 - u * u, 0.0001));
    float invN = 1.0 / sqrt(u * u + v * v);
    float s = u * invN;
    float c = v * invN;
    float st = s / 1.5;
    float ct = sqrt(max(1.0 - st * st, 0.0001));
    return (s * ct - c * st) / (c * ct + s * st) / 1.118034;
}
"""

// ui_barglass.go: tone/scene/lens/refraction and four layers of slab lighting.
private const val BAR_GLASS_SOURCE = """
uniform shader barGlassSource;
uniform float2 Resolution;
uniform float4 Scene;
uniform float Padding;
uniform float Corner;
uniform float Bend;
uniform float Bezel;
uniform float Spread;
uniform float Density;
uniform float Light;
uniform float Sheen;
uniform float InkLum;
uniform float4 Ink;
uniform float4 ToneThin;
uniform float4 ToneDense;
""" + GLASS_SDF_HELPER + """
float4 backdropSample(float2 pos) { return barGlassSource.eval(pos + float2(Padding)); }
float3 tone(float3 c, float4 t) {
    float l = dot(c, float3(0.2126, 0.7152, 0.0722));
    float v = t.x + (t.y-t.x)*(1.0-pow(max(1.0-l, 0.0), t.z));
    float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    float k = (t.y-t.x)*t.w*max(1.0-0.75*chroma, 0.45);
    return clamp(float3(v)+(c-float3(l))*k, 0.0, 1.0);
}
half4 main(float2 coord) {
    float2 pos=coord-float2(Padding);
    float2 halfSize=Resolution*0.5;
    float3 e=glassEdge(pos,halfSize,Corner);
    float2 n=e.xy;
    float t=e.z;
    float bezel=min(halfSize.x,halfSize.y)*Bezel;
    float2 bend=float2(0.0);
    if(t<bezel) bend=n*Bend*glassLens(t/bezel);
    float4 sc=Scene;
    float density=mix(1.0,clamp(0.55*(1.0-abs(sc.x-InkLum))+0.7*sc.y+0.3*sc.z,0.0,1.0),sc.w);
    float4 tn=mix(ToneThin,ToneDense,density);
    float4 r=backdropSample(pos-bend*(1.0+Spread));
    float4 g=backdropSample(pos-bend);
    float4 b=backdropSample(pos-bend*(1.0-Spread));
    float3 c=tone(float3(r.r,g.g,b.b),tn);
    float width=Resolution.x;
    float side=max(width*0.5-220.0*Density,130.0*Density);
    float under=max(1.0-smoothstep(side*0.72,side*1.02,pos.x),0.7*smoothstep(width-side*0.6,width-side*0.35,pos.x));
    c=mix(c,Ink.rgb,min(Ink.a*under*mix(0.6,1.1,density),0.95));
    float tl=clamp(max(-n.x,0.0)+max(-n.y,0.0),0.0,1.0);
    float br=clamp(max(n.x,0.0)+max(n.y,0.0),0.0,1.0);
    float x=t/(1.1*Density);
    float band=exp(-x*x);
    float ring=exp(-4.0*t*t/(Density*Density));
    float glow=exp(-t/min(7.0*Density,min(halfSize.x,halfSize.y)*0.3));
    float sheen=1.0-smoothstep(0.0,0.55,length(pos/Resolution)*0.70710678);
    c=mix(c,float3(1.0),clamp(Light*(0.95*tl+0.55*br)*band,0.0,1.0));
    c=mix(c,float3(1.0),Light*0.3*ring);
    c=mix(c,float3(1.0),clamp(Light*(0.14*tl*glow+Sheen*sheen),0.0,1.0));
    c=mix(c,float3(0.0),Light*0.07*max(n.y,0.0)*glow);
    return half4(c,1.0);
}
"""

/** Rotation is consumed by graphics layers and resumes from the paused angle. */
@Composable
internal fun rememberDiscRotation(playing: Boolean): MutableFloatState {
    val angle = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(playing, lifecycle) {
        if (playing) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var previous = withFrameNanos { it }
            while (true) withFrameNanos { now ->
                angle.floatValue = (angle.floatValue + (now - previous) * (360f / 18_000_000_000f)) % 360f
                previous = now
            }
        }
    }
    return angle
}
