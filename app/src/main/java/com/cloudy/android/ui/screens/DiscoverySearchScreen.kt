package com.cloudy.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cloudy.android.model.Album
import com.cloudy.android.model.Artist
import com.cloudy.android.model.Playlist
import com.cloudy.android.model.neteaseImageSized
import com.cloudy.android.ui.CloudyViewModel
import com.cloudy.android.ui.components.*
import com.cloudy.android.ui.components.CloudyPlaylistCard
import com.cloudy.android.ui.components.CloudyTrackRow
import com.cloudy.android.ui.components.LiquidGlassSurface
import com.cloudy.android.ui.components.gridColumns
import com.cloudy.android.ui.components.rememberCloudyFormFactor
import com.cloudy.android.ui.theme.CloudySerif

internal val CloudyCoral: Color
    @Composable get() = MaterialTheme.colorScheme.primary

private val styleCategories = listOf(
    "语种" to listOf("华语", "欧美", "日语", "韩语"),
    "心情" to listOf("治愈", "安静", "燃", "微醺"),
    "场景" to listOf("深夜", "通勤", "学习", "运动"),
    "曲风" to listOf("流行", "摇滚", "民谣", "电子", "R&B", "爵士"),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscoverySearchScreen(vm: CloudyViewModel, onPlaylist: (Playlist) -> Unit,
    onAlbum: (Album) -> Unit, onArtist: (Artist) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showSuggestions by remember { mutableStateOf(true) }
    val types = listOf(1, 1000, 10, 100)
    val hot by vm.hotKeywords.collectAsStateWithLifecycle()
    val suggestions by vm.searchSuggestions.collectAsStateWithLifecycle()
    val result by vm.searchResult.collectAsStateWithLifecycle()
    val searching by vm.isSearching.collectAsStateWithLifecycle()
    val styleTracks by vm.styleTracks.collectAsStateWithLifecycle()
    val selectedTags by vm.selectedStyleTags.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val liked by vm.likedSongIds.collectAsStateWithLifecycle()
    val formFactor = rememberCloudyFormFactor()
    val cols = formFactor.gridColumns()
    val focus = LocalFocusManager.current

    fun submit(value: String) {
        query = value.trim()
        submitted = query
        showSuggestions = false
        focus.clearFocus()
        vm.search(submitted, types[tab])
    }

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        contentPadding = screenContentPadding(formFactor),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "heading", contentType = "heading") { ScreenHeading("发现音乐", editorial = true) }
        item(key = "search", contentType = "search") {
            EditorialSearchField(query, onChange = {
                query = it
                showSuggestions = true
                vm.suggest(it)
            }, onClear = { submit("") }, onSubmit = { submit(query) })
        }
        if (showSuggestions && suggestions.isNotEmpty() && query.isNotBlank()) {
            item(key = "suggestions", contentType = "suggestions") {
                LiquidGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        suggestions.take(6).forEach { suggestion ->
                            Text(suggestion, Modifier.fillMaxWidth().clickable { submit(suggestion) }.padding(14.dp))
                        }
                    }
                }
            }
        }
        if (submitted.isBlank()) {
            item(key = "style", contentType = "style") {
                LiquidGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        EditorialSectionTitle("风格漫游")
                        styleCategories.forEach { (category, tags) ->
                            Row(verticalAlignment = Alignment.Top) {
                                Text(category, Modifier.width(48.dp).padding(top = 8.dp),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    tags.forEach { tag ->
                                        CloudyPill(tag, { vm.toggleStyleTag(tag) }, selected = tag in selectedTags)
                                    }
                                }
                            }
                        }
                        PlayPill("播放全部", styleTracks.isNotEmpty()) { vm.playQueue(styleTracks) }
                        if (styleTracks.isNotEmpty()) {
                            val preview = remember(styleTracks) { styleTracks.withIndex().take(8).distinctBy { it.value.id } }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(preview, key = { it.value.id }, contentType = { "style_preview" }) { (index, track) ->
                                    CloudyTrackRow(index, track, isCurrent = track.id == playback.currentTrack?.id,
                                        onClick = { vm.playQueue(styleTracks, index) }, modifier = Modifier.width(234.dp))
                                }
                            }
                        }
                    }
                }
            }
            if (hot.isNotEmpty()) {
                item(key = "hot", contentType = "hot") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        EditorialSectionTitle("大家都在听")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            hot.take(16).forEach { word -> CloudyPill(word, { submit(word) }) }
                        }
                    }
                }
            }
        } else {
            item(key = "result_tabs", contentType = "result_tabs") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("单曲", "歌单", "专辑", "歌手").forEachIndexed { index, title ->
                            CloudyPill(title, {
                                if (tab != index) {
                                    tab = index
                                    showSuggestions = false
                                    focus.clearFocus()
                                    vm.search(submitted, types[index])
                                }
                            }, selected = tab == index)
                        }
                    }
                    if (searching) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CloudyCoral)
                }
            }
            when (tab) {
                0 -> editorialTracks(result.songs, "search_track", vm, playback.currentTrack?.id, liked)
                1 -> cloudyGridRows(result.playlists, cols, "search_playlist", { it.id }) { playlist, modifier ->
                    CloudyPlaylistCard(playlist, { onPlaylist(playlist) }, modifier)
                }
                2 -> cloudyGridRows(result.albums, cols, "search_album", { it.id }) { album, modifier ->
                    SearchCoverCard(album.name, album.artistName, album.coverUrl, modifier) { onAlbum(album) }
                }
                3 -> cloudyGridRows(result.artists, cols, "search_artist", { it.id }) { artist, modifier ->
                    SearchCoverCard(artist.name, "歌手", artist.coverUrl, modifier) { onArtist(artist) }
                }
            }
            if (!searching && listOf(result.songs.size, result.playlists.size, result.albums.size, result.artists.size)[tab] == 0) {
                item(key = "no_results", contentType = "empty") { EmptyMessage("没有找到结果，换一个关键词试试") }
            }
        }
    }
}

@Composable
private fun EditorialSearchField(query: String, onChange: (String) -> Unit, onClear: () -> Unit, onSubmit: () -> Unit) {
    CloudyGlassTextField(query, onChange, Modifier.fillMaxWidth().semantics { contentDescription = "搜索关键词" },
        singleLine = true, shape = CircleShape,
        placeholder = { Text("搜索歌曲、歌单、专辑、歌手", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (query.isNotEmpty()) IconButton(onClear, Modifier.size(28.dp)) { Icon(Icons.Default.Close, "清除搜索", Modifier.size(16.dp)) }
                CloudyGlassButton(onSubmit) { Text("搜索", style = MaterialTheme.typography.labelMedium) }
            }
        }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSubmit() }))
}

@Composable
internal fun CloudyPill(label: String, onClick: () -> Unit, selected: Boolean? = null, filled: Boolean = false) {
    CloudyGlassButton(onClick, Modifier.semantics { selected?.let { this.selected = it } }, selected = selected == true || filled) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected == true || filled) FontWeight.SemiBold else FontWeight.Normal)
    }
}

internal fun <T> LazyListScope.cloudyGridRows(
    entries: List<T>,
    columns: Int,
    group: String,
    id: (T) -> Long,
    card: @Composable (T, Modifier) -> Unit,
) {
    val rows = entries.distinctBy(id).chunked(columns)
    items(rows, key = { "$group:${id(it.first())}" }, contentType = { group }) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { entry ->
                key(id(entry)) { card(entry, Modifier.weight(1f)) }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SearchCoverCard(title: String, subtitle: String, cover: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    LiquidGlassSurface(modifier = modifier.clickable(onClick = onClick), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AsyncImage(cover.neteaseImageSized(300), null,
                Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .06f)), contentScale = ContentScale.Crop)
            Text(title, Modifier.padding(start = 2.dp, top = 4.dp), fontFamily = CloudySerif,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
