package com.cloudy.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cloudy.android.model.*
import com.cloudy.android.ui.CloudyViewModel
import com.cloudy.android.ui.components.BackdropThumbnail
import com.cloudy.android.ui.components.CloudyBackdrop
import com.cloudy.android.ui.components.CloudyFormFactor
import com.cloudy.android.ui.components.isTablet
import com.cloudy.android.ui.components.rememberCloudyFormFactor
import com.cloudy.gocore.cloudycore.Cloudycore
import com.cloudy.android.ui.components.*
import java.util.Locale

private val settingsCoral: Color
    @Composable get() = MaterialTheme.colorScheme.primary

private enum class SettingsCategory(val title: String, val icon: ImageVector) {
    PLAYBACK("播放", Icons.Default.Headphones),
    STAGE("播放页", Icons.Default.AutoAwesome),
    LYRICS("歌词", Icons.Default.Lyrics),
    APPEARANCE("外观", Icons.Default.LightMode),
    STORAGE("下载与缓存", Icons.Default.FileDownload),
    ABOUT("关于", Icons.Default.Info),
}

@Composable
fun SettingsScreen(vm: CloudyViewModel) {
    val formFactor = rememberCloudyFormFactor()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val palette by vm.coverPalette.collectAsStateWithLifecycle()
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val cache by vm.cacheSizeBytes.collectAsStateWithLifecycle()
    val user by vm.userProfile.collectAsStateWithLifecycle()
    val dark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val cardColor = MaterialTheme.colorScheme.surface
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(SettingsCategory.STAGE) }
    var login by rememberSaveable { mutableStateOf(false) }
    var logout by rememberSaveable { mutableStateOf(false) }
    val accountAction = { if (user.isLoggedIn) logout = true else login = true }

    LaunchedEffect(Unit) { vm.refreshCacheSize() }
    if (formFactor.isTablet) {
        val inset = if (formFactor == CloudyFormFactor.TABLET_EXPANDED) 16.dp else 6.dp
        val shape = RoundedCornerShape(22.dp)
        val colors = MaterialTheme.colorScheme
        Box(
            Modifier.fillMaxSize().imePadding()
                .padding(bottom = if (playback.currentTrack != null) 84.dp else 0.dp)
                .padding(inset),
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlassSurface(modifier = Modifier.widthIn(max = 1120.dp).fillMaxSize(), shape = shape) {
            Row(Modifier.fillMaxSize()) {
                SettingsSidebar(user, category, query, { query = it }, {
                    category = it
                    query = ""
                }, accountAction)
                Spacer(Modifier.fillMaxHeight().width(.5.dp).background(colors.outlineVariant.copy(alpha = .65f)))
                key(category) {
                    SettingsDetails(
                        vm, settings, palette, playback, cache, user, cardColor, query, category,
                        onQuery = { query = it }, onAccount = accountAction,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            }
        }
    } else {
        SettingsDetails(
            vm, settings, palette, playback, cache, user, cardColor, query, null,
            onQuery = { query = it }, onAccount = accountAction,
            modifier = Modifier.fillMaxSize().imePadding(),
        )
    }
    if (login) LoginDialog(vm) { login = false }
    if (logout) CloudyGlassSheet(onDismissRequest = { logout = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("退出网易云账号？", style = MaterialTheme.typography.titleLarge)
            Text("退出后可继续播放本地与已下载的音乐。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.align(Alignment.End)) {
                TextButton({ logout = false }) { Text("取消") }
                TextButton({ vm.logout(); logout = false }) { Text("退出登录") }
            }
        }
    }
}

@Composable
private fun SettingsSidebar(
    user: UserProfile, category: SettingsCategory, query: String, onQuery: (String) -> Unit,
    onCategory: (SettingsCategory) -> Unit, onAccount: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(230.dp).fillMaxHeight().background(colors.onSurface.copy(alpha = .025f))
        .padding(horizontal = 12.dp, vertical = 12.dp)) {
        SettingsSearch(query, onQuery, "搜索")
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onAccount)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(colors.onSurface.copy(alpha = .12f)),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.PersonOutline, null, Modifier.size(21.dp), tint = colors.onSurfaceVariant)
                        AsyncImage(user.avatarUrl.neteaseImageSized(100), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(user.nickname.ifBlank { if (user.isLoggedIn) "网易云账号" else "未登录" },
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (user.isLoggedIn) "管理网易云账号" else "登录网易云账号",
                            color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            items(SettingsCategory.entries.size, key = { SettingsCategory.entries[it].name }) { index ->
                val entry = SettingsCategory.entries[index]
                val selected = entry == category && query.isBlank()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp))
                        .background(colors.onSurface.copy(alpha = if (selected) .14f else 0f))
                        .selectable(selected, role = Role.Tab, onClick = { onCategory(entry) })
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (selected) settingsCoral else colors.onSurface.copy(alpha = .08f)),
                        contentAlignment = Alignment.Center) {
                        Icon(entry.icon, null, Modifier.size(15.dp),
                            tint = if (selected) Color.White else colors.onSurfaceVariant)
                    }
                    Text(entry.title, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun SettingsSearch(query: String, onQuery: (String) -> Unit, hint: String) {
    CloudyGlassTextField(query, onQuery, Modifier.fillMaxWidth(), singleLine = true,
        shape = CircleShape, placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton({ onQuery("") }) { Icon(Icons.Default.Close, "清除搜索", Modifier.size(17.dp)) } }
        } else null)
}

@Composable
private fun SettingsDetails(
    vm: CloudyViewModel, settings: AppSettings, palette: CoverPaletteColors, playback: PlaybackState,
    cache: Long, user: UserProfile, cardColor: Color, query: String, category: SettingsCategory?,
    onQuery: (String) -> Unit, onAccount: () -> Unit, modifier: Modifier,
) {
    val term = query.trim()
    val wide = category != null
    val uri = LocalUriHandler.current
    val previewOpacity = LocalCloudyGlassOpacity.current
    fun matches(section: SettingsCategory, label: String): Boolean =
        if (term.isBlank()) category == null || category == section
        else section.title.contains(term, ignoreCase = true) || label.contains(term, ignoreCase = true)

    val showTheme = matches(SettingsCategory.APPEARANCE, "外观与主题 主题 " + ThemeMode.entries.joinToString { it.label })
    val showGlass = matches(SettingsCategory.APPEARANCE, "液态玻璃 材质")
    val showOpacity = matches(SettingsCategory.APPEARANCE, "液态玻璃 不透明度")
    val showBackdrop = matches(SettingsCategory.STAGE, "背景样式 " + BackdropStyle.entries.joinToString { it.label })
    val showFollow = matches(SettingsCategory.STAGE, "背景 跟随封面 屏幕常亮 常亮")
    val showLyricMode = matches(SettingsCategory.LYRICS, "显示模式 " + LyricDisplayMode.entries.joinToString { it.label })
    val showTranslation = matches(SettingsCategory.LYRICS, "翻译")
    val showRomanization = matches(SettingsCategory.LYRICS, "罗马音 音译")
    val showSparks = matches(SettingsCategory.LYRICS, "歌词火花")
    val showPlayback = matches(SettingsCategory.PLAYBACK, "播放音质 " + AudioQuality.entries.joinToString { it.label })
    val showDownload = matches(SettingsCategory.STORAGE, "下载音质 " + AudioQuality.entries.joinToString { it.label })
    val showCache = matches(SettingsCategory.STORAGE, "音频缓存 清理缓存 缓存大小")
    val showAccount = matches(SettingsCategory.ABOUT, "账号 登录 退出 " + user.nickname)
    val showApp = matches(SettingsCategory.ABOUT, "Cirrus Android 非官方")
    val showCore = matches(SettingsCategory.ABOUT, "运行引擎 Cirrus Go Core")
    val showLicense = matches(SettingsCategory.ABOUT, "AGPL-3.0 开源协议")
    val showCredits = matches(SettingsCategory.ABOUT, "nya-owo/cloudy 原项目 致谢")

    val padding = if (wide) 12.dp else 20.dp
    LazyColumn(
        modifier, contentPadding = PaddingValues(start = padding, end = padding, top = padding,
            bottom = if (wide) padding else 124.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "heading") {
            if (category != null) {
                Text(if (term.isBlank()) category.title else "搜索结果", Modifier.padding(bottom = 4.dp),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            } else {
                ScreenHeading("设置")
                SettingsSearch(query, onQuery, "搜索设置…")
            }
        }
        if (showTheme) item(key = "theme") {
            SettingsCard(cardColor, "外观与主题") {
                ChoiceRow("主题", settings.themeMode, ThemeMode.entries, { it.label }) { value ->
                    vm.updateSettings { it.copy(themeMode = value) }
                }
            }
        }
        if (showBackdrop || showFollow) {
            item(key = "stage-preview") {
                MiniStagePreview(settings.backdropStyle, palette, settings.backdropFollowCover,
                    playback.currentTrack, playback.isPlaying, wide)
            }
            if (showBackdrop) item(key = "stage-backdrops") {
                SettingsCard(cardColor, if (wide) "背景" else "播放页背景") {
                    BackdropGrid(settings, palette, if (wide) 5 else 3) { style ->
                        vm.updateSettings { it.copy(backdropStyle = style, backdropFollowCover = style.followCoverDefault) }
                    }
                }
            }
            if (showFollow) item(key = "stage-effects") {
                SettingsCard(cardColor, "效果") {
                    ToggleRow("跟随封面", settings.backdropFollowCover) { value ->
                        vm.updateSettings { it.copy(backdropFollowCover = value) }
                    }
                    ToggleRow("播放页屏幕常亮", settings.keepScreenOn) { value ->
                        vm.updateSettings { it.copy(keepScreenOn = value) }
                    }
                }
            }
        }
        if (showGlass || showOpacity) item(key = "glass") {
            SettingsCard(cardColor, "液态玻璃材质") {
                if (showGlass) ChoiceRow("材质", settings.glassStyle, GlassStyle.entries, { it.label }) { value ->
                    vm.updateSettings { it.copy(glassStyle = value) }
                }
                if (showOpacity) {
                    var opacity by remember(settings.glassOpacity) { mutableFloatStateOf(settings.glassOpacity) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SettingsBadge("不透明度")
                        Text("不透明度", Modifier.weight(1f))
                        Text(((opacity * 100).toInt()).toString() + "%", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    CloudySlider(value = opacity, onValueChange = { opacity = it; previewOpacity(it) }, valueRange = .15f..1f,
                        onValueChangeFinished = { vm.updateSettings { it.copy(glassOpacity = opacity) } })
                }
            }
        }
        if (showLyricMode || showTranslation || showRomanization || showSparks) item(key = "lyrics") {
            SettingsCard(cardColor, "歌词显示") {
                if (showLyricMode) ChoiceRow("显示模式", settings.lyricDisplayMode, LyricDisplayMode.entries, { it.label }) { value ->
                    vm.updateSettings { it.copy(lyricDisplayMode = value) }
                }
                if (showTranslation) ToggleRow("翻译", settings.showTranslation) { value ->
                    vm.updateSettings { it.copy(showTranslation = value) }
                }
                if (showRomanization) ToggleRow("罗马音", settings.showRomanization) { value ->
                    vm.updateSettings { it.copy(showRomanization = value) }
                }
                if (showSparks) ToggleRow("歌词火花", settings.lyricSparks) { value ->
                    vm.updateSettings { it.copy(lyricSparks = value) }
                }
            }
        }
        if (showPlayback) item(key = "playback") {
            SettingsCard(cardColor, "音质") {
                ChoiceRow("播放音质", settings.audioQuality, AudioQuality.entries, { it.label }) { value ->
                    vm.updateSettings { it.copy(audioQuality = value) }
                }
                Text("高音质是否可用取决于账号权益与音源。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (showDownload || showCache) item(key = "storage") {
            SettingsCard(cardColor, "下载与缓存") {
                if (showDownload) ChoiceRow("下载音质", settings.downloadQuality, AudioQuality.entries, { it.label }) { value ->
                    vm.updateSettings { it.copy(downloadQuality = value) }
                }
                if (showCache) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SettingsBadge("音频缓存")
                        Column(Modifier.weight(1f)) {
                            Text("音频缓存")
                            Text(String.format(Locale.getDefault(), "%.1f MB", cache / (1024.0 * 1024)),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = vm::clearCache, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("清理缓存") }
                    }
                }
            }
        }
        if (showAccount || showApp || showCore || showLicense || showCredits) item(key = "about") {
            SettingsCard(cardColor, "账号与关于") {
                if (showAccount) TextButton(onClick = onAccount) {
                    Text(if (user.isLoggedIn) "退出登录 · " + user.nickname else "登录网易云账号")
                }
                if (showApp) {
                    Text("Cirrus", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                    Text("基于 Cloudy 架构衍生的非官方 Android 音乐客户端，与网易云音乐官方无关。", Modifier.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (showCore) {
                    val coreVersion = remember { Cloudycore.coreVersion() }
                    LiquidGlassSurface(shape = RoundedCornerShape(14.dp), cornerRadius = 14.dp) {
                        Text("运行引擎 · " + coreVersion, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (showLicense) TextButton(onClick = { uri.openUri("https://www.gnu.org/licenses/agpl-3.0.html") }) {
                    Text("AGPL-3.0 开源协议")
                }
                if (showCredits) TextButton(onClick = { uri.openUri("https://github.com/nya-owo/cloudy") }) {
                    Text("致谢原项目 nya-owo/cloudy")
                }
            }
        }
        if (!(showTheme || showGlass || showOpacity || showBackdrop || showFollow || showLyricMode || showTranslation ||
                showRomanization || showSparks || showPlayback || showDownload || showCache || showAccount || showApp ||
                showCore || showLicense || showCredits)) {
            item(key = "empty") { Text("没有匹配的设置", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun SettingsCard(color: Color, title: String, content: @Composable ColumnScope.() -> Unit) {
    CloudyInsetGroup {
        SettingsSection(title)
        content()
    }
}

@Composable
private fun BackdropGrid(
    settings: AppSettings, palette: CoverPaletteColors, columns: Int, onSelect: (BackdropStyle) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minWidth = if (columns == 5) 282.dp else 0.dp
        val gridWidth = maxWidth.coerceAtLeast(minWidth)
        Column(Modifier.horizontalScroll(rememberScrollState()).width(gridWidth)) {
            BackdropStyle.entries.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { style ->
                        val selected = settings.backdropStyle == style
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                .selectable(selected, role = Role.RadioButton, onClick = { onSelect(style) }),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val frame = Modifier.fillMaxWidth().aspectRatio(if (columns == 5) 1.8f else 1.4f)
                            val outline = if (selected) frame.border(2.dp, settingsCoral, RoundedCornerShape(14.dp)) else frame
                            Box(outline.padding(3.dp).clip(RoundedCornerShape(14.dp))) {
                                BackdropThumbnail(style, palette, if (selected) settings.backdropFollowCover else style.followCoverDefault, Modifier.matchParentSize(), live = true)
                            }
                            Text(style.label, Modifier.padding(top = 4.dp, bottom = 10.dp), fontSize = 11.sp,
                                color = if (selected) settingsCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String) {
    Text(title, Modifier.padding(top = 4.dp, bottom = 16.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingsBadge(title)
        Text(title, Modifier.weight(1f))
        CloudySwitch(checked = checked, onCheckedChange = onChange)
    }
    HorizontalDivider(thickness = .5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .06f))
}

@Composable
private fun <T> ChoiceRow(title: String, selected: T, values: List<T>, label: (T) -> String, onSelect: (T) -> Unit) {
    if (values.size in 2..3 && values.all { label(it).length <= 4 }) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { SettingsBadge(title); Text(title) }
            CloudySegmentedControl(values, selected, label, onSelect)
        }
        HorizontalDivider(thickness = .5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .06f))
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { expanded = true }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingsBadge(title)
        Text(title, Modifier.weight(1f))
        LiquidGlassSurface(shape = CircleShape, isBar = true) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label(selected), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (expanded) CloudyGlassSheet(onDismissRequest = { expanded = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                items(values.size, key = { label(values[it]) }) { index ->
                    val value = values[index]
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected == value,
                        role = Role.RadioButton, onClick = { onSelect(value); expanded = false }), verticalAlignment = Alignment.CenterVertically) {
                        Text(label(value), Modifier.weight(1f))
                        if (selected == value) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    HorizontalDivider(thickness = .5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .06f))
                }
            }
        }
    }
}

@Composable
private fun MiniStagePreview(
    style: BackdropStyle, palette: CoverPaletteColors, followCover: Boolean, track: Track?,
    playing: Boolean, wide: Boolean,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(if (wide) 196.dp else 180.dp)
        .clip(RoundedCornerShape(16.dp))) {
        CloudyBackdrop(style, palette, followCover, bassEnergy = 0f, isPlaying = playing, modifier = Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .16f)))
        val horizontalPadding = if (maxWidth < 220.dp) 8.dp else if (wide) 28.dp else 20.dp
        val gap = if (maxWidth < 220.dp) 8.dp else 20.dp
        val coverSize = (maxWidth * .28f).coerceIn(36.dp, if (wide) 112.dp else 88.dp)
        Row(
            Modifier.fillMaxSize().padding(horizontal = horizontalPadding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            Column(Modifier.width(coverSize)) {
                Box(
                    Modifier.size(coverSize).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = .28f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(if (wide) 25.dp else 20.dp), tint = Color.White)
                    if (track != null) AsyncImage(track.resolvedCoverUrl.neteaseImageSized(300), null,
                        Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                }
                Canvas(Modifier.fillMaxWidth().padding(top = 12.dp).height(8.dp)) {
                    drawLine(Color.White.copy(alpha = .25f), Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(Color.White, Offset(0f, center.y), Offset(size.width * .42f, center.y), 2.dp.toPx(), StrokeCap.Round)
                    drawCircle(Color.White, 2.5.dp.toPx(), Offset(size.width * .42f, center.y))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("上一句旋律", Modifier.blur(2.dp), color = Color.White.copy(alpha = .46f), fontSize = 12.sp)
                Text("正在唱的这一句歌词", color = Color.White, fontSize = 16.sp,
                    lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                Text("下一句故事", Modifier.blur(2.dp), color = Color.White.copy(alpha = .46f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SettingsBadge(title: String) {
    val (icon, color) = when {
        title.contains("音质") || title.contains("播放") -> Icons.Default.Headphones to Color(0xFF547AC6)
        title.contains("翻译") || title.contains("罗马") || title.contains("显示") -> Icons.Default.Lyrics to Color(0xFF8B6CB5)
        title.contains("缓存") || title.contains("下载") -> Icons.Default.FileDownload to Color(0xFF4C947D)
        title.contains("火花") || title.contains("封面") -> Icons.Default.AutoAwesome to Color(0xFFB07D51)
        else -> Icons.Default.Tune to MaterialTheme.colorScheme.primary
    }
    Box(Modifier.padding(end = 12.dp).size(28.dp).clip(RoundedCornerShape(8.dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(16.dp), tint = Color.White)
    }
}
