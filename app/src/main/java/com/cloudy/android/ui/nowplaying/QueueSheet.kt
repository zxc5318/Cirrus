package com.cloudy.android.ui.nowplaying

import com.cloudy.android.ui.components.CloudySheetHeader
import com.cloudy.android.ui.components.CloudyGlassSheet
import com.cloudy.android.ui.components.CloudyChoiceChip
import com.cloudy.android.ui.components.CloudySegmentedControl
import com.cloudy.android.ui.components.CloudySlider
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudy.android.model.PlayMode
import com.cloudy.android.model.Track

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(queue: List<Track>, currentIndex: Int, playMode: PlayMode, onSelectIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit, onCyclePlayMode: () -> Unit, onClearQueue: () -> Unit, onDismiss: () -> Unit) {
    CloudyGlassSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp)) {
            CloudySheetHeader("接下来播放", "${queue.size} 首 · ${playMode.label}", onDismiss)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onCyclePlayMode) { Text(playMode.label) }
                TextButton(onClearQueue, enabled = queue.isNotEmpty()) { Text("清空队列") }
            }
            if (queue.isEmpty()) Text("队列空空的，去发现一首好歌吧。", Modifier.padding(vertical = 32.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                itemsIndexed(queue) { index, track ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (index == currentIndex) MaterialTheme.colorScheme.primary.copy(alpha = .10f) else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { onSelectIndex(index) }.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (index == currentIndex) "♫" else "${index + 1}", Modifier.width(36.dp), color = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = if (index == currentIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artistText, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton({ onRemoveIndex(index) }) { Icon(Icons.Default.Close, "移除 ${track.title}") }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
