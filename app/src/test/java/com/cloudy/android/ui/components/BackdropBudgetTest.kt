package com.cloudy.android.ui.components

import org.junit.Assert.*
import com.cloudy.android.model.BackdropStyle
import org.junit.Test

class BackdropBudgetTest {
    // A fixed .5 scale grew shader work without bound on high-resolution tablets.
    @Test fun allSurfaceSizesHaveTheSamePixelCeiling() {
        for ((w, h) in listOf(1080f to 2400f, 2560f to 1600f, 3840f to 2160f, 4096f to 4096f, 176f to 96f)) {
            val scale = backdropRenderScale(w, h)
            assertTrue(scale > 0f && scale <= .5f)
            assertTrue(w * h * scale * scale <= 262145f)
        }
        assertTrue(backdropRenderScale(0f, 0f).isFinite())
    }
    // Regression: high-resolution tablets lost fine silk ridges under a fixed pixel ceiling.
    @Test fun desktopSceneResolutionIsIndependentOfTabletSize() {
        for ((w, h) in listOf(1080f to 2400f, 2560f to 1600f, 3840f to 2160f)) {
            assertEquals(1f, backdropRenderScale(w, h, BackdropStyle.SILK, 2f), 0f)
            assertEquals(.25f, backdropRenderScale(w, h, BackdropStyle.MIST, 2f), 0f)
            assertEquals(.0625f, backdropRenderScale(w, h, BackdropStyle.STATIC_COVER, 2f), 0f)
        }
    }

    // High frequencies must come from bands 16..32, not a hard-coded .3 or the bass bands.
    @Test fun silkHighEnergyUsesOnlyTrebleBands() {
        assertEquals(0f, spectrumGroup(List(32) { if (it < 16) 1f else 0f }, 16, 32), 0f)
        assertEquals(1f, spectrumGroup(List(32) { if (it < 16) 0f else 1f }, 16, 32), 0f)
        assertEquals(0f, spectrumGroup(emptyList(), 16, 32), 0f)
        assertEquals(0f, spectrumGroup(listOf(Float.NaN), 0, 1), 0f)
    }
}

