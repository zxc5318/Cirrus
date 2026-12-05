package com.cloudy.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.input.key.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import com.cloudy.android.model.CoverPaletteColors
import com.cloudy.android.model.GlassStyle
import kotlinx.coroutines.launch

data class CloudyGlassMaterial(val style: GlassStyle = GlassStyle.LIQUID, val opacity: Float = .72f)
val LocalCloudyGlass = staticCompositionLocalOf { CloudyGlassMaterial() }
// Live drag preview reaches every surface before the persisted setting is committed.
val LocalCloudyGlassOpacity = staticCompositionLocalOf<(Float) -> Unit> { {} }
private val LocalCloudySheetDismiss = staticCompositionLocalOf<(() -> Unit)?> { null }
val LocalCoverPalette = staticCompositionLocalOf { CoverPaletteColors() }
val CloudyPaneEase = CubicBezierEasing(.22f, .8f, .24f, 1f)

/** A full-window host keeps glass in the same window coordinates as its recorded scene.
 * Only its compositor layer moves: scroll clips and content are measured at their final size.
 */
@Composable
fun CloudyGlassSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val paneBackdrop = LocalGlassPaneBackdrop.current ?: LocalGlassBackdrop.current
    val progress = remember { Animatable(0f) }
    val drag = remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val dismiss = {
        if (!closing) {
            closing = true
            scope.launch {
                progress.animateTo(0f, tween(280, easing = CloudyPaneEase))
                latestDismiss()
            }
        }
    }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(280, easing = CloudyPaneEase)) }
    Dialog(onDismissRequest = { dismiss() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        val dialogView = LocalView.current
        SideEffect { (dialogView.parent as? DialogWindowProvider)?.window?.setDimAmount(0f) }
        CompositionLocalProvider(LocalGlassBackdrop provides paneBackdrop) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.matchParentSize().graphicsLayer { alpha = progress.value }
                    .background(Color.Black.copy(alpha = .24f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { dismiss() })
                LiquidGlassSurface(
                    modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding().imePadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 640.dp).fillMaxWidth()
                        .fillMaxHeight(.88f).wrapContentHeight(Alignment.Bottom)
                        .graphicsLayer {
                            val k = progress.value
                            alpha = k
                            scaleX = .92f + .08f * k; scaleY = scaleX
                            translationY = 28.dp.toPx() * (1f - k) + drag.floatValue
                            shadowElevation = 18.dp.toPx()
                        },
                    shape = RoundedCornerShape(26.dp), cornerRadius = 26.dp, glRefract = true,
                ) {
                    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                        Box(Modifier.fillMaxWidth().height(28.dp).pointerInput(closing) {
                            detectVerticalDragGestures(
                                onVerticalDrag = { change, dy -> change.consume(); drag.floatValue = (drag.floatValue + dy).coerceAtLeast(0f) },
                                onDragEnd = {
                                    if (drag.floatValue > 56.dp.toPx()) dismiss()
                                    else scope.launch {
                                        val settle = Animatable(drag.floatValue)
                                        settle.animateTo(0f, tween(200, easing = CloudyPaneEase)) { drag.floatValue = value }
                                    }
                                },
                                onDragCancel = { drag.floatValue = 0f },
                            )
                        }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(32.dp, 4.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .18f)))
                        }
                        CompositionLocalProvider(LocalCloudySheetDismiss provides { dismiss() }) { content() }
                    }
                }
            }
        }
    }
}

/** Shared inset group, with one quiet hairline between settings rows. */
@Composable
fun CloudyInsetGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    LiquidGlassSurface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), cornerRadius = 20.dp) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), content = content)
    }
}

@Composable
fun <T> CloudySegmentedControl(values: List<T>, selected: T, label: (T) -> String,
    onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    if (values.isEmpty()) return
    val glass = LocalCloudyGlass.current
    val index by animateFloatAsState(values.indexOf(selected).coerceAtLeast(0).toFloat(),
        spring(dampingRatio = .88f, stiffness = 460f), label = "segment position")
    val isDark = MaterialTheme.colorScheme.surface.luminance() <= .5f
    val pillFill = when (glass.style) {
        com.cloudy.android.model.GlassStyle.LIQUID ->
            if (isDark) Color.White.copy(alpha = .16f) else Color.White.copy(alpha = .78f)
        com.cloudy.android.model.GlassStyle.FROSTED ->
            if (isDark) Color.White.copy(alpha = .14f) else MaterialTheme.colorScheme.primary.copy(alpha = .14f)
        com.cloudy.android.model.GlassStyle.SOLID ->
            MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) .24f else .16f)
    }
    val pillBorder = when (glass.style) {
        com.cloudy.android.model.GlassStyle.LIQUID -> Color.White.copy(alpha = if (isDark) .32f else .85f)
        com.cloudy.android.model.GlassStyle.FROSTED -> Color.White.copy(alpha = if (isDark) .18f else .45f)
        com.cloudy.android.model.GlassStyle.SOLID -> Color.Transparent
    }
    LiquidGlassSurface(modifier = modifier, shape = CircleShape, isBar = true) {
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup().padding(3.dp)) {
            val cell = maxWidth / values.size
            Box(Modifier.offset { IntOffset((cell.toPx() * index).roundToInt(), 0) }
                .width(cell).height(36.dp).padding(1.dp)
                .clip(CircleShape)
                .background(pillFill)
                .then(if (pillBorder != Color.Transparent) Modifier.border(.75.dp, pillBorder, CircleShape) else Modifier))
            Row(Modifier.fillMaxWidth()) {
                values.forEach { value ->
                    val chosen = value == selected
                    Box(Modifier.weight(1f).clip(CircleShape)
                        .selectable(chosen, role = Role.Tab, onClick = { onSelect(value) })
                        .heightIn(min = 36.dp).padding(horizontal = 4.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(label(value), color = if (chosen) (if (isDark) Color.White else MaterialTheme.colorScheme.primary) else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Shared glass capsule for both actions and choices (lightweight optical glass to keep RenderThread fast). */
@Composable
fun CloudyGlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    selected: Boolean = false, content: @Composable RowScope.() -> Unit) {
    LiquidGlassSurface(modifier = modifier.clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = CircleShape, isBar = true, lightweight = true) {
        Row(Modifier.background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .16f) else Color.Transparent)
            .heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .38f)) { content() }
        }
    }
}

@Composable
fun CloudyChoiceChip(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    label: @Composable () -> Unit) {
    LiquidGlassSurface(modifier = modifier.clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = CircleShape, isBar = true, lightweight = true) {
        Box(Modifier.background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .16f) else Color.Transparent)
            .heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) { label() }
        }
    }
}

/** 48 × 28 visual track inside a 48dp accessible touch target. */
@Composable
fun CloudySwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val position by animateFloatAsState(if (checked) 1f else 0f,
        spring(dampingRatio = .82f, stiffness = 520f), label = "switch thumb")
    val track by animateColorAsState(if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .16f),
        tween(200, easing = CloudyPaneEase), label = "switch track")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier.size(52.dp, 48.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(48.dp, 28.dp).clip(CircleShape).background(track.copy(alpha = track.alpha * if (enabled) 1f else .4f))) {
            Box(Modifier.offset { IntOffset((2.dp.toPx() + 20.dp.toPx() * if (rtl) 1f - position else position).roundToInt(), 2.dp.roundToPx()) }
                .size(24.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape))
        }
    }
}

/** Hand-drawn slider; tap, scrub, cancellation and accessibility share one value path. */
@Composable
fun CloudySlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f, enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null) {
    val start = valueRange.start
    val span = (valueRange.endInclusive - start).coerceAtLeast(.0001f)
    val safe = if (value.isFinite()) value.coerceIn(start, valueRange.endInclusive) else start
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var pressed by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(safe) }
    val scale by animateFloatAsState(if (pressed) 1.10f else 1f, spring(dampingRatio = .8f, stiffness = 600f), label = "slider press")
    val accent = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .35f)
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = .12f)
    BoxWithConstraints(modifier.heightIn(min = 44.dp).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(safe, valueRange)
        if (!enabled) disabled() else setProgress { requested ->
            change(requested.coerceIn(start, valueRange.endInclusive)); finished?.invoke(); true
        }
    }.onKeyEvent { event ->
        if (!enabled || event.type != KeyEventType.KeyDown) false else {
            val direction = when (event.key) {
                Key.DirectionRight -> if (rtl) -1 else 1
                Key.DirectionLeft -> if (rtl) 1 else -1
                Key.DirectionUp -> 1
                Key.DirectionDown -> -1
                else -> 0
            }
            if (direction == 0) false else {
                change((safe + direction * span / 20f).coerceIn(start, valueRange.endInclusive)); finished?.invoke(); true
            }
        }
    }.focusable(enabled).pointerInput(enabled, valueRange, rtl) {
        if (!enabled) return@pointerInput
        val inset = 12.dp.toPx()
        fun update(x: Float) {
            val fraction = ((x - inset) / (size.width - inset * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
            dragValue = start + (if (rtl) 1f - fraction else fraction) * span
            change(dragValue)
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            pressed = true
            update(down.position.x)
            down.consume()
            try {
                do {
                    val event = awaitPointerEvent()
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (pointer.isConsumed) break
                    update(pointer.position.x)
                    pointer.consume()
                } while (pointer.pressed)
            } finally {
                pressed = false
                finished?.invoke()
            }
        }
    }) {
        val fraction = ((if (pressed) dragValue else safe) - start) / span
        Canvas(Modifier.fillMaxWidth().height(44.dp)) {
            val left = 12.dp.toPx()
            val right = (size.width - left).coerceAtLeast(left)
            val x = left + (right - left) * if (rtl) 1f - fraction else fraction
            drawLine(track, Offset(left, center.y), Offset(right, center.y), 4.dp.toPx(), StrokeCap.Round)
            drawLine(accent, Offset(if (rtl) right else left, center.y), Offset(x, center.y), 4.dp.toPx(), StrokeCap.Round)
        }
        Box(Modifier.offset { IntOffset(((maxWidth.toPx() - 24.dp.toPx()).coerceAtLeast(0f) * if (rtl) 1f - fraction else fraction).roundToInt(), 10.dp.roundToPx()) }
            .size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(3.dp, CircleShape).background(Color.White, CircleShape))
    }
}

/** BasicTextField keeps IME/password behavior without Material's outlined chrome. */
@Composable
fun CloudyGlassTextField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, singleLine: Boolean = false, minLines: Int = 1, maxLines: Int = Int.MAX_VALUE,
    placeholder: (@Composable () -> Unit)? = null, label: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(16.dp),
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default) {
    LiquidGlassSurface(modifier = modifier, shape = shape, cornerRadius = 16.dp, isBar = true) {
        BasicTextField(value, onValueChange, Modifier.fillMaxWidth().heightIn(min = 44.dp), enabled = enabled,
            singleLine = singleLine, minLines = minLines, maxLines = maxLines,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = textColor.copy(alpha = if (enabled) 1f else .45f)),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            decorationBox = { input ->
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) { leadingIcon?.invoke() }
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty()) CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                            (placeholder ?: label)?.invoke()
                        }
                        input()
                    }
                    trailingIcon?.invoke()
                }
            })
    }
}

@Composable
fun CloudySheetHeader(title: String, subtitle: String? = null, onClose: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (onClose != null) CloudyGlassButton(LocalCloudySheetDismiss.current ?: onClose) { Icon(Icons.Default.Close, "关闭", Modifier.size(16.dp)) }
    }
}

/** The stage and its floating panels always read in white over the live backdrop. */
@Composable
fun CloudyOnDark(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(
        surface = Color(0xFF1C1C22), onSurface = Color.White,
        onSurfaceVariant = Color.White.copy(alpha = .64f),
        background = Color(0xFF101016), onBackground = Color.White,
    )) { CompositionLocalProvider(LocalContentColor provides Color.White, content = content) }
}
