package com.cloudy.android.ui.components

import android.graphics.PorterDuff
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil
import kotlin.math.min

private const val TAG = "CloudyGlLiquidGlass"

private data class GlGlassUniforms(
    val width: Float,
    val height: Float,
    val cropWidth: Int,
    val cropHeight: Int,
    val padding: Float,
    val corner: Float,
    val bend: Float,
    val sheen: Float,
    val bezel: Float,
    val spread: Float,
    val density: Float,
    val light: Float,
    val inkLum: Float,
    val inkR: Float,
    val inkG: Float,
    val inkB: Float,
    val inkA: Float,
    val toneThinX: Float,
    val toneThinY: Float,
    val toneThinZ: Float,
    val toneThinW: Float,
    val toneDenseX: Float,
    val toneDenseY: Float,
    val toneDenseZ: Float,
    val toneDenseW: Float,
    val scene0: Float,
    val scene1: Float,
    val scene2: Float,
    val scene3: Float,
    val blurPx: Float,
)

private const val QUAD_VERTEX_GLSL = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

// Pass 1: Sample SurfaceTexture (OES) with transform matrix and apply horizontal Gaussian blur.
private const val BLUR_OES_H_GLSL = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform samplerExternalOES uSource;
uniform mat4 uTexMatrix;
uniform vec2 uTexelStep;
uniform float uBlurRadius;

vec4 sampleOes(vec2 uv) {
    vec2 clamped = clamp(uv, vec2(0.0), vec2(1.0));
    vec2 t = (uTexMatrix * vec4(clamped, 0.0, 1.0)).xy;
    return texture(uSource, t);
}

void main() {
    if (uBlurRadius <= 0.55) {
        fragColor = sampleOes(vUv);
        return;
    }
    // 9-tap separable Gaussian kernel (sigma ~= radius / 2.2)
    float s = max(uBlurRadius / 4.0, 0.25);
    vec2 step1 = uTexelStep * (1.0 * s);
    vec2 step2 = uTexelStep * (2.0 * s);
    vec2 step3 = uTexelStep * (3.0 * s);
    vec2 step4 = uTexelStep * (4.0 * s);
    vec4 acc = sampleOes(vUv) * 0.22702703;
    acc += (sampleOes(vUv + step1) + sampleOes(vUv - step1)) * 0.19459459;
    acc += (sampleOes(vUv + step2) + sampleOes(vUv - step2)) * 0.12162162;
    acc += (sampleOes(vUv + step3) + sampleOes(vUv - step3)) * 0.05405405;
    acc += (sampleOes(vUv + step4) + sampleOes(vUv - step4)) * 0.01621622;
    fragColor = acc;
}
"""

// Pass 2: Vertical Gaussian blur on 2D FBO texture.
private const val BLUR_2D_V_GLSL = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uSource;
uniform vec2 uTexelStep;
uniform float uBlurRadius;

void main() {
    if (uBlurRadius <= 0.55) {
        fragColor = texture(uSource, vUv);
        return;
    }
    float s = max(uBlurRadius / 4.0, 0.25);
    vec2 step1 = uTexelStep * (1.0 * s);
    vec2 step2 = uTexelStep * (2.0 * s);
    vec2 step3 = uTexelStep * (3.0 * s);
    vec2 step4 = uTexelStep * (4.0 * s);
    vec4 acc = texture(uSource, vUv) * 0.22702703;
    acc += (texture(uSource, clamp(vUv + step1, 0.0, 1.0)) + texture(uSource, clamp(vUv - step1, 0.0, 1.0))) * 0.19459459;
    acc += (texture(uSource, clamp(vUv + step2, 0.0, 1.0)) + texture(uSource, clamp(vUv - step2, 0.0, 1.0))) * 0.12162162;
    acc += (texture(uSource, clamp(vUv + step3, 0.0, 1.0)) + texture(uSource, clamp(vUv - step3, 0.0, 1.0))) * 0.05405405;
    acc += (texture(uSource, clamp(vUv + step4, 0.0, 1.0)) + texture(uSource, clamp(vUv - step4, 0.0, 1.0))) * 0.01621622;
    fragColor = acc;
}
"""

// Pass 3: Exact 1:1 GLSL ES 3.00 port of BAR_GLASS_SOURCE (Snell's-law bezel lens, RGB dispersion, tone mapping, 4-layer slab lighting).
private const val BAR_GLASS_GLSL = """#version 300 es
precision highp float;
out vec4 fragColor;

uniform sampler2D barGlassSource;
uniform vec2 Resolution;
uniform vec2 CropSize;
uniform vec4 Scene;
uniform float Padding;
uniform float Corner;
uniform float Bend;
uniform float Bezel;
uniform float Spread;
uniform float Density;
uniform float Light;
uniform float Sheen;
uniform float InkLum;
uniform vec4 Ink;
uniform vec4 ToneThin;
uniform vec4 ToneDense;

vec3 glassEdge(vec2 pos, vec2 halfSize, float corner) {
    vec2 q = pos - halfSize;
    float r = min(corner, min(halfSize.x, halfSize.y));
    vec2 a = abs(q) - (halfSize - vec2(r));
    vec2 m = max(a, vec2(0.0));
    float ml = length(m);
    float inside = r - ml - min(max(a.x, a.y), 0.0);
    vec2 n = vec2(0.0);
    if (ml > 0.0001) {
        n = sign(q) * m / ml;
    } else if (a.x > a.y) {
        n.x = sign(q.x);
    } else {
        n.y = sign(q.y);
    }
    return vec3(n, max(inside, 0.0));
}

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

vec4 backdropSample(vec2 pos) {
    vec2 cropPos = pos + vec2(Padding);
    vec2 uv = vec2(cropPos.x / CropSize.x, 1.0 - cropPos.y / CropSize.y);
    return texture(barGlassSource, clamp(uv, vec2(0.0), vec2(1.0)));
}

vec3 tone(vec3 c, vec4 t) {
    float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float v = t.x + (t.y - t.x) * (1.0 - pow(max(1.0 - l, 0.0), t.z));
    float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
    float k = (t.y - t.x) * t.w * max(1.0 - 0.75 * chroma, 0.45);
    return clamp(vec3(v) + (c - vec3(l)) * k, 0.0, 1.0);
}

void main() {
    vec2 pos = vec2(gl_FragCoord.x, Resolution.y - gl_FragCoord.y);
    vec2 halfSize = Resolution * 0.5;
    vec3 e = glassEdge(pos, halfSize, Corner);
    vec2 n = e.xy;
    float t = e.z;
    float bezel = min(halfSize.x, halfSize.y) * Bezel;
    vec2 bend = vec2(0.0);
    if (t < bezel) bend = n * Bend * glassLens(t / bezel);
    vec4 sc = Scene;
    float density = mix(1.0, clamp(0.55 * (1.0 - abs(sc.x - InkLum)) + 0.7 * sc.y + 0.3 * sc.z, 0.0, 1.0), sc.w);
    vec4 tn = mix(ToneThin, ToneDense, density);
    vec4 r = backdropSample(pos - bend * (1.0 + Spread));
    vec4 g = backdropSample(pos - bend);
    vec4 b = backdropSample(pos - bend * (1.0 - Spread));
    vec3 c = tone(vec3(r.r, g.g, b.b), tn);
    float width = Resolution.x;
    float side = max(width * 0.5 - 220.0 * Density, 130.0 * Density);
    float under = max(1.0 - smoothstep(side * 0.72, side * 1.02, pos.x), 0.7 * smoothstep(width - side * 0.6, width - side * 0.35, pos.x));
    c = mix(c, Ink.rgb, min(Ink.a * under * mix(0.6, 1.1, density), 0.95));
    float tl = clamp(max(-n.x, 0.0) + max(-n.y, 0.0), 0.0, 1.0);
    float br = clamp(max(n.x, 0.0) + max(n.y, 0.0), 0.0, 1.0);
    float x = t / (1.1 * Density);
    float band = exp(-x * x);
    float ring = exp(-4.0 * t * t / (Density * Density));
    float glow = exp(-t / min(7.0 * Density, min(halfSize.x, halfSize.y) * 0.3));
    float sheen = 1.0 - smoothstep(0.0, 0.55, length(pos / Resolution) * 0.70710678);
    c = mix(c, vec3(1.0), clamp(Light * (0.95 * tl + 0.55 * br) * band, 0.0, 1.0));
    c = mix(c, vec3(1.0), Light * 0.3 * ring);
    c = mix(c, vec3(1.0), clamp(Light * (0.14 * tl * glow + Sheen * sheen), 0.0, 1.0));
    c = mix(c, vec3(0.0), Light * 0.07 * max(n.y, 0.0) * glow);
    fragColor = vec4(c, 1.0);
}
"""

/**
 * Hardware OpenGL ES 3.0 liquid glass refraction renderer for Android 8–12 (API 26–32).
 * Captures the padded region of Compose's [GlassBackdrop] directly on GPU via Surface.lockHardwareCanvas()
 * into a SurfaceTexture (zero CPU Bitmap readback), applies separable Gaussian blur, and runs the exact
 * same Snell's-law bezel lens refraction, RGB dispersion, tone mapping, and 4-layer slab lighting as API 33+.
 */
@Composable
internal fun GlRefractedBackdrop(
    source: GlassBackdrop,
    origin: () -> Offset,
    tint: Color,
    opacity: Float,
    cornerDp: Float,
    liquid: Boolean,
    isBar: Boolean,
    sceneHint: FloatArray,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    var widgetSize by remember { mutableStateOf(IntSize.Zero) }
    var captureReadyTick by remember { mutableIntStateOf(0) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val renderer = remember {
        GlLiquidGlassRenderer(
            onCaptureReady = { mainHandler.post { captureReadyTick++ } },
        )
    }
    DisposableEffect(renderer) {
        onDispose { renderer.release() }
    }

    val uniforms = remember(widgetSize, tint, opacity, cornerDp, liquid, isBar, sceneHint, density) {
        if (widgetSize.width <= 0 || widgetSize.height <= 0) return@remember null
        val w = widgetSize.width.toFloat()
        val h = widgetSize.height.toFloat()
        val pad = ceil(76f * density.density).toInt()
        val clear = (1f - opacity).coerceIn(0f, 1f)
        val dark = tint.luminance() <= .5f
        val toneThin = if (dark) {
            val high = .32f + .48f * clear
            floatArrayOf(.03f, min(high * 1.1f, 1f), 1.5f, 2.4f)
        } else {
            val low = .62f - .4f * clear
            floatArrayOf(low * .5f, 1f, 1.2f, 1.9f)
        }
        val toneDense = if (dark) {
            val high = .32f + .48f * clear
            floatArrayOf(.03f, high * .8f, 1.5f, 2.4f)
        } else {
            val low = .62f - .4f * clear
            floatArrayOf(min(low * 1.15f, .8f), 1f, 1.2f, 1.9f)
        }
        val blurPx = (if (liquid) maxOf(.1f, 2.8f * (1f - clear) * (1f - clear)) else 18f) * density.density
        GlGlassUniforms(
            width = w,
            height = h,
            cropWidth = widgetSize.width + pad * 2,
            cropHeight = widgetSize.height + pad * 2,
            padding = pad.toFloat(),
            corner = min(cornerDp * density.density, min(w, h) * .5f),
            bend = if (liquid) (if (isBar) 72f else 144f) * density.density else 0f,
            sheen = if (isBar) .16f else .24f,
            bezel = .66f,
            spread = .05f,
            density = density.density,
            light = if (dark) .34f else 1f,
            inkLum = if (dark) .95f else .12f,
            inkR = if (dark) .05f else .97f,
            inkG = if (dark) .05f else .97f,
            inkB = if (dark) .06f else .98f,
            inkA = .85f,
            toneThinX = toneThin[0], toneThinY = toneThin[1], toneThinZ = toneThin[2], toneThinW = toneThin[3],
            toneDenseX = toneDense[0], toneDenseY = toneDense[1], toneDenseZ = toneDense[2], toneDenseW = toneDense[3],
            scene0 = sceneHint[0], scene1 = sceneHint[1], scene2 = sceneHint[2], scene3 = sceneHint[3],
            blurPx = blurPx,
        )
    }

    LaunchedEffect(uniforms) {
        if (uniforms != null) {
            renderer.updateUniforms(uniforms)
        }
    }

    val canvasDrawScope = remember { CanvasDrawScope() }
    val lastCaptured = remember { longArrayOf(Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE) }

    Box(
        modifier
            .onSizeChanged { widgetSize = it }
            .drawWithContent {
                // Subscribe to page updates and capture surface readiness so we upload fresh frames to GPU.
                val rev = source.revision
                val readyTick = captureReadyTick
                val u = uniforms
                if (u != null && u.cropWidth > 0 && u.cropHeight > 0) {
                    val offset = origin() - source.origin
                    val oxBits = offset.x.toBits().toLong()
                    val oyBits = offset.y.toBits().toLong()
                    val stateHash = (rev.toLong() shl 32) xor readyTick.toLong()
                    if (lastCaptured[0] != stateHash || lastCaptured[1] != oxBits || lastCaptured[2] != oyBits) {
                        val uploaded = renderer.captureBackdrop(u.cropWidth, u.cropHeight) { hwCanvas ->
                            hwCanvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                            canvasDrawScope.draw(
                                density = density,
                                layoutDirection = layoutDirection,
                                canvas = Canvas(hwCanvas),
                                size = Size(u.cropWidth.toFloat(), u.cropHeight.toFloat()),
                            ) {
                                translate(u.padding - offset.x, u.padding - offset.y) {
                                    drawLayer(source.layer)
                                }
                            }
                        }
                        if (uploaded) {
                            lastCaptured[0] = stateHash
                            lastCaptured[1] = oxBits
                            lastCaptured[2] = oyBits
                        }
                    }
                }
                drawContent()
            },
    ) {
        AndroidView(
            modifier = Modifier.matchParentSize(),
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = false
                    surfaceTextureListener = renderer
                }
            },
        )
    }
}

private class GlLiquidGlassRenderer(
    private val onCaptureReady: () -> Unit,
) : TextureView.SurfaceTextureListener {

    private val thread = HandlerThread("CloudyGlLiquidGlass").apply { start() }
    private val handler = Handler(thread.looper)
    private val released = AtomicBoolean(false)
    private val uniformsRef = AtomicReference<GlGlassUniforms?>(null)
    private val renderPending = AtomicBoolean(false)
    private val hasNewSourceFrame = AtomicBoolean(false)

    private val captureLock = Any()
    private var captureSurfaceTexture: SurfaceTexture? = null
    private var captureSurface: Surface? = null
    private var captureW = 0
    private var captureH = 0
    private var sourceFrameUploaded = false

    // EGL / GL state (GL thread only)
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var eglConfig: EGLConfig? = null
    private var viewW = 0
    private var viewH = 0

    private var quadVbo = 0
    private var oesTex = 0
    private var fboA = 0
    private var texA = 0
    private var fboB = 0
    private var texB = 0
    private var fboW = 0
    private var fboH = 0

    private var progBlurH = 0
    private var progBlurV = 0
    private var progGlass = 0

    // Uniform locations
    private var hLocSource = -1
    private var hLocTexMatrix = -1
    private var hLocTexelStep = -1
    private var hLocBlurRadius = -1

    private var vLocSource = -1
    private var vLocTexelStep = -1
    private var vLocBlurRadius = -1

    private var gLocSource = -1
    private var gLocResolution = -1
    private var gLocCropSize = -1
    private var gLocScene = -1
    private var gLocPadding = -1
    private var gLocCorner = -1
    private var gLocBend = -1
    private var gLocBezel = -1
    private var gLocSpread = -1
    private var gLocDensity = -1
    private var gLocLight = -1
    private var gLocSheen = -1
    private var gLocInkLum = -1
    private var gLocInk = -1
    private var gLocToneThin = -1
    private var gLocToneDense = -1

    private val stMatrix = FloatArray(16).apply { android.opengl.Matrix.setIdentityM(this, 0) }

    private val hasLoggedFirstRender = AtomicBoolean(false)

    fun updateUniforms(u: GlGlassUniforms) {
        uniformsRef.set(u)
        if (!released.get()) {
            handler.post {
                ensureCaptureSurfaceSize(u.cropWidth, u.cropHeight)
                scheduleRender()
            }
        }
    }

    /** Draws Compose's backdrop GraphicsLayer into the GPU-backed SurfaceTexture without CPU readback. */
    fun captureBackdrop(cropW: Int, cropH: Int, draw: (android.graphics.Canvas) -> Unit): Boolean {
        synchronized(captureLock) {
            val surf = captureSurface
            if (surf == null || !surf.isValid || captureW != cropW || captureH != cropH) {
                return false
            }
            return try {
                val canvas = surf.lockHardwareCanvas()
                try {
                    draw(canvas)
                } finally {
                    surf.unlockCanvasAndPost(canvas)
                }
                true
            } catch (t: Throwable) {
                Log.w(TAG, "captureBackdrop failed", t)
                false
            }
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        if (released.get()) return
        Log.i(TAG, "onSurfaceTextureAvailable ${width}x${height}")
        handler.post {
            if (released.get()) return@post
            viewW = width.coerceAtLeast(1)
            viewH = height.coerceAtLeast(1)
            val eglOk = initEgl(surface)
            Log.i(TAG, "initEgl=$eglOk")
            if (eglOk) {
                initGl()
                Log.i(TAG, "initGl programs: blurH=$progBlurH blurV=$progBlurV glass=$progGlass oes=$oesTex")
                uniformsRef.get()?.let { ensureCaptureSurfaceSize(it.cropWidth, it.cropHeight) }
                scheduleRender()
            }
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        if (released.get()) return
        handler.post {
            viewW = width.coerceAtLeast(1)
            viewH = height.coerceAtLeast(1)
            scheduleRender()
        }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        handler.post { tearDownGlAndEgl() }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    fun release() {
        if (!released.compareAndSet(false, true)) return
        handler.post {
            tearDownGlAndEgl()
            thread.quitSafely()
        }
    }

    private fun scheduleRender() {
        if (released.get() || eglSurface == EGL14.EGL_NO_SURFACE) return
        if (renderPending.compareAndSet(false, true)) {
            handler.post {
                renderPending.set(false)
                if (!released.get()) renderFrame()
            }
        }
    }

    private fun ensureCaptureSurfaceSize(w: Int, h: Int) {
        if (w <= 0 || h <= 0 || oesTex == 0) return
        var createdOrResized = false
        synchronized(captureLock) {
            val existingSt = captureSurfaceTexture
            if (existingSt == null) {
                val st = SurfaceTexture(oesTex)
                st.setDefaultBufferSize(w, h)
                st.setOnFrameAvailableListener({
                    hasNewSourceFrame.set(true)
                    sourceFrameUploaded = true
                    scheduleRender()
                }, handler)
                captureSurfaceTexture = st
                captureSurface = Surface(st)
                captureW = w
                captureH = h
                createdOrResized = true
            } else if (captureW != w || captureH != h) {
                existingSt.setDefaultBufferSize(w, h)
                captureW = w
                captureH = h
                createdOrResized = true
            }
        }
        if (createdOrResized) {
            onCaptureReady()
        }
    }

    private fun initEgl(windowSurface: SurfaceTexture): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, 0x00000040, // EGL_OPENGL_ES3_BIT_KHR
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
            return false
        }
        eglConfig = configs[0]
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) return false
        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, windowSurface, surfAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false
        EGL14.eglSwapInterval(eglDisplay, 0)
        return true
    }

    private fun initGl() {
        val verts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val buf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(verts)
        buf.position(0)
        val vbos = IntArray(1)
        GLES30.glGenBuffers(1, vbos, 0)
        quadVbo = vbos[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, buf, GLES30.GL_STATIC_DRAW)

        val texs = IntArray(1)
        GLES30.glGenTextures(1, texs, 0)
        oesTex = texs[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        progBlurH = buildProgram(QUAD_VERTEX_GLSL, BLUR_OES_H_GLSL)
        progBlurV = buildProgram(QUAD_VERTEX_GLSL, BLUR_2D_V_GLSL)
        progGlass = buildProgram(QUAD_VERTEX_GLSL, BAR_GLASS_GLSL)

        hLocSource = GLES30.glGetUniformLocation(progBlurH, "uSource")
        hLocTexMatrix = GLES30.glGetUniformLocation(progBlurH, "uTexMatrix")
        hLocTexelStep = GLES30.glGetUniformLocation(progBlurH, "uTexelStep")
        hLocBlurRadius = GLES30.glGetUniformLocation(progBlurH, "uBlurRadius")

        vLocSource = GLES30.glGetUniformLocation(progBlurV, "uSource")
        vLocTexelStep = GLES30.glGetUniformLocation(progBlurV, "uTexelStep")
        vLocBlurRadius = GLES30.glGetUniformLocation(progBlurV, "uBlurRadius")

        gLocSource = GLES30.glGetUniformLocation(progGlass, "barGlassSource")
        gLocResolution = GLES30.glGetUniformLocation(progGlass, "Resolution")
        gLocCropSize = GLES30.glGetUniformLocation(progGlass, "CropSize")
        gLocScene = GLES30.glGetUniformLocation(progGlass, "Scene")
        gLocPadding = GLES30.glGetUniformLocation(progGlass, "Padding")
        gLocCorner = GLES30.glGetUniformLocation(progGlass, "Corner")
        gLocBend = GLES30.glGetUniformLocation(progGlass, "Bend")
        gLocBezel = GLES30.glGetUniformLocation(progGlass, "Bezel")
        gLocSpread = GLES30.glGetUniformLocation(progGlass, "Spread")
        gLocDensity = GLES30.glGetUniformLocation(progGlass, "Density")
        gLocLight = GLES30.glGetUniformLocation(progGlass, "Light")
        gLocSheen = GLES30.glGetUniformLocation(progGlass, "Sheen")
        gLocInkLum = GLES30.glGetUniformLocation(progGlass, "InkLum")
        gLocInk = GLES30.glGetUniformLocation(progGlass, "Ink")
        gLocToneThin = GLES30.glGetUniformLocation(progGlass, "ToneThin")
        gLocToneDense = GLES30.glGetUniformLocation(progGlass, "ToneDense")
    }

    private fun ensureFbos(w: Int, h: Int) {
        if (fboW == w && fboH == h && fboA != 0 && fboB != 0) return
        deleteFbos()
        val fbos = IntArray(2)
        val texs = IntArray(2)
        GLES30.glGenFramebuffers(2, fbos, 0)
        GLES30.glGenTextures(2, texs, 0)
        fboA = fbos[0]; fboB = fbos[1]
        texA = texs[0]; texB = texs[1]
        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texs[i])
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[i])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texs[i], 0,
            )
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        fboW = w
        fboH = h
    }

    private fun deleteFbos() {
        if (fboA != 0 || fboB != 0) {
            GLES30.glDeleteFramebuffers(2, intArrayOf(fboA, fboB), 0)
            fboA = 0; fboB = 0
        }
        if (texA != 0 || texB != 0) {
            GLES30.glDeleteTextures(2, intArrayOf(texA, texB), 0)
            texA = 0; texB = 0
        }
        fboW = 0; fboH = 0
    }

    private fun renderFrame() {
        if (eglSurface == EGL14.EGL_NO_SURFACE || progGlass == 0) return
        val u = uniformsRef.get() ?: return
        if (!sourceFrameUploaded) return

        if (hasNewSourceFrame.getAndSet(false)) {
            synchronized(captureLock) {
                captureSurfaceTexture?.let { st ->
                    try {
                        st.updateTexImage()
                        st.getTransformMatrix(stMatrix)
                    } catch (t: Throwable) {
                        Log.w(TAG, "updateTexImage failed", t)
                    }
                }
            }
        }

        // For heavy FROSTED blur, downsample the blur target by 2x for speed and smoother wide blur.
        val downsample = if (u.blurPx > 12f) 2 else 1
        val targetW = (u.cropWidth / downsample).coerceAtLeast(1)
        val targetH = (u.cropHeight / downsample).coerceAtLeast(1)
        ensureFbos(targetW, targetH)
        val effectiveBlur = u.blurPx / downsample.toFloat()

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)

        // Pass 1: OES -> FBO A (horizontal Gaussian blur)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboA)
        GLES30.glViewport(0, 0, targetW, targetH)
        GLES30.glUseProgram(progBlurH)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES30.glUniform1i(hLocSource, 0)
        GLES30.glUniformMatrix4fv(hLocTexMatrix, 1, false, stMatrix, 0)
        GLES30.glUniform2f(hLocTexelStep, 1f / targetW.toFloat(), 0f)
        GLES30.glUniform1f(hLocBlurRadius, effectiveBlur)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // Pass 2: FBO A -> FBO B (vertical Gaussian blur)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboB)
        GLES30.glViewport(0, 0, targetW, targetH)
        GLES30.glUseProgram(progBlurV)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texA)
        GLES30.glUniform1i(vLocSource, 0)
        GLES30.glUniform2f(vLocTexelStep, 0f, 1f / targetH.toFloat())
        GLES30.glUniform1f(vLocBlurRadius, effectiveBlur)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // Pass 3: FBO B -> TextureView (exact Snell's-law liquid glass refraction + dispersion + lighting)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewW, viewH)
        GLES30.glUseProgram(progGlass)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texB)
        GLES30.glUniform1i(gLocSource, 0)
        GLES30.glUniform2f(gLocResolution, viewW.toFloat(), viewH.toFloat())
        GLES30.glUniform2f(gLocCropSize, u.cropWidth.toFloat(), u.cropHeight.toFloat())
        GLES30.glUniform4f(gLocScene, u.scene0, u.scene1, u.scene2, u.scene3)
        GLES30.glUniform1f(gLocPadding, u.padding)
        GLES30.glUniform1f(gLocCorner, u.corner)
        GLES30.glUniform1f(gLocBend, u.bend)
        GLES30.glUniform1f(gLocBezel, u.bezel)
        GLES30.glUniform1f(gLocSpread, u.spread)
        GLES30.glUniform1f(gLocDensity, u.density)
        GLES30.glUniform1f(gLocLight, u.light)
        GLES30.glUniform1f(gLocSheen, u.sheen)
        GLES30.glUniform1f(gLocInkLum, u.inkLum)
        GLES30.glUniform4f(gLocInk, u.inkR, u.inkG, u.inkB, u.inkA)
        GLES30.glUniform4f(gLocToneThin, u.toneThinX, u.toneThinY, u.toneThinZ, u.toneThinW)
        GLES30.glUniform4f(gLocToneDense, u.toneDenseX, u.toneDenseY, u.toneDenseZ, u.toneDenseW)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        val swapped = EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        if (hasLoggedFirstRender.compareAndSet(false, true)) {
            Log.i(TAG, "first renderFrame view=${viewW}x${viewH} crop=${u.cropWidth}x${u.cropHeight} swapped=$swapped glErr=${GLES30.glGetError()}")
        }
    }

    private fun buildProgram(vsSrc: String, fsSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        if (vs == 0 || fs == 0) return 0
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val linked = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linked, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (linked[0] == 0) {
            Log.e(TAG, "Program link error: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun tearDownGlAndEgl() {
        synchronized(captureLock) {
            captureSurface?.release()
            captureSurface = null
            captureSurfaceTexture?.setOnFrameAvailableListener(null)
            captureSurfaceTexture?.release()
            captureSurfaceTexture = null
            captureW = 0
            captureH = 0
            sourceFrameUploaded = false
        }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) {
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
            deleteFbos()
            if (progBlurH != 0) { GLES30.glDeleteProgram(progBlurH); progBlurH = 0 }
            if (progBlurV != 0) { GLES30.glDeleteProgram(progBlurV); progBlurV = 0 }
            if (progGlass != 0) { GLES30.glDeleteProgram(progGlass); progGlass = 0 }
            if (oesTex != 0) { GLES30.glDeleteTextures(1, intArrayOf(oesTex), 0); oesTex = 0 }
            if (quadVbo != 0) { GLES30.glDeleteBuffers(1, intArrayOf(quadVbo), 0); quadVbo = 0 }
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        }
        if (eglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            eglSurface = EGL14.EGL_NO_SURFACE
        }
        if (eglContext != EGL14.EGL_NO_CONTEXT) {
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            eglContext = EGL14.EGL_NO_CONTEXT
        }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }
}
