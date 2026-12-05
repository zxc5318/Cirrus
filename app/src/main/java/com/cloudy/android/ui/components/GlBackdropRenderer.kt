package com.cloudy.android.ui.components

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.TextureView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.cloudy.android.model.BackdropStyle
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.pow
import kotlin.math.roundToInt

private const val TAG = "CloudyGlBackdrop"

private const val FULLSCREEN_VERTEX_GLSL = """#version 300 es
layout(location = 0) in vec2 aPos;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

/** Translates Cloudy's AGSL fragment shaders 1:1 into standard GLSL ES 3.00. */
internal fun agslToGlsl300(agsl: String): String {
    val converted = agsl
        .replace(Regex("\\bfloat2\\b"), "vec2")
        .replace(Regex("\\bfloat3\\b"), "vec3")
        .replace(Regex("\\bfloat4\\b"), "vec4")
        .replace(Regex("\\bhalf2\\b"), "vec2")
        .replace(Regex("\\bhalf3\\b"), "vec3")
        .replace(Regex("\\bhalf4\\b"), "vec4")
        .replace(Regex("\\bhalf\\b"), "float")
        .replace(Regex("\\bint2\\b"), "ivec2")
        .replace(Regex("\\bint3\\b"), "ivec3")
        .replace(Regex("\\bint4\\b"), "ivec4")
        .replace(Regex("vec4\\s+main\\s*\\(\\s*vec2\\s+pos\\s*\\)"), "vec4 agslMain(vec2 pos)")
    return buildString {
        append("#version 300 es\n")
        append("precision highp float;\n")
        append("out vec4 fragColor;\n")
        append(converted)
        append("\nvoid main() {\n")
        append("    vec2 pos = vec2(gl_FragCoord.x, Resolution.y - gl_FragCoord.y);\n")
        append("    fragColor = agslMain(pos);\n")
        append("}\n")
    }
}

internal data class GlFrameSnapshot(
    val style: BackdropStyle,
    val shaderSource: String,
    val overlaySource: String?,
    val paletteNames: List<String>,
    val paletteColors: FloatArray, // packed RGBA (4 floats each) or Oklab (3 floats each for STATIC_COVER)
    val time: Float,
    val bass: Float,
    val high: Float,
    val drops: FloatArray?,
    val leaves: FloatArray?,
    val pointerX: Float,
    val pointerY: Float,
    val pointerForce: Float,
    val pullX: Float,
    val pullY: Float,
    val starScale: Float,
    val dense: Float,
    val horizon: Float,
    val shoot: Float,
    val moon: FloatArray?,
)

/**
 * Hardware OpenGL ES 3.0 backdrop renderer for Android 8–12 (API 26–32),
 * running the exact same desktop Cloudy fragment shaders as Android 13+ AGSL.
 */
@Composable
internal fun GlBackdropScene(
    style: BackdropStyle,
    colors: List<Color>,
    shaderSource: String,
    overlaySource: String?,
    time: () -> Float,
    update: (Float, Float) -> Unit,
    frame: SceneFrame,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val blended = colors.map {
        animateColorAsState(it, tween(700, easing = Easing { t -> 1f - (1f - t).pow(3) }), label = "gl backdrop palette")
    }
    val controller = remember { GlBackdropController() }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    BoxWithConstraints(modifier.clipToBounds()) {
        val fullW = constraints.maxWidth.coerceAtLeast(1).toFloat()
        val fullH = constraints.maxHeight.coerceAtLeast(1).toFloat()
        val pixels = fullW * fullH
        val renderScale = when (style) {
            // Silk runs domain-warped gradient noise per pixel; cap to 262k px (~640x400) for silky 60fps on 2560x1600 tablets.
            BackdropStyle.SILK -> kotlin.math.min(.45f, kotlin.math.sqrt(262_144f / pixels))
            BackdropStyle.STATIC_COVER -> kotlin.math.min(.35f, kotlin.math.sqrt(147_456f / pixels))
            else -> kotlin.math.min(.55f, kotlin.math.sqrt(368_640f / pixels))
        }
        val bufW = (fullW * renderScale).roundToInt().coerceAtLeast(64)
        val bufH = (fullH * renderScale).roundToInt().coerceAtLeast(64)
        val aspect = fullW / fullH

        val names = remember(style) {
            when (style) {
                BackdropStyle.STATIC_COVER -> listOf("Top", "Foot")
                BackdropStyle.MIST -> listOf("Deep", "Fog")
                BackdropStyle.SILK -> listOf("Deep", "C1", "C2", "C3", "C4")
                else -> listOf("Deep", "A", "B", "C")
            }
        }
        val horizon = when (style) {
            BackdropStyle.AURORA -> .8f
            BackdropStyle.MOON -> .27f
            else -> 1.3f
        }
        val moonUniform = remember(style) {
            if (style == BackdropStyle.MOON) floatArrayOf(.6f, .215f, .028f, 0f) else null
        }
        val timeProvider = rememberUpdatedState(time)
        val updateCallback = rememberUpdatedState(update)
        val blendedState = rememberUpdatedState(blended)

        LaunchedEffect(bufW, bufH) {
            controller.updateBufferSize(bufW, bufH)
        }

        // Observe frame clock outside composition so 60fps backdrop animation causes 0 Compose recompositions.
        LaunchedEffect(controller, style, shaderSource, overlaySource, frame, bufW, bufH, density, renderScale) {
            snapshotFlow { timeProvider.value() }.collect { t ->
                updateCallback.value(t, aspect)
                val currentBlended = blendedState.value
                val packedColors = if (style == BackdropStyle.STATIC_COVER) {
                    FloatArray(currentBlended.size * 3).also { arr ->
                        currentBlended.forEachIndexed { i, state ->
                            val lab = state.value.convert(ColorSpaces.Oklab)
                            arr[i * 3] = lab.red
                            arr[i * 3 + 1] = lab.green
                            arr[i * 3 + 2] = lab.blue
                        }
                    }
                } else {
                    FloatArray(currentBlended.size * 4).also { arr ->
                        currentBlended.forEachIndexed { i, state ->
                            val c = state.value
                            arr[i * 4] = c.red
                            arr[i * 4 + 1] = c.green
                            arr[i * 4 + 2] = c.blue
                            arr[i * 4 + 3] = 1f
                        }
                    }
                }
                val snapshot = GlFrameSnapshot(
                    style = style,
                    shaderSource = shaderSource,
                    overlaySource = overlaySource,
                    paletteNames = names,
                    paletteColors = packedColors,
                    time = frame.drift,
                    bass = frame.bass,
                    high = frame.high,
                    drops = if (style == BackdropStyle.POOL_RIPPLE || style == BackdropStyle.MOON) frame.drops.packed.copyOf() else null,
                    leaves = frame.leaves?.packed?.copyOf(),
                    pointerX = frame.pointer?.position?.x ?: 0f,
                    pointerY = frame.pointer?.position?.y ?: 0f,
                    pointerForce = frame.pointer?.force ?: 0f,
                    pullX = frame.pointer?.pull?.x ?: 0f,
                    pullY = frame.pointer?.pull?.y ?: 0f,
                    starScale = 1f / (density * renderScale).coerceAtLeast(0.5f),
                    dense = if (style == BackdropStyle.AURORA) .75f else 1f,
                    horizon = horizon,
                    shoot = if (style == BackdropStyle.MINIMAL) 1f else 0f,
                    moon = moonUniform,
                )
                controller.submit(snapshot, bufW, bufH)
            }
        }

        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = true
                    surfaceTextureListener = controller
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private class GlBackdropController : TextureView.SurfaceTextureListener {
    private val thread = HandlerThread("CloudyGlBackdrop").apply { start() }
    private val handler = Handler(thread.looper)
    private val latest = AtomicReference<GlFrameSnapshot?>(null)
    private val renderQueued = AtomicBoolean(false)

    @Volatile private var targetW = 256
    @Volatile private var targetH = 256
    @Volatile private var surfaceTexture: SurfaceTexture? = null
    @Volatile private var released = false

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var eglConfig: EGLConfig? = null

    private var activeStyle: BackdropStyle? = null
    private var failedStyle: BackdropStyle? = null
    private var mainProgram = 0
    private var overlayProgram = 0
    private var quadVbo = 0
    private val uniformCache = HashMap<Int, HashMap<String, Int>>()

    fun submit(snapshot: GlFrameSnapshot, w: Int, h: Int) {
        targetW = w
        targetH = h
        latest.set(snapshot)
        requestRender()
    }

    fun updateBufferSize(w: Int, h: Int) {
        targetW = w
        targetH = h
        surfaceTexture?.let { st ->
            handler.post {
                if (!released) {
                    st.setDefaultBufferSize(w, h)
                    requestRender()
                }
            }
        }
    }

    private fun requestRender() {
        if (released || surfaceTexture == null) return
        if (renderQueued.compareAndSet(false, true)) {
            handler.post {
                renderQueued.set(false)
                drawFrame()
            }
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceTexture = surface
        handler.post {
            if (released) return@post
            surface.setDefaultBufferSize(targetW.coerceAtLeast(64), targetH.coerceAtLeast(64))
            if (initEgl(surface)) {
                drawFrame()
            }
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        handler.post {
            if (!released) {
                surface.setDefaultBufferSize(targetW.coerceAtLeast(64), targetH.coerceAtLeast(64))
                drawFrame()
            }
        }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        surfaceTexture = null
        handler.post { tearDownEgl() }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    fun release() {
        released = true
        surfaceTexture = null
        handler.post {
            tearDownEgl()
            thread.quitSafely()
        }
    }

    private fun initEgl(surface: SurfaceTexture): Boolean {
        tearDownEgl()
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false
        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, 0x00000040, // EGL_OPENGL_ES3_BIT_KHR
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
            return false
        }
        eglConfig = configs[0]
        val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) return false
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false

        val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val buf = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(quad).position(0)
        val vbos = IntArray(1)
        GLES30.glGenBuffers(1, vbos, 0)
        quadVbo = vbos[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return true
    }

    private fun tearDownEgl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (mainProgram != 0) { GLES30.glDeleteProgram(mainProgram); mainProgram = 0 }
            if (overlayProgram != 0) { GLES30.glDeleteProgram(overlayProgram); overlayProgram = 0 }
            if (quadVbo != 0) { GLES30.glDeleteBuffers(1, intArrayOf(quadVbo), 0); quadVbo = 0 }
            activeStyle = null
            failedStyle = null
            uniformCache.clear()
            if (eglSurface != EGL14.EGL_NO_SURFACE) { EGL14.eglDestroySurface(eglDisplay, eglSurface); eglSurface = EGL14.EGL_NO_SURFACE }
            if (eglContext != EGL14.EGL_NO_CONTEXT) { EGL14.eglDestroyContext(eglDisplay, eglContext); eglContext = EGL14.EGL_NO_CONTEXT }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun ensurePrograms(snap: GlFrameSnapshot): Boolean {
        if (activeStyle == snap.style && mainProgram != 0) return true
        if (failedStyle == snap.style) return false
        if (mainProgram != 0) { GLES30.glDeleteProgram(mainProgram); mainProgram = 0 }
        if (overlayProgram != 0) { GLES30.glDeleteProgram(overlayProgram); overlayProgram = 0 }
        uniformCache.clear()
        mainProgram = linkProgram(FULLSCREEN_VERTEX_GLSL, agslToGlsl300(snap.shaderSource))
        if (mainProgram == 0) {
            failedStyle = snap.style
            return false
        }
        failedStyle = null
        if (snap.overlaySource != null) {
            overlayProgram = linkProgram(FULLSCREEN_VERTEX_GLSL, agslToGlsl300(snap.overlaySource))
        }
        activeStyle = snap.style
        return true
    }

    private fun drawFrame() {
        if (released || eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return
        val snap = latest.get() ?: return
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return
        if (!ensurePrograms(snap)) return

        val w = targetW.coerceAtLeast(64)
        val h = targetH.coerceAtLeast(64)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glDisable(GLES30.GL_BLEND)

        drawPass(mainProgram, snap, w.toFloat(), h.toFloat())

        if (overlayProgram != 0) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            drawPass(overlayProgram, snap, w.toFloat(), h.toFloat())
            GLES30.glDisable(GLES30.GL_BLEND)
        }

        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun drawPass(program: Int, snap: GlFrameSnapshot, w: Float, h: Float) {
        GLES30.glUseProgram(program)
        val cache = uniformCache.getOrPut(program) { HashMap(16) }
        fun u(name: String) = cache.getOrPut(name) { GLES30.glGetUniformLocation(program, name) }

        u("Resolution").takeIf { it >= 0 }?.let { GLES30.glUniform2f(it, w, h) }
        u("Time").takeIf { it >= 0 }?.let { GLES30.glUniform1f(it, snap.time) }
        u("Bass").takeIf { it >= 0 }?.let { GLES30.glUniform1f(it, snap.bass) }
        u("High").takeIf { it >= 0 }?.let { GLES30.glUniform1f(it, snap.high) }
        u("StarScale").takeIf { it >= 0 }?.let { GLES30.glUniform1f(it, snap.starScale) }
        u("Dense").takeIf { it >= 0 }?.let { GLES30.glUniform1f(it, snap.dense) }
        u("Horizon").takeIf { it >= 0 }?.let { GLES30.glUniform1f(it, snap.horizon) }
        u("Shoot").takeIf { it >= 0 }?.let { GLES30.glUniform1f(it, snap.shoot) }
        u("Pointer").takeIf { it >= 0 }?.let { GLES30.glUniform4f(it, snap.pointerX, snap.pointerY, snap.pointerForce, 0f) }
        u("Pull").takeIf { it >= 0 }?.let { GLES30.glUniform2f(it, snap.pullX, snap.pullY) }

        if (snap.style == BackdropStyle.STATIC_COVER) {
            snap.paletteNames.forEachIndexed { i, name ->
                val loc = u(name)
                if (loc >= 0 && i * 3 + 2 < snap.paletteColors.size) {
                    GLES30.glUniform3f(loc, snap.paletteColors[i * 3], snap.paletteColors[i * 3 + 1], snap.paletteColors[i * 3 + 2])
                }
            }
        } else {
            snap.paletteNames.forEachIndexed { i, name ->
                val loc = u(name)
                if (loc >= 0 && i * 4 + 3 < snap.paletteColors.size) {
                    GLES30.glUniform4f(
                        loc,
                        snap.paletteColors[i * 4],
                        snap.paletteColors[i * 4 + 1],
                        snap.paletteColors[i * 4 + 2],
                        snap.paletteColors[i * 4 + 3],
                    )
                }
            }
        }

        snap.drops?.let { d ->
            u("Drops").takeIf { it >= 0 }?.let { GLES30.glUniform4fv(it, d.size / 4, d, 0) }
        }
        snap.leaves?.let { l ->
            u("Leaves").takeIf { it >= 0 }?.let { GLES30.glUniform4fv(it, l.size / 4, l, 0) }
        }
        snap.moon?.let { m ->
            u("Moon").takeIf { it >= 0 }?.let { GLES30.glUniform4f(it, m[0], m[1], m[2], m[3]) }
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun linkProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        if (vs == 0) return 0
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        if (fs == 0) { GLES30.glDeleteShader(vs); return 0 }
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Program link failed: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile failed ($type): ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}
