package com.cloudy.android.ui.nowplaying

import com.cloudy.android.ui.components.*
import com.cloudy.android.ui.components.CloudyGlassSheet
import com.cloudy.android.ui.components.CloudyChoiceChip
import com.cloudy.android.ui.components.CloudySegmentedControl
import com.cloudy.android.ui.components.CloudySlider
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.cloudy.android.model.AudioEffectsState
import com.cloudy.android.model.EqPreset
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioEffectsSheet(state: AudioEffectsState, onUpdate: ((AudioEffectsState) -> AudioEffectsState) -> Unit, onDismiss: () -> Unit) {
    CloudyGlassSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CloudySheetHeader("声音实验室", "十段均衡器与空间音效", onDismiss)
            EffectToggle("均衡器", state.enabled) { enabled -> onUpdate { it.copy(enabled = enabled) } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EqPreset.entries.forEach { preset -> CloudyChoiceChip(state.preset == preset, {
                    onUpdate { it.copy(preset = preset, bandsDb = preset.bands) }
                }, label = { Text(preset.label) }) }
            }
            Text("十段均衡器 · −12 至 +12 dB", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth().height(220.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                AudioEffectsState.BAND_LABELS.forEachIndexed { index, label ->
                    val value = state.bandsDb.getOrElse(index) { 0f }.let { if (it.isFinite()) it.coerceIn(-12f, 12f) else 0f }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${value.roundToInt()}", style = MaterialTheme.typography.labelSmall)
                        VerticalEqSlider(value, state.enabled, "$label Hz", Modifier.weight(1f).fillMaxWidth()) { db ->
                            onUpdate { current -> current.copy(bandsDb = List(10) { band ->
                                if (band == index) db else current.bandsDb.getOrElse(band) { 0f }
                            }) }
                        }
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            EffectSlider("低音增强", state.bassBoost) { value -> onUpdate { it.copy(bassBoost = value) } }
            EffectSlider("360° 空间环绕", state.spatial360) { value -> onUpdate { it.copy(spatial360 = value) } }
            EffectToggle("8D 自动声像", state.enable8DPan) { value -> onUpdate { it.copy(enable8DPan = value) } }
            EffectSlider("混响", state.reverbLevel) { value -> onUpdate { it.copy(reverbLevel = value) } }
            EffectToggle("响度标准化", state.loudnessNormalize) { value -> onUpdate { it.copy(loudnessNormalize = value) } }
            Text("播放速度", style = MaterialTheme.typography.titleMedium)
            CloudySegmentedControl(listOf(.75f, 1f, 1.25f, 1.5f), state.playbackSpeed, { "${it}x" }, { speed ->
                onUpdate { it.copy(playbackSpeed = speed) }
            })
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun VerticalEqSlider(value: Float, enabled: Boolean, label: String, modifier: Modifier, onChange: (Float) -> Unit) {
    val latest by rememberUpdatedState(onChange)
    val color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.3f)
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Canvas(modifier.semantics {
        contentDescription = label
        stateDescription = "${value.roundToInt()} dB"
        progressBarRangeInfo = ProgressBarRangeInfo(value, -12f..12f)
        if (enabled) setProgress { latest(it.coerceIn(-12f, 12f)); true } else disabled()
    }.pointerInput(enabled) {
        if (enabled) detectTapGestures { at -> latest((12f - (at.y - 10.dp.toPx()) / (size.height - 20.dp.toPx()).coerceAtLeast(1f) * 24f).coerceIn(-12f, 12f)) }
    }.pointerInput(enabled) {
        if (enabled) detectDragGestures(onDragStart = { at -> latest((12f - (at.y - 10.dp.toPx()) / (size.height - 20.dp.toPx()).coerceAtLeast(1f) * 24f).coerceIn(-12f, 12f)) }) { change, _ ->
            change.consume(); latest((12f - (change.position.y - 10.dp.toPx()) / (size.height - 20.dp.toPx()).coerceAtLeast(1f) * 24f).coerceIn(-12f, 12f))
        }
    }) {
        val x = size.width / 2
        val y = size.height * (12f - value) / 24f
        val inset = 10.dp.toPx()
        val ySafe = inset + (size.height - inset * 2) * (12f - value) / 24f
        drawLine(track, Offset(x, inset), Offset(x, size.height - inset), 4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(color, Offset(x, size.height / 2), Offset(x, ySafe), 4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(androidx.compose.ui.graphics.Color.Black.copy(alpha = .12f), 9.dp.toPx(), Offset(x, ySafe + 1.dp.toPx()))
        drawCircle(androidx.compose.ui.graphics.Color.White, 8.dp.toPx(), Offset(x, ySafe))
    }
}

@Composable
private fun EffectToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); CloudySwitch(checked, onChange)
    }
}

@Composable
private fun EffectSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    val safe = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    Text("$label · ${(safe * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
    CloudySlider(safe, onChange, modifier = Modifier.semantics { contentDescription = label })
}
