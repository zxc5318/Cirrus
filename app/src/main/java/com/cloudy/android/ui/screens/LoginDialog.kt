package com.cloudy.android.ui.screens

import com.cloudy.android.ui.components.*
import com.cloudy.android.ui.components.CloudyGlassSheet
import com.cloudy.android.ui.components.CloudyChoiceChip
import com.cloudy.android.ui.components.CloudySegmentedControl
import com.cloudy.android.ui.components.CloudySlider
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.cloudy.android.data.QrBitmapGenerator
import com.cloudy.android.model.QrPollStatus
import com.cloudy.android.ui.CloudyViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginDialog(vm: CloudyViewModel, onDismiss: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Cookies are credentials; keep them out of saved instance state.
    var cookie by remember { mutableStateOf("") }
    var cookieBusy by remember { mutableStateOf(false) }
    val key by vm.qrLoginKey.collectAsStateWithLifecycle()
    val status by vm.qrPollStatus.collectAsStateWithLifecycle()
    val message by vm.qrStatusMessage.collectAsStateWithLifecycle()
    val error by vm.authError.collectAsStateWithLifecycle()
    val profile by vm.userProfile.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(profile.isLoggedIn) { if (profile.isLoggedIn) onDismiss() }
    LaunchedEffect(error) { if (error != null) cookieBusy = false }
    LaunchedEffect(tab, lifecycle) {
        if (tab == 0) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            vm.startQrLogin()
            try { awaitCancellation() } finally { vm.stopQrLogin() }
        } else vm.stopQrLogin()
    }
    DisposableEffect(Unit) { onDispose { vm.stopQrLogin() } }
    var qrImage by remember(key?.qrUrl) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(key?.qrUrl) {
        key?.qrUrl?.let { url -> qrImage = withContext(Dispatchers.Default) { QrBitmapGenerator.generate(url).asImageBitmap() } }
    }
    CloudyGlassSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CloudySheetHeader("登录网易云音乐", "连接你的歌单与收藏", onDismiss)
            CloudySegmentedControl(listOf(0, 1), tab, { if (it == 0) "扫码登录" else "Cookie 登录" }, { tab = it })
            if (tab == 0) {
                Box(Modifier.size(228.dp).clickable(enabled = status in setOf(QrPollStatus.EXPIRED, QrPollStatus.ERROR)) { vm.startQrLogin() },
                    contentAlignment = Alignment.Center) {
                    qrImage?.let { Image(it, "使用网易云音乐扫描此二维码登录", Modifier.fillMaxSize()) }
                        ?: CircularProgressIndicator()
                    if (status == QrPollStatus.EXPIRED) LiquidGlassSurface {
                        Text("已过期 · 点击刷新", Modifier.padding(20.dp))
                    }
                }
                Text(message)
                Text("请使用网易云音乐 App 扫码", style = MaterialTheme.typography.bodySmall)
                if (status in setOf(QrPollStatus.EXPIRED, QrPollStatus.ERROR)) {
                    TextButton(onClick = vm::startQrLogin) { Text("刷新二维码") }
                }
            } else {
                Text("粘贴自己的 MUSIC_U Cookie，仅保存在本机。", style = MaterialTheme.typography.bodySmall)
                CloudyGlassTextField(value = cookie, onValueChange = { cookie = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("MUSIC_U=…") }, minLines = 3, maxLines = 5,
                    visualTransformation = PasswordVisualTransformation(), enabled = !cookieBusy)
                CloudyGlassButton(onClick = { cookieBusy = true; vm.loginWithCookie(cookie) }, enabled = cookie.isNotBlank() && !cookieBusy) {
                    Text(if (cookieBusy) "正在登录…" else "使用 Cookie 登录")
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
