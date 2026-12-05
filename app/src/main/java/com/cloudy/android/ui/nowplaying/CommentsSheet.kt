package com.cloudy.android.ui.nowplaying

import com.cloudy.android.ui.components.*
import com.cloudy.android.ui.components.CloudyGlassSheet
import com.cloudy.android.ui.components.CloudyChoiceChip
import com.cloudy.android.ui.components.CloudySegmentedControl
import com.cloudy.android.ui.components.CloudySlider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudy.android.model.CommentItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(comments: List<CommentItem>, isLoading: Boolean, isLoggedIn: Boolean,
    onPostComment: (String) -> Unit, onDismiss: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    CloudyGlassSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            CloudySheetHeader("此刻的共鸣", "${comments.size} 条评论", onDismiss)
            if (isLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp))
            if (!isLoading && comments.isEmpty()) Text("还没有评论，留下你的听歌心情。", Modifier.padding(vertical = 24.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 440.dp), contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                items(comments, key = { it.commentId }) { comment ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AsyncImage(comment.avatarUrl, null, Modifier.size(36.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(comment.nickname, style = MaterialTheme.typography.labelLarge)
                            Text(comment.content, style = MaterialTheme.typography.bodyMedium)
                            Text("${comment.timeStr}  ·  ♡ ${comment.likedCount}", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CloudyGlassTextField(draft, { draft = it.take(2000) }, Modifier.weight(1f), enabled = isLoggedIn,
                    placeholder = { Text(if (isLoggedIn) "说说这首歌…" else "登录后参与评论") }, maxLines = 3)
                TextButton(onClick = { val text = draft.trim(); if (text.isNotEmpty()) { onPostComment(text); draft = "" } },
                    enabled = isLoggedIn && draft.isNotBlank()) { Text("发送") }
            }
        }
    }
}
