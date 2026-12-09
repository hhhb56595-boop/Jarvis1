package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { JarvisTheme { JarvisRoot() } }
    }
}

fun hasMic(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
fun JarvisRoot(vm: JarvisViewModel = viewModel()) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var micDenied by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val notice by vm.notice.collectAsState()

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        micDenied = !ok
        if (ok) vm.onMicClick()
        else vm.postNotice("Microphone permission was denied. You can still type to me, or enable it in the app settings.")
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(notice) {
        notice?.let { snack.showSnackbar(it); vm.clearNotice() }
    }

    val onMic: () -> Unit = {
        if (hasMic(ctx)) { micDenied = false; vm.onMicClick() } else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    val tabs = listOf(
        "Home" to Icons.Filled.Home,
        "Chat" to Icons.AutoMirrored.Filled.Chat,
        "Memory" to Icons.Filled.Memory,
        "Reminders" to Icons.Filled.Alarm,
        "Settings" to Icons.Filled.Settings
    )

    HudBackground {
        Scaffold(
            modifier = Modifier.imePadding(),
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snack) },
            bottomBar = {
                NavigationBar(containerColor = J.Navy.copy(alpha = 0.92f)) {
                    tabs.forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { tab = i },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = J.Black, selectedTextColor = J.Cyan, indicatorColor = J.Cyan,
                                unselectedIconColor = J.Muted, unselectedTextColor = J.Muted
                            )
                        )
                    }
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad)) {
                Crossfade(targetState = tab, label = "tab") { t ->
                    when (t) {
                        0 -> HomeScreen(vm, micDenied, onMic)
                        1 -> ChatScreen(vm)
                        2 -> MemoryScreen(vm)
                        3 -> RemindersScreen(vm)
                        else -> SettingsScreen(vm)
                    }
                }
            }
        }
    }
}
