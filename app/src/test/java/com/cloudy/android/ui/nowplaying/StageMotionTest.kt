package com.cloudy.android.ui.nowplaying

import com.cloudy.android.model.LyricWord
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class StageMotionTest {
    // Regression: Android previously used 3.5/7/11 dp and lost distant text at alpha .14.
    @Test fun desktopDepthAndAnchorFocus() {
        val desktop = floatArrayOf(0f, .9f, 1.8f, 2.7f, 3.6f, 4f, 4f)
        val alpha = floatArrayOf(1f, .28f, .245f, .21f, .175f, .14f, .14f)
        desktop.indices.forEach { d ->
            assertEquals(desktop[d], StageMotion.desktopBlur(d), .00001f)
            assertEquals(alpha[d], StageMotion.desktopAlpha(d), .00001f)
            assertTrue(StageMotion.playbackAlpha(d) >= .20f)
            assertEquals(if (d == 0) 1f else .94f, StageMotion.scale(d), 0f)
        }
        for (d in 1..1000) {
            assertTrue(StageMotion.desktopBlur(d) <= 4f)
            assertTrue(StageMotion.playbackAlpha(d) <= StageMotion.playbackAlpha(d - 1))
        }
    }

    // Regression: browsing used to clear every line instead of the line at the viewport anchor.
    @Test fun browsingFocusMovesWithViewportAndIgnoresPlaybackIndex() {
        for (pitch in listOf(60f, 100f, 150f)) {
            assertEquals(0f, StageMotion.browseDistance(300f, 300f, pitch), 0f)
            assertEquals(0f, StageMotion.browseBlur(0f), 0f)
            assertEquals(1f, StageMotion.browseAlpha(0f), 0f)
            val near = StageMotion.browseDistance(300f + pitch, 300f, pitch)
            val far = StageMotion.browseDistance(300f - pitch * 3, 300f, pitch)
            assertTrue(StageMotion.browseBlur(near) < StageMotion.browseBlur(far))
            assertTrue(StageMotion.browseAlpha(near) > StageMotion.browseAlpha(far))
            assertEquals(near, StageMotion.browseDistance(300f - pitch, 300f, pitch), .0001f)
        }
    }

    // Reference lyric_edge_test.go: offset and lag must cancel in the jump frame.
    @Test fun edgeStaysContinuousDuringOffsetHandover() {
        for (mid in listOf(-30f, -10f, 10f, 40f, 250f, 470f, 490f)) {
            val before = StageMotion.edge(mid, 500f)
            assertEquals(before, StageMotion.edge(mid - 70f - -70f, 500f), .0001f)
        }
        assertEquals(0f, StageMotion.edge(-10f, 500f), 0f)
        assertEquals(1f, StageMotion.edge(72f, 500f), 0f)
        assertEquals(.5f, StageMotion.edge(36f, 500f), .00001f)
    }

    // Reference TestLyricGlideBounce: zero bounce never overshoots; long seeks limit bounce.
    @Test fun glideAndWordSpringMatchReference() {
        var peakHalf = 0f; var peakFull = 0f; var peakLong = 0f
        for (i in 0..200) {
            val t = i / 100f
            assertTrue(StageMotion.glide(t, 100f) in 0f..1f)
            peakHalf = maxOf(peakHalf, StageMotion.glide(t, 100f, .5f) - 1f)
            peakFull = maxOf(peakFull, StageMotion.glide(t, 100f, 1f) - 1f)
            peakLong = maxOf(peakLong, StageMotion.glide(t, 1000f, 1f) - 1f)
        }
        assertTrue(peakHalf > .01f)
        assertTrue(peakFull > peakHalf && peakFull < .2f)
        assertTrue(peakLong < peakHalf)
        assertEquals(0f, StageMotion.wordSpring(0f), 0f)
        assertEquals(.491674f, StageMotion.wordSpring(.1f), .00001f)
        assertEquals(.933259f, StageMotion.wordSpring(.2f), .00001f)
        assertTrue(StageMotion.wordSpring(.3f) > 1f)
    }

    @Test fun responsiveGeometryUsesDesktopRatios() {
        assertEquals(82.5f, StageMotion.sideInset(1100f), .00001f)
        assertEquals(64f, StageMotion.columnGap(1100f), 0f)
        assertEquals(374f, StageMotion.coverMax(1100f), 0f)
        assertEquals(72f, StageMotion.sideInset(960f), 0f)
        assertEquals(660f, StageMotion.sideInset(3000f), 0f)
        assertEquals(136f, StageMotion.columnGap(3000f), 0f)
        assertEquals(540f, StageMotion.coverMax(3000f), 0f)
        assertEquals(1f, StageMotion.lyricGrow(640f), 0f)
        assertEquals(1.25f, StageMotion.lyricGrow(1040f), 0f)
    }

    // A stage must preserve words/times across punctuation and every seeded split.
    @Test fun stagePhraseSplitsPreserveWordsAndFit() {
        val words = "这是很长的一段歌词，后来是另一段话。".mapIndexed { i, c -> LyricWord(i * 180L, 180L, c.toString()) }
        val units = stageUnits(words)
        assertEquals(words, units.flatten())
        assertTrue(units.all { it.size <= 6 })
        val rows = partitaRows(words, 10000, 600f)
        assertEquals(words, rows.flatMap { it.words })
        assertEquals(rows, partitaRows(words, 10000, 600f))
        assertTrue(rows.size <= 3)
        rows.forEach { assertTrue(abs(it.x) in 20f..100f); assertTrue(it.scale in .8f..1.7f) }
        val parts = tiltParts(words, 10000) { false }
        assertEquals(words, parts.flatMap { it.words })
        assertEquals(4, parts.size)
        assertTrue(parts.count { it.lean } <= 1)
    }
}
