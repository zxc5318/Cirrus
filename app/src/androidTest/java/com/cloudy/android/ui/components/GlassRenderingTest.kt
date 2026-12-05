package com.cloudy.android.ui.components

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class GlassRenderingTest {
    @get:Rule val ui = createComposeRule()

    // A pure Tint shader never changed when page artwork changed behind a floating control.
    @Test fun capsulesSampleLivePageAndExcludeEachOther() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val green = mutableStateOf(false)
        ui.setContent {
            val source = rememberGlassBackdrop()
            CompositionLocalProvider(LocalGlassBackdrop provides source) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize()) {
                        Canvas(Modifier.fillMaxSize().glassBackdropSource(source, Color.White)) {
                            drawRect(if (green.value) Color.Green else Color.Blue)
                            for (i in 0..30) drawRect(Color.Red, Offset(i * 24.dp.toPx(), 0f),
                                Size(4.dp.toPx(), size.height))
                        }
                        Column(Modifier.align(Alignment.Center), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(2) { i -> LiquidGlassSurface(isBar = true, shape = CircleShape,
                                modifier = Modifier.size(300.dp, 64.dp).testTag("bar$i")) { }
                            }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        val blue = ui.onNodeWithTag("bar0").captureToImage().toPixelMap()
        val before = blue[blue.width / 2, blue.height / 2]
        ui.runOnIdle { green.value = true }
        ui.waitForIdle()
        repeat(2) { i ->
            val image = ui.onNodeWithTag("bar$i").captureToImage().toPixelMap()
            val after = image[image.width / 2, image.height / 2]
            assertTrue("Capsule $i must refract the updated green page", after.green > before.green + .1f)
            assertTrue("Old blue must not remain in a recursive capture", after.blue < before.blue - .1f)
        }
    }

    // The old 36dp bezel produced a dark rectangular band even on a uniform light card.
    @Test fun contentPanelsHaveNoThickToneStepInEitherTheme() {
        val dark = mutableStateOf(false)
        ui.setContent {
            MaterialTheme(colorScheme = if (dark.value) darkColorScheme() else lightColorScheme()) {
                LiquidGlassSurface(modifier = Modifier.size(300.dp, 200.dp).testTag("panel")) { }
            }
        }
        for (theme in listOf(false, true)) {
            ui.runOnIdle { dark.value = theme }
            val pixels = ui.onNodeWithTag("panel").captureToImage().toPixelMap()
            val rim = pixels[pixels.width / 2, pixels.height / 10]
            val center = pixels[pixels.width / 2, pixels.height / 2]
            assertTrue("No discontinuous grey backing band", kotlin.math.abs(rim.red - center.red) < .10f)
        }
    }
}
