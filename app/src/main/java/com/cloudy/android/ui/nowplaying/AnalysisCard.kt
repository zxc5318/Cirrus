package com.cloudy.android.ui.nowplaying

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as Ink
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Choreographer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudy.android.model.GlassStyle
import com.cloudy.android.model.PlaybackState
import com.cloudy.android.ui.components.LiquidGlassSurface
import com.cloudy.android.ui.components.LocalCloudyGlass
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val BANDS = 60
private const val GRAM_COLUMNS = 96
private const val GRAM_BINS = 24
private const val LOUD_SAMPLES = 120
private const val CAPTURE_INTERVAL = 62_500_000L // 96 columns over six seconds
private const val LOUD_INTERVAL = 4 * CAPTURE_INTERVAL
private const val MEASURING = "测量中"
private const val CREAM = 0xFFF6EBD8.toInt()
private val cardShape = RoundedCornerShape(22.dp)


@Composable
internal fun AnalysisCard(
    playbackState: PlaybackState,
    positionMsFlow: StateFlow<Long>,
    spectrumBarsFlow: StateFlow<List<Float>>,
    isTablet: Boolean,
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack
    val history = remember(track?.id) { AnalysisHistoryState() }
    val redraw = remember(history) { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val position = positionMsFlow.collectAsStateWithLifecycle()
    val duration = playbackState.durationMs.takeIf { it > 0 } ?: track?.durationMs ?: 0L
    val playing = playbackState.isPlaying
    val capturing = playing && !playbackState.isBuffering

    DisposableEffect(history, lifecycle, capturing, spectrumBarsFlow) {
        val choreographer = Choreographer.getInstance()
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                history.step(frameTimeNanos, spectrumBarsFlow.value)
                redraw.intValue++
                choreographer.postFrameCallback(this)
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (capturing) choreographer.postFrameCallback(callback)
                Lifecycle.Event.ON_STOP -> {
                    choreographer.removeFrameCallback(callback)
                    history.stopClock()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            choreographer.removeFrameCallback(callback)
            history.stopClock()
        }
    }

    LiquidGlassSurface(
        shape = cardShape,
        cornerRadius = 22.dp,
        tintColor = Color(0xFF0A0D16),
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer()
                .semantics {
                    contentDescription = "立体声频谱、频谱瀑布、响度和录音室读数。声道和标有约等号的读数由共享频谱推算。"
                }
                .drawWithCache {
                    val painter = AnalysisPainter(size.width, size.height, density, fontScale, isTablet)
                    onDrawBehind {
                        redraw.intValue
                        painter.draw(
                            drawContext.canvas.nativeCanvas, history, duration, position.value,
                            paused = track != null && !playing,
                        )
                    }
                },
        )
    }
}

private class AnalysisHistoryState {
    val left = FloatArray(BANDS)
    val right = FloatArray(BANDS)
    val leftPeak = FloatArray(BANDS)
    val rightPeak = FloatArray(BANDS)
    private val mono = FloatArray(BANDS)
    private val hz = FloatArray(BANDS) { 30f * (16000f / 30f).pow((it + .5f) / BANDS) }
    private val sourcePitch = FloatArray(BANDS) { ln(hz[it] / 30f) / ln(20000f / 30f) }
    private val spread = FloatArray(BANDS) { sin(it * .71f) }
    private val pitchClass = IntArray(BANDS) {
        if (hz[it] in 190f..4200f) (69 + (12 * log2(hz[it] / 440f)).roundToInt()) % 12 else -1
    }
    private val frequencyWeight = FloatArray(BANDS) {
        val bass = (hz[it] / (hz[it] + 100f)).let { value -> value * value }
        bass * (1f + .45f * hz[it] / (hz[it] + 1500f))
    }

    private val waterfall = FloatArray(GRAM_COLUMNS * GRAM_BINS)
    private val waterfallPixels = IntArray(waterfall.size)
    private val waterfallPalette = IntArray(256) {
        val level = (it / 255f).pow(1.45f)
        Ink.argb(
            (level * 252f).roundToInt(),
            (196 + 59 * level).roundToInt(),
            (179 + 71 * level).roundToInt(),
            (150 + 89 * level).roundToInt(),
        )
    }
    val waterfallBitmap: Bitmap = Bitmap.createBitmap(GRAM_COLUMNS, GRAM_BINS, Bitmap.Config.ARGB_8888)
    private var waterfallHead = 0

    val loudness = FloatArray(LOUD_SAMPLES)
    var loudCount = 0
        private set
    private var loudHead = 0
    private val power = FloatArray(48)
    private val recentPeaks = FloatArray(5)
    private var powerHead = 0
    private var powerCount = 0
    private var loudMax = 0f
    private val bassFlux = FloatArray(192)
    private var fluxHead = 0
    private var fluxCount = 0
    private var lastBass = 0f
    private var fluxMean = 0f
    private var lastBeat = Long.MIN_VALUE / 2
    private val tempoScores = FloatArray(18)
    private val chroma = FloatArray(12)
    private var chromaFrames = 0
    private var lastFrame = 0L
    private var captureElapsed = 0L
    private var loudElapsed = 0L
    private var playbackNanos = 0L
    private var tempoElapsed = 0L
    private var holdLeftUntil = 0L
    private var holdRightUntil = 0L
    private var lastSaturation = Long.MIN_VALUE / 2
    private var momentaryLufs = Float.NaN
    private var shortTermLufs = Float.NaN
    private var peakDb = Float.NaN
    private var clipCount = 0
    private var lowBand = 0f
    private var midBand = 0f
    private var highBand = 0f
    private var brightness = 0f
    private var dynamicRangeDb = Float.NaN
    private var correlation = Float.NaN
    private var dominantFreqHz = 0f
    private var observedPower = 0.0
    private var observedSamples = 0L
    var meanLoudness = Float.NaN
        private set
    var dominantBand = -1
        private set
    var leftMeter = 0f
        private set
    var rightMeter = 0f
        private set
    var leftHold = 0f
        private set
    var rightHold = 0f
        private set
    var balance = 0f
        private set
    var stereoWidth = 0f
        private set
    var beat = 0f
        private set
    var bpm = 0f
        private set
    var keyText = MEASURING
        private set

    val gramPhase get() = captureElapsed.toFloat() / CAPTURE_INTERVAL
    val loudPhase get() = loudElapsed.toFloat() / LOUD_INTERVAL

    fun stopClock() {
        lastFrame = 0L
    }

    fun loudnessAt(index: Int): Float =
        loudness[(loudHead - loudCount + index + LOUD_SAMPLES) % LOUD_SAMPLES]

    fun step(now: Long, input: List<Float>) {
        val elapsed = if (lastFrame == 0L) 0L else (now - lastFrame).coerceIn(0L, 250_000_000L)
        lastFrame = now
        playbackNanos += elapsed
        captureElapsed += elapsed
        loudElapsed += elapsed
        tempoElapsed += elapsed
        val dt = elapsed / 1e9f
        val attack = 1f - exp(-24f * dt)
        val release = 1f - exp(-7f * dt)
        val slow = 1f - exp(-6f * dt)
        beat = (beat - dt * 4f).coerceAtLeast(0f)

        var sumL = 0f
        var sumR = 0f
        var difference = 0f
        var centroid = 0f
        var low = 0f
        var mid = 0f
        var high = 0f
        var squareL = 0f
        var squareR = 0f
        var cross = 0f
        var maxLevel = 0f
        var band = -1
        var peak = 0f
        var weightedPower = 0f
        var meterPowerL = 0f
        var meterPowerR = 0f

        for (i in mono.indices) {
            val index = (sourcePitch[i] * input.size - .5f).coerceIn(0f, (input.size - 1).coerceAtLeast(0).toFloat())
            val base = index.toInt()
            val a = input.levelAt(base)
            val b = input.levelAt(base + 1)
            mono[i] = a + (b - a) * (index - base)
        }
        for (i in mono.indices) {
            val level = mono[i]
            // Frequency-dependent stereo spread follows the local spectral slope.
            val slope = mono[(i - 1).coerceAtLeast(0)] - mono[(i + 1).coerceAtMost(BANDS - 1)]
            val side = (level * spread[i] * .07f + slope * .19f).coerceIn(-.12f, .12f)
            val targetL = (level + side).coerceIn(0f, 1f)
            val targetR = (level - side).coerceIn(0f, 1f)
            val l = eased(left[i], targetL, attack, release)
            val r = eased(right[i], targetR, attack, release)
            left[i] = l
            right[i] = r
            leftPeak[i] = maxOf(l, leftPeak[i] - dt * .35f)
            rightPeak[i] = maxOf(r, rightPeak[i] - dt * .35f)
            sumL += l
            sumR += r
            difference += kotlin.math.abs(l - r)
            squareL += l * l
            squareR += r * r
            cross += l * r
            val combined = (l + r) * .5f
            centroid += combined * i
            if (combined > maxLevel) {
                maxLevel = combined
                band = i
            }
            when {
                hz[i] < 100f -> low += combined
                hz[i] < 1000f -> mid += combined
                else -> high += combined
            }
            val magnitude = fftMagnitude(level)
            peak = maxOf(peak, magnitude)
            weightedPower += magnitude * magnitude * frequencyWeight[i]
            val lMag = fftMagnitude(targetL)
            val rMag = fftMagnitude(targetR)
            meterPowerL += lMag * lMag
            meterPowerR += rMag * rMag
        }
        val total = sumL + sumR
        balance += ((if (total > .05f) (sumR - sumL) / total else 0f) - balance) * slow
        stereoWidth += ((if (total > .05f) (2.5f * difference / total).coerceAtMost(1f) else 0f) - stereoWidth) * slow
        brightness += ((if (total > .05f) (centroid / (total * 20f)).coerceAtMost(1f) else 0f) - brightness) * slow
        lowBand += ((low / lowBands * 1.25f).coerceAtMost(1f) - lowBand) * slow
        midBand += ((mid / midBands * 1.4f).coerceAtMost(1f) - midBand) * slow
        highBand += ((high / highBands * 1.7f).coerceAtMost(1f) - highBand) * slow
        val covariance = cross - sumL * sumR / BANDS
        val variance = (squareL - sumL * sumL / BANDS) * (squareR - sumR * sumR / BANDS)
        correlation = if (variance > 1e-6f) (covariance / sqrt(variance)).coerceIn(-1f, 1f) else Float.NaN
        dominantBand = if (maxLevel > .04f) band else -1
        dominantFreqHz = if (dominantBand >= 0) hz[dominantBand] else 0f

        leftMeter = eased(leftMeter, meterLevel(meterPowerL / BANDS), attack, release)
        rightMeter = eased(rightMeter, meterLevel(meterPowerR / BANDS), attack, release)
        if (leftMeter >= leftHold) {
            leftHold = leftMeter
            holdLeftUntil = playbackNanos + 900_000_000L
        } else if (playbackNanos >= holdLeftUntil) {
            leftHold = maxOf(leftMeter, leftHold - dt * .5f)
        }
        if (rightMeter >= rightHold) {
            rightHold = rightMeter
            holdRightUntil = playbackNanos + 900_000_000L
        } else if (playbackNanos >= holdRightUntil) {
            rightHold = maxOf(rightMeter, rightHold - dt * .5f)
        }

        if (peak >= .999f && playbackNanos - lastSaturation >= 500_000_000L) {
            clipCount++
            lastSaturation = playbackNanos
        }
        loudMax = maxOf(loudMax, peak)
        val meanPower = 2f * weightedPower / BANDS
        var captured = false
        while (captureElapsed >= CAPTURE_INTERVAL) {
            captureElapsed -= CAPTURE_INTERVAL
            pushWaterfall()
            pushPower(meanPower)
            pushRhythmAndPitch(low / lowBands)
            captured = true
        }
        if (captured) updateWaterfallBitmap()
        while (loudElapsed >= LOUD_INTERVAL) {
            loudElapsed -= LOUD_INTERVAL
            pushLoudness(meanPower)
        }
        if (tempoElapsed >= 1_000_000_000L) {
            tempoElapsed %= 1_000_000_000L
            estimateTempo()
            estimateKey()
        }
    }

    private val lowBands = hz.count { it < 100f }
    private val midBands = hz.count { it in 100f..<1000f }
    private val highBands = BANDS - lowBands - midBands

    private fun pushWaterfall() {
        for (row in 0 until GRAM_BINS) {
            val start = (GRAM_BINS - 1 - row) * BANDS / GRAM_BINS
            val end = (GRAM_BINS - row) * BANDS / GRAM_BINS
            var sum = 0f
            for (i in start until end) sum += (left[i] + right[i]) * .5f
            waterfall[row * GRAM_COLUMNS + waterfallHead] = sum / (end - start)
        }
        waterfallHead = (waterfallHead + 1) % GRAM_COLUMNS
    }

    private fun updateWaterfallBitmap() {
        for (row in 0 until GRAM_BINS) {
            val start = row * GRAM_COLUMNS
            for (column in 0 until GRAM_COLUMNS) {
                val level = waterfall[start + (column + waterfallHead) % GRAM_COLUMNS]
                waterfallPixels[start + column] = waterfallPalette[(level * 255f).roundToInt()]
            }
        }
        waterfallBitmap.setPixels(waterfallPixels, 0, GRAM_COLUMNS, 0, 0, GRAM_COLUMNS, GRAM_BINS)
    }

    private var peakHead = 0


    private fun pushPower(meanPower: Float) {
        power[powerHead] = meanPower
        powerHead = (powerHead + 1) % power.size
        powerCount = minOf(power.size, powerCount + 1)
        recentPeaks[peakHead] = loudMax
        var lastPeak = 0f
        for (peak in recentPeaks) lastPeak = maxOf(lastPeak, peak)
        loudMax = 0f
        peakHead = (peakHead + 1) % recentPeaks.size
        peakDb = if (lastPeak > 0f) (20f * log10(lastPeak)).coerceAtLeast(-70f) else Float.NaN
        if (powerCount >= 7) {
            // 400 ms is 6.4 capture intervals.
            var moment = .4f * power[(powerHead - 7 + power.size) % power.size]
            for (i in 1..6) moment += power[(powerHead - i + power.size) % power.size]
            momentaryLufs = asLufs(moment / 6.4f)
        }
        if (powerCount == power.size) {
            var sum = 0f
            for (value in power) sum += value
            shortTermLufs = asLufs(sum / power.size)
        }
        if (meanPower > 1e-7f) {
            observedPower += meanPower
            observedSamples++
            meanLoudness = asLufs((observedPower / observedSamples).toFloat())
        }
    }

    private fun pushLoudness(meanPower: Float) {
        loudness[loudHead] = (if (shortTermLufs.isFinite()) shortTermLufs else asLufs(meanPower)).coerceIn(-36f, 0f)
        loudHead = (loudHead + 1) % LOUD_SAMPLES
        loudCount = minOf(LOUD_SAMPLES, loudCount + 1)
        val count = minOf(loudCount, 40)
        if (count < 12) return
        var sum = 0f
        var max = 0f
        for (i in loudCount - count until loudCount) {
            val p = 10f.pow(loudnessAt(i) / 10f)
            sum += p
            max = maxOf(p, max)
        }
        dynamicRangeDb = 10f * log10(max / (sum / count))
    }

    private fun pushRhythmAndPitch(bass: Float) {
        val rise = (bass - lastBass).coerceAtLeast(0f)
        lastBass = bass
        bassFlux[fluxHead] = rise
        fluxHead = (fluxHead + 1) % bassFlux.size
        fluxCount = minOf(bassFlux.size, fluxCount + 1)
        fluxMean += (rise - fluxMean) * .05f
        if (rise > fluxMean * 1.8f + .03f && playbackNanos - lastBeat > 220_000_000L) {
            lastBeat = playbackNanos
            beat = 1f
        }
        if (dominantBand < 0) return
        for (i in 1 until BANDS - 1) {
            val pitch = pitchClass[i]
            if (pitch >= 0 && mono[i] >= mono[i - 1] && mono[i] > mono[i + 1]) {
                chroma[pitch] += fftMagnitude(mono[i])
            }
        }
        chromaFrames++
    }

    private fun estimateTempo() {
        if (fluxCount < 80) return
        var mean = 0f
        for (i in 0 until fluxCount) mean += fluxAt(i)
        mean /= fluxCount
        var energy = 0f
        for (i in 0 until fluxCount) {
            val x = fluxAt(i) - mean
            energy += x * x
        }
        energy /= fluxCount
        if (energy < 1e-6f) return
        for (lag in 4..17) {
            var score = 0f
            for (i in lag until fluxCount) score += (fluxAt(i) - mean) * (fluxAt(i - lag) - mean)
            tempoScores[lag] = score / ((fluxCount - lag) * energy)
        }
        var best = -1
        var bestScore = .18f
        for (lag in 5..16) {
            val score = tempoScores[lag]
            if (score < tempoScores[lag - 1] || score < tempoScores[lag + 1]) continue
            val bias = log2(8f / lag) / .8f
            val weighted = score * exp(-.5f * bias * bias)
            if (weighted > bestScore) {
                best = lag
                bestScore = weighted
            }
        }
        if (best < 0) return
        val a = tempoScores[best - 1]
        val b = tempoScores[best]
        val c = tempoScores[best + 1]
        val curvature = a - 2f * b + c
        val fraction = if (curvature < 0f) (.5f * (a - c) / curvature).coerceIn(-.5f, .5f) else 0f
        val estimate = 960f / (best + fraction)
        bpm = if (bpm > 0f && kotlin.math.abs(bpm - estimate) < 8f) bpm * .7f + estimate * .3f else estimate
    }

    private fun fluxAt(index: Int): Float =
        bassFlux[(fluxHead - fluxCount + index + bassFlux.size) % bassFlux.size]

    private fun estimateKey() {
        if (chromaFrames < 128) return
        var best = -2f
        var next = -2f
        var key = 0
        for (i in 0 until 24) {
            val score = keyMatch(i % 12, if (i < 12) majorProfile else minorProfile)
            if (score > best) {
                next = best
                best = score
                key = i
            } else {
                next = maxOf(next, score)
            }
        }
        keyText = if (best > .55f && best - next > .07f) keyNames[key] else MEASURING
    }

    private fun keyMatch(tonic: Int, profile: FloatArray): Float {
        var x = 0f
        var y = 0f
        var xx = 0f
        var yy = 0f
        var xy = 0f
        for (i in 0 until 12) {
            val a = chroma[(tonic + i) % 12]
            val b = profile[i]
            x += a
            y += b
            xx += a * a
            yy += b * b
            xy += a * b
        }
        val variance = (xx - x * x / 12f) * (yy - y * y / 12f)
        return if (variance > 0f) (xy - x * y / 12f) / sqrt(variance) else 0f
    }

    fun metric(index: Int): Float = when (index) {
        0 -> shortTermLufs
        1 -> momentaryLufs
        2 -> peakDb
        3 -> if (powerCount > 0) clipCount.toFloat() else Float.NaN
        4 -> lowBand * 100f
        5 -> midBand * 100f
        6 -> highBand * 100f
        7 -> brightness * 100f
        8 -> dynamicRangeDb
        9 -> correlation
        else -> if (dominantFreqHz > 0f) dominantFreqHz else Float.NaN
    }

    private fun List<Float>.levelAt(index: Int): Float {
        if (index >= size) return 0f
        val value = this[index]
        return if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    }

    private fun fftMagnitude(level: Float): Float = (25f.pow(level) - 1f) / 24f
    private fun asLufs(value: Float): Float = -0.691f + 10f * log10(value.coerceAtLeast(1e-7f))
    private fun meterLevel(value: Float): Float = ((10f * log10(value.coerceAtLeast(1e-7f)) + 54f) / 60f).coerceIn(0f, 1f)
    private fun eased(from: Float, to: Float, rise: Float, fall: Float): Float =
        from + (to - from) * if (to > from) rise else fall
}

private val majorProfile = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
private val minorProfile = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)
private val keyNames = arrayOf(
    "C 大调", "D♭ 大调", "D 大调", "E♭ 大调", "E 大调", "F 大调",
    "F♯ 大调", "G 大调", "A♭ 大调", "A 大调", "B♭ 大调", "B 大调",
    "C 小调", "C♯ 小调", "D 小调", "E♭ 小调", "E 小调", "F 小调",
    "F♯ 小调", "G 小调", "G♯ 小调", "A 小调", "B♭ 小调", "B 小调",
)

private val tickNames = arrayOf("30", "100", "200", "500", "1k", "2k", "5k", "10k")
private val tickPitches = floatArrayOf(30f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f).apply {
    for (i in indices) this[i] = ln(this[i] / 30f) / ln(16000f / 30f)
}
private val metricNames = arrayOf(
    "短期响度", "瞬时响度", "峰值 dB", "削波",
    "低频", "中频", "高频", "亮度",
    "动态 dB", "相关", "主频 Hz", "剩余",
)
private val meterNames = arrayOf("左", "右", "平衡", "宽度")

private class AnalysisPainter(
    widthPx: Float,
    heightPx: Float,
    private val density: Float,
    fontScale: Float,
    private val tablet: Boolean,
) {
    private val designHeight = if (tablet) 302f else 499f
    private val fitScale = ((heightPx / density).coerceAtLeast(120f) / designHeight).coerceIn(0.45f, 1.38f)
    private val drawScale = density * fitScale
    private val width = (widthPx / drawScale).coerceAtLeast(1f)
    private val textScale = fontScale.coerceIn(.85f, 1.2f)
    private val inset = if (tablet) 19f else 12f
    private val chartWidth = (width - inset * 2f) * if (tablet) .68f else 1f
    private val telemetryX = if (tablet) inset + chartWidth + 18f else inset
    private val telemetryWidth = (width - inset - telemetryX).coerceAtLeast(0f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pixelPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.SERIF
        fontFeatureSettings = "tnum"
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xDDF6EBD8.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.25f
        strokeJoin = Paint.Join.ROUND
    }
    private val bitmapTarget = RectF()
    private val lastGramColumn = Rect(GRAM_COLUMNS - 1, 0, GRAM_COLUMNS, GRAM_BINS)
    private val roundedClip = Path()
    private val line = Path()
    private val area = Path()
    private val number = CharArray(24)
    private var numberLength = 0

    fun draw(canvas: Canvas, history: AnalysisHistoryState, duration: Long, position: Long, paused: Boolean) {
        if (chartWidth <= 0f || telemetryWidth <= 0f) return
        canvas.save()
        canvas.scale(drawScale, drawScale)
        canvas.translate(inset, 0f)
        drawSpectrum(canvas, history)
        drawWaterfall(canvas, history)
        drawLoudness(canvas, history)
        canvas.translate(telemetryX - inset, if (tablet) 0f else 294f)
        drawTelemetry(canvas, history, duration, position)
        canvas.restore()

        if (paused) {
            canvas.save()
            canvas.scale(drawScale, drawScale)
            rect(canvas, 0f, 0f, width, designHeight, 0x59121216)
            roundRect(canvas, width / 2f - 25f, 8f, width / 2f + 25f, 27f, 9f, 0x33FFFFFF)
            text(canvas, "已暂停", width / 2f, 21f, 10f, 0xF1FFFFFF.toInt(), align = Paint.Align.CENTER)
            canvas.restore()
        }
    }

    private fun drawSpectrum(canvas: Canvas, history: AnalysisHistoryState) {
        header(canvas, "立体声频谱", "左 ▲ · 右 ▼", 21f)
        val balanceCenter = chartWidth * .5f + history.balance * chartWidth * .15f
        rect(canvas, balanceCenter - 4f, 25f, balanceCenter + 4f, 26f, 0x91F6EBD8.toInt())
        val count = if (tablet) BANDS else if (chartWidth < 320f) 48 else 54
        val slot = chartWidth / count
        val bar = slot * .62f
        val midY = 75f
        val maxHeight = 44f
        val segment = 3.5f
        val gap = 1.5f
        rect(canvas, 0f, midY - .25f, chartWidth, midY + .25f, 0x33FFFFFF)
        for (i in 0 until count) {
            val index = (i + .5f) * BANDS / count - .5f
            val x = i * slot + (slot - bar) / 2f
            drawLed(canvas, x, midY - 1f, bar, maxHeight, segment, gap,
                sample(history.left, index), sample(history.leftPeak, index), -1f)
            drawLed(canvas, x, midY + 1f, bar, maxHeight, segment, gap,
                sample(history.right, index), sample(history.rightPeak, index), 1f)
        }
        if (history.dominantBand >= 0) {
            val x = chartWidth * (history.dominantBand + .5f) / BANDS
            rect(canvas, x - 2f, 29f, x + 2f, 30f, 0xACE6CFAB.toInt())
        }
        for (i in tickNames.indices) {
            val x = chartWidth * tickPitches[i]
            rect(canvas, x, 121f, x + .5f, 124f, 0x59FFFFFF)
            text(canvas, tickNames[i], x, 135f, 8f, 0xA3F6EBD8.toInt(),
                align = if (i == 0) Paint.Align.LEFT else Paint.Align.CENTER)
        }
    }

    private fun drawLed(
        canvas: Canvas, x: Float, base: Float, width: Float, limit: Float,
        segment: Float, gap: Float, level: Float, peak: Float, direction: Float,
    ) {
        val height = (level.pow(1.3f) * limit).coerceAtLeast(.8f)
        val pitch = segment + gap
        var offset = 0f
        while (offset < height) {
            val end = minOf(offset + segment, height)
            val near = base + direction * offset
            val far = base + direction * end
            val alpha = (if (direction < 0f) 222f else 164f) * (.38f + .62f * level) *
                (1f - .43f * offset / limit)
            rect(canvas, x, minOf(near, far), x + width, maxOf(near, far), withAlpha(CREAM, alpha.toInt()))
            offset += pitch
        }
        val held = peak.pow(1.3f) * limit
        if (held > 2f) {
            val y = base + direction * (held + 1.6f)
            rect(canvas, x, y - .45f, x + width, y + .45f,
                if (direction < 0f) 0xE6F9EACD.toInt() else 0xB6E5D4BA.toInt())
        }
    }

    private fun drawWaterfall(canvas: Canvas, history: AnalysisHistoryState) {
        header(canvas, "频谱瀑布", "近 6 秒", 151f)
        val top = 157f
        val bottom = top + 56f
        openChart(canvas, top, bottom)
        val offset = chartWidth / GRAM_COLUMNS * history.gramPhase
        bitmapTarget.set(-offset, top, chartWidth - offset, bottom)
        canvas.drawBitmap(history.waterfallBitmap, null, bitmapTarget, pixelPaint)
        if (offset > 0f) {
            bitmapTarget.set(chartWidth - offset, top, chartWidth, bottom)
            canvas.drawBitmap(history.waterfallBitmap, lastGramColumn, bitmapTarget, pixelPaint)
        }
        for (i in 7 downTo 1 step 3) {
            val y = top + (1f - tickPitches[i]) * (bottom - top)
            rect(canvas, chartWidth - 4f, y, chartWidth, y + .5f, 0x70FFFFFF)
            text(canvas, tickNames[i], chartWidth - 6f, y + 2.5f, 8f, 0xCCF6EBD8.toInt(),
                align = Paint.Align.RIGHT)
        }
        canvas.restore()
    }

    private fun drawLoudness(canvas: Canvas, history: AnalysisHistoryState) {
        header(canvas, "响度", "短期 LUFS · 近 30 秒", 233f)
        val top = 239f
        val bottom = top + 52f
        openChart(canvas, top, bottom)
        val minus10 = loudY(-10f, top, bottom)
        val minus20 = loudY(-20f, top, bottom)
        dashed(canvas, minus10, 25f, 0x26FFFFFF)
        dashed(canvas, minus20, 25f, 0x26FFFFFF)
        text(canvas, "-10", 5f, minus10 + 2.5f, 8f, 0x9EF6EBD8.toInt())
        text(canvas, "-20", 5f, minus20 + 2.5f, 8f, 0x9EF6EBD8.toInt())
        val n = history.loudCount
        if (n >= 2) {
            val step = chartWidth / (LOUD_SAMPLES - 1)
            val x0 = chartWidth - (n - 1 + history.loudPhase) * step
            val y0 = loudY(history.loudnessAt(0), top, bottom)
            line.rewind()
            area.rewind()
            line.moveTo(x0, y0)
            area.moveTo(x0, bottom)
            area.lineTo(x0, y0)
            for (i in 1 until n) {
                val x = x0 + i * step
                val y = loudY(history.loudnessAt(i), top, bottom)
                line.lineTo(x, y)
                area.lineTo(x, y)
            }
            val lastY = loudY(history.loudnessAt(n - 1), top, bottom)
            line.lineTo(chartWidth, lastY)
            area.lineTo(chartWidth, lastY)
            area.lineTo(chartWidth, bottom)
            area.close()
            paint.color = 0x23F6EBD8
            canvas.drawPath(area, paint)
            canvas.drawPath(line, linePaint)
            if (history.meanLoudness.isFinite()) {
                dashed(canvas, loudY(history.meanLoudness, top, bottom), 0f, 0x94E6CFAB.toInt())
            }
        }
        canvas.restore()
    }

    private fun drawTelemetry(canvas: Canvas, history: AnalysisHistoryState, duration: Long, position: Long) {
        val half = telemetryWidth / 2f
        text(canvas, "速度", 0f, 21f, 11f, 0xBDF6EBD8.toInt())
        paint.color = withAlpha(CREAM, (68f + 187f * history.beat).toInt())
        canvas.drawCircle(30f, 17f, 2.2f, paint)
        text(canvas, "调性", half, 21f, 11f, 0xBDF6EBD8.toInt())
        if (history.bpm > 0f) {
            numberLength = 0
            append('≈')
            appendInteger(history.bpm.roundToInt().toLong())
            append(' ')
            append('B')
            append('P')
            append('M')
            drawNumber(canvas, 0f, 46f, 18f, half - 5f)
        } else {
            text(canvas, MEASURING, 0f, 44f, 12f, 0xA6F6EBD8.toInt(), maxWidth = half - 5f)
        }
        text(canvas, history.keyText, half, 44f, if (history.keyText == MEASURING) 12f else 15f,
            if (history.keyText == MEASURING) 0xA6F6EBD8.toInt() else CREAM, maxWidth = half)

        val meterTop = if (tablet) 70f else 63f
        val meterStep = if (tablet) 20f else 14f
        for (i in meterNames.indices) {
            val y = meterTop + i * meterStep
            text(canvas, meterNames[i], 0f, y + 3f, 10f, 0xBDF6EBD8.toInt())
            drawMeter(canvas, y, i, history)
        }

        val valueTop = if (tablet) 164f else 132f
        val rowStep = if (tablet) 48f else 28f
        val cell = telemetryWidth / 4f
        for (i in metricNames.indices) {
            val x = (i % 4) * cell
            val y = valueTop + i / 4 * rowStep
            if (i == 11) {
                formatRemaining(duration, position)
            } else {
                formatMetric(i, history.metric(i))
            }
            drawNumber(canvas, x, y, if (tablet) 17f else 14f, cell - 3f)
            text(canvas, metricNames[i], x, y + if (tablet) 15f else 11f,
                9f, 0xA6F6EBD8.toInt(), maxWidth = cell - 3f)
        }
    }

    private fun drawMeter(canvas: Canvas, y: Float, index: Int, history: AnalysisHistoryState) {
        val x = 35f
        val available = (telemetryWidth - x - 3f).coerceAtLeast(0f)
        val end = x + available
        roundRect(canvas, x, y - .85f, end, y + .85f, .85f, 0x36FFFFFF)
        if (index == 2) {
            val center = x + available * .5f
            rect(canvas, center - .3f, y - 3.5f, center + .3f, y + 3.5f, 0x5EFFFFFF)
            val dot = center + available * (history.balance * 2.5f).coerceIn(-1f, 1f) * .46f
            paint.color = 0x26FFE0A7
            canvas.drawCircle(dot, y, 4.3f, paint)
            paint.color = CREAM
            canvas.drawCircle(dot, y, 2.35f, paint)
        } else {
            val fill = when (index) {
                0 -> history.leftMeter
                1 -> history.rightMeter
                else -> history.stereoWidth
            }
            if (fill > 0f) roundRect(canvas, x, y - .95f, x + available * fill, y + .95f, .95f, CREAM)
            val hold = when (index) {
                0 -> history.leftHold
                1 -> history.rightHold
                else -> 0f
            }
            if (hold > .01f) {
                val peak = x + available * hold
                rect(canvas, peak - .45f, y - 3.5f, peak + .45f, y + 3.5f, 0xFFFBE5BB.toInt())
            }
        }
    }

    private fun formatMetric(index: Int, value: Float) {
        numberLength = 0
        if (!value.isFinite()) {
            append('-')
            append('-')
            return
        }
        if (index <= 3 || index in 8..10) append('≈')
        when (index) {
            0, 1, 2, 8 -> appendDecimal(value, 10)
            9 -> appendDecimal(value, 100)
            10 -> if (value >= 1000f) {
                appendDecimal(value / 1000f, 10)
                append('k')
            } else {
                appendInteger(value.roundToInt().toLong())
            }
            else -> appendInteger(value.roundToInt().toLong())
        }
    }

    private fun formatRemaining(duration: Long, position: Long) {
        numberLength = 0
        if (duration <= 0L) {
            append('-')
            append('-')
            return
        }
        val seconds = (duration - position.coerceIn(0L, duration)) / 1000L
        append('-')
        appendInteger(seconds / 60L)
        append(':')
        append(('0'.code + (seconds / 10 % 6).toInt()).toChar())
        append(('0'.code + (seconds % 10).toInt()).toChar())
    }

    private fun appendDecimal(value: Float, scale: Int) {
        val scaled = (kotlin.math.abs(value) * scale).roundToInt()
        if (value < 0f && scaled > 0) append('-')
        appendInteger((scaled / scale).toLong())
        append('.')
        if (scale == 100) append(('0'.code + scaled / 10 % 10).toChar())
        append(('0'.code + scaled % 10).toChar())
    }

    private fun appendInteger(value: Long) {
        val start = numberLength
        var remaining = value
        do {
            append(('0'.code + (remaining % 10L).toInt()).toChar())
            remaining /= 10L
        } while (remaining != 0L)
        var end = numberLength - 1
        for (i in start until (start + numberLength) / 2) {
            val digit = number[i]
            number[i] = number[end]
            number[end--] = digit
        }
    }

    private fun append(char: Char) {
        number[numberLength++] = char
    }

    private fun drawNumber(canvas: Canvas, x: Float, y: Float, size: Float, maxWidth: Float) {
        textPaint.color = CREAM
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = size * textScale
        val measured = textPaint.measureText(number, 0, numberLength)
        if (measured > maxWidth && maxWidth > 0f) textPaint.textSize *= maxWidth / measured
        canvas.drawText(number, 0, numberLength, x, y, textPaint)
    }

    private fun header(canvas: Canvas, label: String, note: String, y: Float) {
        text(canvas, label, 0f, y, 11f, 0xC9F6EBD8.toInt(), maxWidth = chartWidth * .45f)
        text(canvas, note, chartWidth, y, 9f, 0xA6F6EBD8.toInt(), maxWidth = chartWidth * .55f,
            align = Paint.Align.RIGHT)
    }

    private fun text(
        canvas: Canvas, label: String, x: Float, y: Float, size: Float, color: Int,
        maxWidth: Float = Float.POSITIVE_INFINITY, align: Paint.Align = Paint.Align.LEFT,
    ) {
        textPaint.color = color
        textPaint.textAlign = align
        textPaint.textSize = size * textScale
        val measured = if (maxWidth.isFinite()) textPaint.measureText(label) else 0f
        if (measured > maxWidth && maxWidth > 0f) textPaint.textSize *= maxWidth / measured
        canvas.drawText(label, x, y, textPaint)
    }

    private fun openChart(canvas: Canvas, top: Float, bottom: Float) {
        roundRect(canvas, 0f, top, chartWidth, bottom, 5f, 0x20000000)
        roundRect(canvas, 0f, top, chartWidth, bottom, 5f, 0x0BFFFFFF)
        roundedClip.rewind()
        roundedClip.addRoundRect(0f, top, chartWidth, bottom, 5f, 5f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(roundedClip)
    }

    private fun dashed(canvas: Canvas, y: Float, start: Float, color: Int) {
        var x = start
        while (x < chartWidth) {
            rect(canvas, x, y, minOf(x + 2.5f, chartWidth), y + .5f, color)
            x += 5f
        }
    }

    private fun rect(canvas: Canvas, x: Float, y: Float, right: Float, bottom: Float, color: Int) {
        paint.color = color
        canvas.drawRect(x, y, right, bottom, paint)
    }

    private fun roundRect(canvas: Canvas, x: Float, y: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        paint.color = color
        canvas.drawRoundRect(x, y, right, bottom, radius, radius, paint)
    }

    private fun loudY(level: Float, top: Float, bottom: Float): Float =
        bottom - 4f - ((level + 36f) / 36f).coerceIn(0f, 1f) * (bottom - top - 8f)

    private fun sample(bands: FloatArray, index: Float): Float {
        val i = index.toInt()
        val next = minOf(i + 1, bands.lastIndex)
        return bands[i] + (bands[next] - bands[i]) * (index - i)
    }

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)
}
