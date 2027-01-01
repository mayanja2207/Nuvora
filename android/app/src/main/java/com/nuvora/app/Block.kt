package com.nuvora.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Asks why, and can report to NUVORA. No message text is sent with a report. */
@Composable
fun BlockDialog(name: String, onDismiss: () -> Unit, onBlock: (reason: String, report: Boolean) -> Unit) {
    var reason by remember { mutableStateOf("Spam") }
    var report by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Block $name") },
        text = {
            Column {
                Text("$name won't be able to message or call you, and won't be told.", fontSize = 13.sp)
                listOf("Spam", "Scam or fraud", "Harassment", "No longer needed", "Other").forEach { item ->
                    Row(Modifier.fillMaxWidth().clickable { reason = item }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = reason == item, onClick = { reason = item })
                        Text(item)
                    }
                }
                Row(Modifier.fillMaxWidth().clickable { report = !report }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = report, onCheckedChange = { report = it })
                    Text("Report to NUVORA")
                }
            }
        },
        confirmButton = { Button(onClick = { onBlock(reason, report) }) { Text("Block") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Replaces the message box while someone is blocked. */
@Composable
fun BlockedBar(onDelete: () -> Unit, onUnblock: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("You blocked this person.", color = Color(0xFFAAB8DD), fontSize = 13.sp)
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = onDelete) { Text("🗑 Delete chat", color = Color(0xFFFF6B6B)) }
            TextButton(onClick = onUnblock) { Text("⊘ Unblock", color = Color(0xFF2EE66B)) }
        }
    }
}
