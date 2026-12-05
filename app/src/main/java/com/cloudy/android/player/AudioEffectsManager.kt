@file:Suppress("DEPRECATION")

package com.cloudy.android.player

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import com.cloudy.android.model.AudioEffectsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** Call from the main thread; unsupported effects never prevent playback. */
class AudioEffectsManager(
    private val onReverbChanged: (effectId: Int, sendLevel: Float) -> Unit = { _, _ -> },
    private val onPlaybackSpeed: (Float) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sessionId = 0
    private var state = AudioEffectsState()
    private var processing: Processing? = null
    private var equalizer: Equalizer? = null
    private var bass: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var reverb: PresetReverb? = null
    private var panJob: Job? = null

    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId == sessionId && audioSessionId > 0) return
        detach()
        sessionId = audioSessionId.coerceAtLeast(0)
        if (sessionId == 0) return
        if (Build.VERSION.SDK_INT >= 28) processing = safely { ModernProcessing(sessionId) }
        if (processing == null) equalizer = safely { Equalizer(0, sessionId) }
        bass = safely { BassBoost(0, sessionId) }
        virtualizer = safely { Virtualizer(0, sessionId) }
        // PresetReverb is an auxiliary effect on session 0, routed to this player's aux input.
        reverb = safely { PresetReverb(0, 0) }
        applyState(state)
    }

    fun applyState(state: AudioEffectsState) {
        this.state = state
        safely { onPlaybackSpeed(if (state.enabled) finite(state.playbackSpeed, 1f).coerceIn(.5f, 2f) else 1f) }
        val processor = processing
        if (processor != null && safely { processor.apply(state); true } != true) {
            safely { processor.release() }
            processing = null
            if (sessionId > 0) equalizer = safely { Equalizer(0, sessionId) }
        }
        equalizer?.let { eq -> safely {
            val range = eq.bandLevelRange
            for (band in 0 until eq.numberOfBands.toInt()) {
                val frequency = eq.getCenterFreq(band.toShort()) / 1000f
                val gain = interpolate(frequency, state.bandsDb)
                eq.setBandLevel(band.toShort(), (gain * 100).toInt()
                    .coerceIn(range[0].toInt(), range[1].toInt()).toShort())
            }
            eq.enabled = state.enabled
        } }
        bass?.let { effect -> safely {
            effect.setStrength((unit(state.bassBoost) * 1000).toInt().toShort())
            effect.enabled = state.enabled && unit(state.bassBoost) > 0f
        } }
        virtualizer?.let { effect -> safely {
            effect.setStrength((unit(state.spatial360) * 1000).toInt().toShort())
            effect.enabled = state.enabled && (unit(state.spatial360) > 0f || state.enable8DPan)
        } }
        reverb?.let { effect -> safely {
            val level = unit(state.reverbLevel)
            effect.preset = when {
                level == 0f -> PresetReverb.PRESET_NONE
                level < .34f -> PresetReverb.PRESET_SMALLROOM
                level < .67f -> PresetReverb.PRESET_MEDIUMROOM
                else -> PresetReverb.PRESET_LARGEHALL
            }
            effect.enabled = state.enabled && level > 0f
            onReverbChanged(if (effect.enabled) effect.id else 0, if (effect.enabled) level * .65f else 0f)
        } }
        panJob?.cancel()
        panJob = null
        safely { processing?.pan(0f) }
        if (state.enabled && state.enable8DPan && sessionId > 0) {
            panJob = scope.launch {
                val start = SystemClock.elapsedRealtime()
                while (isActive) {
                    val periodSeconds = 16.0 - 12.0 * unit(state.spatial360)
                    val phase = (SystemClock.elapsedRealtime() - start) / 1000.0 * 2 * Math.PI / periodSeconds
                    val pan = sin(phase).toFloat() * .7f
                    safely { processing?.pan(pan) }
                    // Hardware-EQ devices cannot expose stereo balance; gently orbit virtualizer width.
                    virtualizer?.let { effect -> safely {
                        effect.setStrength(((.35f + .3f * sin(phase).toFloat()) * 1000).toInt().toShort())
                    } }
                    delay(40)
                }
            }
        }
    }

    fun release() {
        detach()
        scope.cancel()
    }

    private fun detach() {
        panJob?.cancel()
        panJob = null
        safely { onReverbChanged(0, 0f) }
        safely { processing?.release() }
        processing = null
        listOf<AudioEffect?>(equalizer, bass, virtualizer, reverb).forEach { safely { it?.release() } }
        equalizer = null; bass = null; virtualizer = null; reverb = null
        sessionId = 0
    }

    private interface Processing {
        fun apply(state: AudioEffectsState)
        fun pan(value: Float)
        fun release()
    }

    @RequiresApi(28)
    private class ModernProcessing(session: Int) : Processing {
        private val effect: DynamicsProcessing
        private var inputGain = 0f

        init {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2, true, 10, false, 0, false, 0, true
            ).build()
            effect = DynamicsProcessing(0, session, config)
        }

        override fun apply(state: AudioEffectsState) {
            val eq = DynamicsProcessing.Eq(true, state.enabled, 10)
            val frequencies = AudioEffectsState.BAND_FREQUENCIES_HZ
            for (i in frequencies.indices) {
                // DynamicsProcessing uses band upper edges, whereas Cloudy stores band centers.
                val upperEdge = if (i == frequencies.lastIndex) 24000f
                    else sqrt(frequencies[i].toDouble() * frequencies[i + 1]).toFloat()
                eq.setBand(i, DynamicsProcessing.EqBand(true, upperEdge, gainAt(state.bandsDb, i)))
            }
            effect.setPreEqAllChannelsTo(eq)
            // A linked peak limiter evens dynamics; this is not file-level ReplayGain analysis.
            effect.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(
                true, state.enabled && state.loudnessNormalize, 0, 5f, 100f, 10f, -3f, 0f
            ))
            inputGain = if (state.enabled) -(state.bandsDb.maxOfOrNull { finite(it) } ?: 0f).coerceIn(0f, 12f) else 0f
            effect.setInputGainAllChannelsTo(inputGain)
            effect.enabled = state.enabled
        }

        override fun pan(value: Float) {
            val pan = value.coerceIn(-.9f, .9f)
            effect.setInputGainbyChannel(0, inputGain + 20f * log10(1f - pan.coerceAtLeast(0f)))
            effect.setInputGainbyChannel(1, inputGain + 20f * log10(1f + pan.coerceAtMost(0f)))
        }

        override fun release() = effect.release()
    }

    private companion object {
        fun finite(value: Float, fallback: Float = 0f) = if (value.isFinite()) value else fallback
        fun unit(value: Float) = finite(value).coerceIn(0f, 1f)
        fun gainAt(curve: List<Float>, index: Int) = finite(curve.getOrElse(index) { 0f }).coerceIn(-12f, 12f)
        fun interpolate(frequency: Float, curve: List<Float>): Float {
            val frequencies = AudioEffectsState.BAND_FREQUENCIES_HZ
            if (frequency <= frequencies.first()) return gainAt(curve, 0)
            if (frequency >= frequencies.last()) return gainAt(curve, frequencies.lastIndex)
            val upper = frequencies.indexOfFirst { it > frequency }
            val lower = upper - 1
            val weight = (ln(frequency / frequencies[lower]) / ln(frequencies[upper].toFloat() / frequencies[lower])).coerceIn(0f, 1f)
            return gainAt(curve, lower) * (1f - weight) + gainAt(curve, upper) * weight
        }
        inline fun <T> safely(block: () -> T): T? = try { block() } catch (_: RuntimeException) { null }
    }
}
