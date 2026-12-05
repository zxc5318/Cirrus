package com.cloudy.android.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class CloudyFormFactor {
    PHONE,
    TABLET_COMPACT, // 600..839dp (small tablet / foldable unfolded / phone landscape)
    TABLET_EXPANDED // >= 840dp (full tablet / desktop-like Cloudy widescreen)
}

@Composable
fun rememberCloudyFormFactor(): CloudyFormFactor {
    val config = LocalConfiguration.current
    val widthDp = config.screenWidthDp
    return when {
        widthDp >= 840 -> CloudyFormFactor.TABLET_EXPANDED
        widthDp >= 600 -> CloudyFormFactor.TABLET_COMPACT
        else -> CloudyFormFactor.PHONE
    }
}

val CloudyFormFactor.isTablet: Boolean
    get() = this != CloudyFormFactor.PHONE

fun CloudyFormFactor.gridColumns(): Int = when (this) {
    CloudyFormFactor.PHONE -> 2
    CloudyFormFactor.TABLET_COMPACT -> 3
    CloudyFormFactor.TABLET_EXPANDED -> 5
}

fun CloudyFormFactor.contentHorizontalPadding(): Dp = when (this) {
    CloudyFormFactor.PHONE -> 18.dp
    CloudyFormFactor.TABLET_COMPACT -> 24.dp
    CloudyFormFactor.TABLET_EXPANDED -> 32.dp
}
