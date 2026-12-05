package com.cloudy.android.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.cloudy.android.model.*
import com.cloudy.android.ui.components.CloudyBackdrop
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** Real HWUI/AGSL rendering and touch regressions; no network or music account is needed. */
class StageRenderingTest {
    @get:Rule val ui = createComposeRule()
    private val lines = (0..29).map { i ->
        val text = "第%02d句 歌词仍然清晰可读".format(i)
        LyricLine(i * 10000L, 10000, text, "Translation $i remains readable", words = text.mapIndexed { j, c ->
            LyricWord(i * 10000L + j * 400, 400, c.toString())
        })
    }
    private val lyrics = LyricsData(songId = 77, lines = lines, hasWordTiming = true)
    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val size = context.resources.configuration.screenWidthDp
        val dest = File(context.getExternalFilesDir(null), "stage-qa/$size-$name.png")
        dest.parentFile?.mkdirs()
        // Capture the displayed window after Compose settles. PixelCopy's forced redraw times out
        // on large emulator surfaces even when HWUI has already presented the complete frame.
        ui.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val committed = java.util.concurrent.CountDownLatch(1)
        instrumentation.runOnMainSync {
            val view = android.view.inspector.WindowInspector.getGlobalWindowViews().first { it.hasWindowFocus() }
            view.viewTreeObserver.registerFrameCommitCallback { committed.countDown() }
            view.invalidate()
        }
        assertTrue("HWUI must commit a frame before capture", committed.await(5, java.util.concurrent.TimeUnit.SECONDS))
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        dest.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun allBackdropShadersRenderOnHwui() {
        val style = mutableStateOf(BackdropStyle.SILK)
        ui.setContent { CloudyBackdrop(style.value, CoverPaletteColors(), true, 0f, false, Modifier.fillMaxSize()) }
        for (scene in BackdropStyle.entries) {
            ui.runOnIdle { style.value = scene }
            ui.waitForIdle()
            screenshot("backdrop-${scene.name}")
        }
    }

    @Test fun manualBrowseSurvivesLineChangesAndThenResumes() {
        val position = MutableStateFlow(60_000L)
        ui.setContent {
            LyricsView(lyrics, position, LyricDisplayMode.STANDARD, true, false, false, Color.Cyan, {},
                Modifier.fillMaxSize().background(Color(0xFF121728)), playing = false)
        }
        ui.waitForIdle()
        ui.onNodeWithText(lines[6].text).assertIsDisplayed()
        screenshot("lyrics-auto")
        ui.onRoot().performTouchInput { swipe(center.copy(y = center.y + 70), center.copy(y = center.y - 70), 500) }
        ui.waitForIdle()
        val before = ui.onNodeWithText(lines[7].text).fetchSemanticsNode().boundsInRoot.top
        ui.runOnIdle { position.value = 80_000L }
        ui.waitForIdle()
        val held = ui.onNodeWithText(lines[7].text).fetchSemanticsNode().boundsInRoot.top
        assertTrue("Playback must not pull a manually browsed list", abs(before - held) < 4f)
        screenshot("lyrics-browse")
        ui.waitUntil(7500) {
            val after = ui.onNodeWithText(lines[7].text).fetchSemanticsNode().boundsInRoot.top
            abs(after - held) > 20f
        }
        ui.waitForIdle()
        screenshot("lyrics-resumed")
    }

    @Test fun eachLyricModeRendersAndWideScreenUsesSharedStage() {
        val mode = mutableStateOf(LyricDisplayMode.STANDARD)
        val position = MutableStateFlow(62_000L)
        ui.setContent { LyricsView(lyrics, position, mode.value, true, false, true, Color(0xFFFFC999), {},
            Modifier.fillMaxSize().background(Color(0xFF121728)), playing = false) }
        for (effect in LyricDisplayMode.entries) {
            ui.runOnIdle { mode.value = effect }
            ui.waitForIdle()
            screenshot("lyrics-${effect.name}")
        }
    }

    @Test fun fullNowPlayingLayoutRenders() {
        val position = MutableStateFlow(62_000L)
        val settings = mutableStateOf(AppSettings())
        ui.setContent {
            NowPlayingScreen(
                playbackState = PlaybackState(currentTrack = Track(77, "Cloudy 布局与歌词验证", durationMs = 300000), durationMs = 300000),
                positionMsFlow = position, spectrumBarsFlow = MutableStateFlow(emptyList()), bassEnergyFlow = MutableStateFlow(0f),
                settings = settings.value, palette = CoverPaletteColors(), lyrics = lyrics, isLiked = false,
                sleepTimerRemainingMs = 0, audioEffects = AudioEffectsState(), comments = emptyList(),
                isLoadingComments = false, isLoggedIn = false, onDismiss = {}, onTogglePlayPause = {},
                onSkipNext = {}, onSkipPrevious = {}, onSeek = {}, onCyclePlayMode = {}, onToggleLike = {},
                onDownloadCurrent = {}, onOpenComments = {}, onPostComment = {}, onUpdateEffects = {}, onUpdateSettings = { settings.value = it(settings.value) },
                onSelectQueueIndex = {}, onRemoveQueueIndex = {}, onClearQueue = {}, onStartSleepTimer = {}, onCancelSleepTimer = {},
            )
        }
        ui.waitForIdle()
        screenshot("now-playing")
        // Phone and tablet must both expose Flow and persist its shared renderer controls.
        ui.onNodeWithText("律动", substring = false).performClick()
        ui.waitForIdle()
        screenshot("now-playing-stage")
        ui.onNodeWithText("云阶").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(LyricDisplayMode.FLOW_STEPS, settings.value.lyricDisplayMode) }
        ui.onNodeWithText("倾诉").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(LyricDisplayMode.FLOW_CONFESS, settings.value.lyricDisplayMode) }
        val was = settings.value.lyricSparks
        ui.onNodeWithText("火花").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(!was, settings.value.lyricSparks) }
    }
}
