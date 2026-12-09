package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private fun openAppSettings(ctx: Context) {
    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// ------------------------------------------------------------------ HOME
@Composable
fun HomeScreen(vm: JarvisViewModel, micDenied: Boolean, onMic: () -> Unit) {
    val ctx = LocalContext.current
    val status by vm.status.collectAsState()
    val level by vm.level.collectAsState()
    val partial by vm.partial.collectAsState()
    val messages by vm.messages.collectAsState()
    val pending by vm.pending.collectAsState()
    val settings by vm.settings.collectAsState()
    val ai by vm.aiState.collectAsState()
    val ttsReady by vm.ttsReady.collectAsState()

    val hour = remember { LocalTime.now().hour }
    val greet = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Hello" }
    val name = if (settings.userName.isBlank()) "" else ", ${settings.userName}"
    val (statusText, hint) = when (status) {
        Status.IDLE -> "Ready" to "Tap to speak"
        Status.LISTENING -> "Listening…" to "Tap again to finish"
        Status.THINKING -> "Thinking…" to "Tap to cancel"
        Status.SPEAKING -> "Speaking…" to "Tap to interrupt"
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(8.dp))
        Text("JARVIS", color = J.Cyan, fontSize = 32.sp, fontWeight = FontWeight.Light, letterSpacing = 12.sp)
        Text("$greet$name.", color = J.Text, fontSize = 17.sp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(statusText, color = J.Cyan, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text("•  $ai", color = J.Muted, fontSize = 12.sp)
        }
        MicButton(status, level, onMic)
        Text(hint, color = J.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(4.dp))
        Waveform(status, level)
        if (partial.isNotBlank()) Text("“$partial”", color = J.Text, fontSize = 15.sp, textAlign = TextAlign.Center)
        if (micDenied) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Microphone is off — you can type below.", color = J.Danger, fontSize = 12.sp)
                TextButton(onClick = { openAppSettings(ctx) }) { Text("Open settings") }
            }
        }
        if (!ttsReady) Text("Voice output unavailable on this phone — replies are text only.", color = J.Danger, fontSize = 12.sp)

        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Bottom) {
            messages.takeLast(3).forEach { Bubble(it) }
        }
        pending?.let { ConfirmCard(it, { vm.confirm(true) }, { vm.confirm(false) }) }
        InputBar { vm.submit(it) }
    }
}

// ------------------------------------------------------------------ CHAT
@Composable
fun ChatScreen(vm: JarvisViewModel) {
    val messages by vm.messages.collectAsState()
    val pending by vm.pending.collectAsState()
    val status by vm.status.collectAsState()
    val state = rememberLazyListState()
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) state.animateScrollToItem(messages.size - 1) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Conversation", color = J.Cyan, fontSize = 22.sp, modifier = Modifier.weight(1f))
            if (status == Status.THINKING) CircularProgressIndicator(Modifier.size(20.dp), color = J.Cyan, strokeWidth = 2.dp)
            IconButton(onClick = { confirmClear = true }) { Icon(Icons.Filled.Delete, "Clear history", tint = J.Muted) }
        }
        if (messages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("No messages yet.\nTry “open YouTube”, “what time is it?” or “remind me to study at 7 PM”.", color = J.Muted, textAlign = TextAlign.Center)
            }
        } else {
            LazyColumn(Modifier.weight(1f), state = state) { items(messages, key = { it.id }) { Bubble(it) } }
        }
        pending?.let { ConfirmCard(it, { vm.confirm(true) }, { vm.confirm(false) }) }
        InputBar { vm.submit(it) }
    }
    if (confirmClear) ConfirmDialog("Delete the whole conversation history?", "Delete", { confirmClear = false }) { vm.clearChat() }
}

// ------------------------------------------------------------------ MEMORY
@Composable
fun MemoryScreen(vm: JarvisViewModel) {
    val items by vm.memories.collectAsState()
    var editing by remember { mutableStateOf<Memory?>(null) }
    var adding by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Memory", color = J.Cyan, fontSize = 22.sp, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text("Add") }
        }
        Text("Saved only on this phone, only when you approve it. You can edit or delete anything.", color = J.Muted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing saved yet.\nSay “remember that my favourite colour is blue”.", color = J.Muted, textAlign = TextAlign.Center)
            }
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.id }) { m ->
                Card(colors = CardDefaults.cardColors(containerColor = J.Panel), border = BorderStroke(1.dp, J.Blue.copy(alpha = 0.35f))) {
                    Row(Modifier.padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m.text, color = J.Text, modifier = Modifier.weight(1f))
                        IconButton(onClick = { editing = m }) { Icon(Icons.Filled.Edit, "Edit", tint = J.Cyan) }
                        IconButton(onClick = { vm.deleteMemory(m) }) { Icon(Icons.Filled.Delete, "Delete", tint = J.Danger) }
                    }
                }
            }
        }
    }
    if (adding) TextDialog("New memory", "", { adding = false }) { vm.addMemory(it); adding = false }
    editing?.let { m -> TextDialog("Edit memory", m.text, { editing = null }) { vm.updateMemory(m, it); editing = null } }
}

// ------------------------------------------------------------------ REMINDERS
@Composable
fun RemindersScreen(vm: JarvisViewModel) {
    val ctx = LocalContext.current
    val items by vm.reminders.collectAsState()
    var adding by remember { mutableStateOf(false) }
    val notifOn = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    val exactOk = ReminderScheduler.canExact(ctx)

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Reminders", color = J.Cyan, fontSize = 22.sp, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text("Add") }
        }
        Text("Or just say: “remind me to study at 7 PM” or “remind me tomorrow to finish my assignment”.", color = J.Muted, fontSize = 12.sp)
        if (!notifOn) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notifications are off, so reminders can't alert you.", color = J.Danger, fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Fix") }
            }
        }
        if (!exactOk && Build.VERSION.SDK_INT >= 31) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Exact alarms are off; reminders may arrive a few minutes late.", color = J.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Allow") }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No upcoming reminders.", color = J.Muted) }
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.id }) { r ->
                Card(colors = CardDefaults.cardColors(containerColor = J.Panel), border = BorderStroke(1.dp, J.Blue.copy(alpha = 0.35f))) {
                    Row(Modifier.padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.text, color = J.Text)
                            Text(fmtWhen(r.triggerAt), color = J.Cyan, fontSize = 12.sp)
                        }
                        IconButton(onClick = { vm.cancelReminder(r) }) { Icon(Icons.Filled.Close, "Cancel reminder", tint = J.Danger) }
                    }
                }
            }
        }
    }
    if (adding) AddReminderDialog({ adding = false }) { t, at -> vm.addReminder(t, at); adding = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddReminderDialog(onDismiss: () -> Unit, onAdd: (String, Long) -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var tomorrow by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val now = remember { LocalTime.now() }
    val tp = rememberTimePickerState(now.hour, now.minute, DateFormat.is24HourFormat(ctx))
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = J.Navy, title = { Text("New reminder") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(text, { text = it }, label = { Text("What should I remind you?") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !tomorrow, onClick = { tomorrow = false }, label = { Text("Today") })
                    FilterChip(selected = tomorrow, onClick = { tomorrow = true }, label = { Text("Tomorrow") })
                }
                Spacer(Modifier.height(12.dp))
                TimeInput(state = tp)
                error?.let { Text(it, color = J.Danger, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val at = LocalDate.now().plusDays(if (tomorrow) 1 else 0).atTime(tp.hour, tp.minute)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                if (text.isBlank()) error = "Please enter a reminder text."
                else if (at <= System.currentTimeMillis()) error = "That time has already passed."
                else onAdd(text.trim(), at)
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ------------------------------------------------------------------ SETTINGS
@Composable
fun SettingsScreen(vm: JarvisViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val ai by vm.aiState.collectAsState()
    val ttsReady by vm.ttsReady.collectAsState()
    var voiceDialog by remember { mutableStateOf(false) }
    var wipe by remember { mutableStateOf(false) }
    val sw = SwitchDefaults.colors(checkedTrackColor = J.Cyan, checkedThumbColor = J.Black)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Settings", color = J.Cyan, fontSize = 22.sp)

        SectionCard("PROFILE") {
            OutlinedTextField(s.userName, { v -> vm.updateSettings { it.copy(userName = v) } }, label = { Text("What should I call you?") },
                singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
        }

        SectionCard("VOICE") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speak replies aloud", color = J.Text, modifier = Modifier.weight(1f))
                Switch(s.speak, { v -> vm.updateSettings { it.copy(speak = v) } }, colors = sw)
            }
            if (!ttsReady) {
                Text("No text-to-speech voice is available. Install voice data to hear me.", color = J.Danger, fontSize = 12.sp)
                TextButton(onClick = {
                    try { ctx.startActivity(Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { vm.postNotice("Open Android Settings → Text-to-speech output to install a voice.") }
                }) { Text("Install voice data") }
            } else {
                Row {
                    OutlinedButton(onClick = { voiceDialog = true }) { Text("Choose voice") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { vm.testVoice() }) { Text("Test") }
                }
                Text("Android doesn't label voice gender; I pick a female-sounding voice when I can, but you can choose any installed one.", color = J.Muted, fontSize = 11.sp)
            }
        }

        SectionCard("AI BRAIN") {
            Text("Status: $ai", color = J.Text, fontSize = 13.sp)
            Text("Offline mode is always available: basic chat, time, maths, jokes, plus all app/reminder/memory commands. " +
                "Claude is optional and gives much smarter conversation.", color = J.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Use Claude (online)", color = J.Text, modifier = Modifier.weight(1f))
                Switch(s.useClaude, { v -> vm.updateSettings { it.copy(useClaude = v) } }, colors = sw)
            }
            if (s.useClaude) {
                OutlinedTextField(s.apiKey, { v -> vm.updateSettings { it.copy(apiKey = v.trim()) } }, label = { Text("Anthropic API key") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(s.model, { v -> vm.updateSettings { it.copy(model = v.trim()) } }, label = { Text("Model") },
                    singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Share saved memories with Claude", color = J.Text, fontSize = 14.sp)
                        Text("Off by default. When on, your memories are sent with each message.", color = J.Muted, fontSize = 11.sp)
                    }
                    Switch(s.shareMemories, { v -> vm.updateSettings { it.copy(shareMemories = v) } }, colors = sw)
                }
                OutlinedButton(onClick = { vm.testClaude() }) { Text("Test connection") }
                Spacer(Modifier.height(6.dp))
                Text("Cost: the Claude API is pay-as-you-go, billed per token, and separate from any Claude chat subscription. " +
                    "Short voice chats are cheap, and smaller models cost less — see anthropic.com/pricing. " +
                    "Create a key at console.anthropic.com and set a spending limit there. " +
                    "Your key is stored encrypted on this phone and sent only to api.anthropic.com. Your messages are sent to Anthropic when Claude is on.",
                    color = J.Muted, fontSize = 11.sp)
            }
        }

        SectionCard("PERMISSIONS") {
            Text("Microphone: " + if (hasMic(ctx)) "allowed" else "not allowed", color = J.Text, fontSize = 13.sp)
            Text("Notifications: " + if (NotificationManagerCompat.from(ctx).areNotificationsEnabled()) "allowed" else "off", color = J.Text, fontSize = 13.sp)
            OutlinedButton(onClick = { openAppSettings(ctx) }) { Text("Open app permissions") }
        }

        SectionCard("PRIVACY") {
            Text("Conversations, memories and reminders are stored only on this phone. Nothing is sent anywhere unless you turn Claude on. " +
                "Speech recognition is done by your phone's speech service (Google's, on most devices), which may use the internet.", color = J.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { wipe = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = J.Danger)) { Text("Delete all my data") }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (voiceDialog) {
        val voices = remember { vm.voices() }
        AlertDialog(
            onDismissRequest = { voiceDialog = false }, containerColor = J.Navy, title = { Text("Choose voice") },
            text = {
                if (voices.isEmpty()) Text("No alternative voices found.")
                else LazyColumn { items(voices, key = { it.name }) { v ->
                    TextButton(onClick = { vm.chooseVoice(v.name); vm.testVoice(); voiceDialog = false }, modifier = Modifier.fillMaxWidth()) {
                        Text(v.name + if (v.name == s.voiceName) "  ✓" else "", modifier = Modifier.fillMaxWidth(), color = J.Text, fontSize = 13.sp)
                    }
                } }
            },
            confirmButton = { TextButton(onClick = { voiceDialog = false }) { Text("Close") } }
        )
    }
    if (wipe) ConfirmDialog("Delete all conversations, memories and reminders? This can't be undone.", "Delete all", { wipe = false }) { vm.wipeAll() }
}
