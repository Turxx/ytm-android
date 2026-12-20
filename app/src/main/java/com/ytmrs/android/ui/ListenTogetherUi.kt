package com.ytmrs.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytmrs.android.jam.JamManager

@Composable
fun ListenTogetherDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by JamManager.state.collectAsState()
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (state.inRoom) "Listen Together" else "Listen Together",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!state.inRoom) {
                    Text(
                        text = "Start a room and share its code. Everyone hears the same song at the same moment.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    var name by remember { mutableStateOf("Guest") }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(32) },
                        label = { Text("Your name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            JamManager.createRoom(name.ifBlank { "Guest" })
                        },
                        enabled = !state.connecting,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Start a room") }

                    Text(
                        text = "or join a room",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    var code by remember { mutableStateOf("") }
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(8) },
                        label = { Text("Room code") },
                        placeholder = { Text("ABC234") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = { JamManager.joinRoom(code, name.ifBlank { "Guest" }) },
                        enabled = code.isNotBlank() && !state.connecting,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Join room") }
                    if (state.connecting) {
                        Text(
                            text = state.status ?: "Connecting…",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "ROOM CODE",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                                letterSpacing = 1.sp
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = state.code,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp
                            )
                            Spacer(Modifier.height(6.dp))
                            TextButton(onClick = {
                                val link = JamManager.shareLink(state.code)
                                clipboard.setPrimaryClip(ClipData.newPlainText("Listen Together", link))
                                JamManager.clearMessage()
                            }) { Text("Copy invite link") }
                        }
                    }
                    Text(
                        text = if (state.isHost) "You are the host. Guests follow your queue and playback."
                        else "You are listening with the host. Your player follows theirs.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "In the room (${state.members.size})",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.members.forEach { member ->
                            val host = member.id == state.host
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = member.name,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                if (host) {
                                    Text(
                                        text = "Host",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                    if (state.isHost) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Let guests control playback",
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = state.control,
                                onCheckedChange = { JamManager.setControl(it, state.queueAllowed) }
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Let guests add songs",
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = state.queueAllowed,
                                onCheckedChange = { JamManager.setControl(state.control, it) }
                            )
                        }
                    } else {
                        Text(
                            text = if (state.control) "The host lets you control playback and add songs."
                            else "Only the host controls playback. You can ask to add songs.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            JamManager.leave()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.isHost) "End room" else "Leave room") }
                }
                if (state.error != null) {
                    Text(
                        text = state.error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp
                    )
                } else if (state.inRoom && state.status != null) {
                    Text(
                        text = state.status.orEmpty(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
