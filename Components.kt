package com.jarvis.assistant

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = J.Cyan, unfocusedBorderColor = J.Blue.copy(alpha = 0.45f),
    cursorColor = J.Cyan, focusedTextColor = J.Text, unfocusedTextColor = J.Text,
    focusedLabelColor = J.Cyan, unfocusedLabelColor = J.Muted
)

@Composable
fun MicButton(status: Status, level: Float, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "mic")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "pulse")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "spin")
    val lvl by animateFloatAsState(if (status == Status.LISTENING) level else 0f, label = "lvl")
    val active = status != Status.IDLE
    Box(
        Modifier
            .size(210.dp)
            .semantics { contentDescription = "Microphone button" }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val base = size.minDimension * 0.30f
            val rings = if (active) 3 else 1
            for (i in 0 until rings) {
                val ph = (pulse + i / 3f) % 1f
                drawCircle(
                    J.Cyan.copy(alpha = (1f - ph) * (if (active) 0.35f else 0.14f)),
                    radius = base * (1.15f + ph * 0.55f), center = c, style = Stroke(2.dp.toPx())
                )
            }
            drawCircle(
                Brush.radialGradient(listOf(J.Cyan.copy(alpha = 0.45f), Color.Transparent), center = c, radius = base * 1.9f),
                radius = base * 1.9f, center = c
            )
            val core = base * (1f + lvl * 0.18f)
            drawCircle(Brush.radialGradient(listOf(J.Blue, Color(0xFF0B2A6B)), center = c, radius = core), radius = core, center = c)
            drawCircle(J.Cyan, radius = core, center = c, style = Stroke(3.dp.toPx()))
            if (status == Status.THINKING) {
                drawArc(
                    J.Cyan, startAngle = spin, sweepAngle = 100f, useCenter = false,
                    topLeft = Offset(c.x - core * 1.2f, c.y - core * 1.2f), size = Size(core * 2.4f, core * 2.4f),
                    style = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        Icon(Icons.Filled.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
    }
}

/** Listening bars follow the real microphone level; speaking/thinking bars are decorative (Android doesn't expose TTS amplitude). */
@Composable
fun Waveform(status: Status, level: Float, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "wave")
    val phase by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "phase")
    val lvl by animateFloatAsState(level, label = "lvl")
    Canvas(modifier.fillMaxWidth().height(52.dp)) {
        val n = 41
        val gap = size.width / n
        val mid = size.height / 2
        for (i in 0 until n) {
            val x = i * gap + gap / 2
            val env = 1f - abs(i - n / 2f) / (n / 2f)
            val amp = when (status) {
                Status.LISTENING -> 0.12f + lvl * 0.88f * (0.5f + 0.5f * sin(phase * 2 + i * 0.5f))
                Status.SPEAKING -> 0.25f + 0.55f * abs(sin(phase + i * 0.35f)) * abs(sin(phase * 0.5f + i * 0.13f))
                Status.THINKING -> 0.1f + 0.5f * max(0f, sin(phase * 1.5f - i * 0.3f))
                Status.IDLE -> 0.06f + 0.04f * sin(phase + i * 0.4f)
            }
            val h = size.height * 0.9f * amp * (0.35f + 0.65f * env)
            drawLine(
                lerp(J.Blue, J.Cyan, env), Offset(x, mid - h / 2), Offset(x, mid + h / 2),
                strokeWidth = gap * 0.5f, cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun Bubble(m: ChatMessage) {
    val user = m.fromUser
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier.widthIn(max = 300.dp).clip(shape)
                .background(if (user) J.Blue.copy(alpha = 0.35f) else J.Panel)
                .border(1.dp, if (user) J.Blue.copy(alpha = 0.6f) else J.Cyan.copy(alpha = 0.35f), shape)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) { Text(m.text, color = J.Text, fontSize = 15.sp) }
    }
}

@Composable
fun ConfirmCard(p: Pending, onYes: () -> Unit, onNo: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = J.Panel),
        border = BorderStroke(1.dp, J.Cyan.copy(alpha = 0.6f))
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(p.prompt, color = J.Text)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onYes, colors = ButtonDefaults.buttonColors(containerColor = J.Cyan, contentColor = J.Black)) { Text("Yes") }
                OutlinedButton(onClick = onNo) { Text("No") }
            }
        }
    }
}

@Composable
fun InputBar(onSend: (String) -> Unit) {
    var v by remember { mutableStateOf("") }
    val send = { if (v.isNotBlank()) { onSend(v); v = "" } }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = v, onValueChange = { v = it }, modifier = Modifier.weight(1f),
            placeholder = { Text("Type to JARVIS…", color = J.Muted) },
            singleLine = true, shape = RoundedCornerShape(28.dp), colors = fieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() })
        )
        IconButton(onClick = { send() }) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = J.Cyan) }
    }
}

@Composable
fun TextDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = J.Navy, title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, modifier = Modifier.fillMaxWidth(), colors = fieldColors(), minLines = 2) },
        confirmButton = { TextButton(onClick = { if (v.isNotBlank()) onSave(v.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ConfirmDialog(text: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = J.Navy, text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel, color = J.Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = J.Panel.copy(alpha = 0.8f)),
        border = BorderStroke(1.dp, J.Blue.copy(alpha = 0.35f))
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = J.Cyan, fontSize = 16.sp, letterSpacing = 1.sp)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}
