package com.cloudy.android.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Captured bars reflect audio; the permission-free fallback is decorative, not an FFT measurement. */
class AudioVisualizerManager(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableBars = MutableStateFlow(List(BAR_COUNT) { 0f })
    private val mutableBass = MutableStateFlow(0f)
    val spectrumBars: StateFlow<List<Float>> = mutableBars.asStateFlow()
    val bassEnergy: StateFlow<Float> = mutableBass.asStateFlow()
    @Volatile private var captured = FloatArray(BAR_COUNT)
    @Volatile private var lastCapture = 0L
    @Volatile private var generation = 0
    private var visualizer: Visualizer? = null
    private var session = 0
    private var playing = false
    private var released = false

    init {
        scope.launch {
            val start = SystemClock.elapsedRealtime()
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                val time = (now - start) / 1000.0
                val real = visualizer != null && now - lastCapture < 750
                val targets = if (!playing) FloatArray(BAR_COUNT) else if (real) captured else simulated(time)
                val old = mutableBars.value
                val bars = List(BAR_COUNT) { i ->
                    val target = targets[i].coerceIn(0f, 1f)
                    (old[i] + (target - old[i]) * if (target > old[i]) .5f else .16f).coerceIn(0f, 1f)
                }
                mutableBars.value = bars
                mutableBass.value = (bars.take(7).average().toFloat() * 1.25f).coerceIn(0f, 1f)
                delay(33)
            }
        }
    }

    fun attach(audioSessionId: Int, isPlaying: Boolean) {
        if (released) return
        if (session == audioSessionId && visualizer != null) { setPlaying(isPlaying); return }
        closeCapture()
        session = audioSessionId
        playing = isPlaying
        if (audioSessionId <= 0 || app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val token = generation
        var candidate: Visualizer? = null
        try {
            candidate = Visualizer(audioSessionId)
            val range = Visualizer.getCaptureSizeRange()
            candidate.captureSize = 1024.coerceIn(range[0], range[1])
            candidate.scalingMode = Visualizer.SCALING_MODE_NORMALIZED
            val status = candidate.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(effect: Visualizer?, waveform: ByteArray?, samplingRate: Int) = Unit
                override fun onFftDataCapture(effect: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                    if (fft == null || fft.size < 4 || token != generation) return
                    val nyquist = samplingRate / 2000.0 // Visualizer reports milliHertz.
                    if (nyquist <= 0) return
                    val binCount = fft.size / 2
                    val high = minOf(20000.0, nyquist)
                    val values = FloatArray(BAR_COUNT) { bar ->
                        val lowHz = 30.0 * (high / 30.0).pow(bar.toDouble() / BAR_COUNT)
                        val highHz = 30.0 * (high / 30.0).pow((bar + 1.0) / BAR_COUNT)
                        val first = (lowHz / nyquist * binCount).toInt().coerceIn(1, binCount - 1)
                        val last = (highHz / nyquist * binCount).toInt().coerceIn(first, binCount - 1)
                        var peak = 0.0
                        for (bin in first..last) {
                            val re = fft[bin * 2].toDouble()
                            val im = fft[bin * 2 + 1].toDouble()
                            peak = max(peak, sqrt(re * re + im * im) / 181.02)
                        }
                        (ln(1 + peak * 24) / ln(25.0)).toFloat().coerceIn(0f, 1f)
                    }
                    if (token == generation) { captured = values; lastCapture = SystemClock.elapsedRealtime() }
                }
            }, minOf(20000, Visualizer.getMaxCaptureRate()), false, true)
            check(status == Visualizer.SUCCESS) { "Visualizer capture unavailable" }
            candidate.enabled = playing
            visualizer = candidate
        } catch (_: RuntimeException) {
            try { candidate?.release() } catch (_: RuntimeException) { }
        }
    }

    fun setPlaying(isPlaying: Boolean) {
        if (released) return
        playing = isPlaying
        try { visualizer?.enabled = isPlaying } catch (_: RuntimeException) { closeCapture() }
    }

    fun release() {
        released = true
        closeCapture()
        scope.cancel()
        mutableBars.value = List(BAR_COUNT) { 0f }
        mutableBass.value = 0f
    }

    private fun closeCapture() {
        generation++
        try { visualizer?.release() } catch (_: RuntimeException) { }
        visualizer = null
        captured = FloatArray(BAR_COUNT)
        lastCapture = 0L
    }

    private fun simulated(time: Double): FloatArray {
        val phase = (time * 1.72) % 1.0
        val beat = exp(-phase * 7.5)
        return FloatArray(BAR_COUNT) { i ->
            val envelope = exp(-i / 19.0)
            val drift = .5 + .5 * sin(time * (1.4 + i * .027) + i * .73 + sin(time * .41))
            val pulse = if (i < 8) beat else beat * .35
            ((.08 + drift * .45 + pulse * .5) * envelope).toFloat().coerceIn(0f, 1f)
        }
    }

    private companion object { const val BAR_COUNT = 32 }
}
