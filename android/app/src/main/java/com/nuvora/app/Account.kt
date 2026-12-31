package com.nuvora.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun AccountSecurity(token: String, onDeleted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun close() { mode = ""; current = ""; next = ""; again = ""; message = "" }
    Text("Account", color = Color.White)
    TextButton(onClick = { mode = "password" }) { Text("Change password") }
    TextButton(onClick = { mode = "delete" }) { Text("Delete my account", color = Color(0xFFFF6B6B)) }
    if (mode.isEmpty()) return
    val deleting = mode == "delete"
    AlertDialog(
        onDismissRequest = { close() },
        title = { Text(if (deleting) "Delete account" else "Change password") },
        text = {
            Column {
                if (deleting) Text("Your profile, chats waiting on the server and memberships are removed. This can't be undone.", fontSize = 13.sp)
                OutlinedTextField(current, { current = it }, label = { Text("Current password") }, visualTransformation = PasswordVisualTransformation())
                if (!deleting) {
                    OutlinedTextField(next, { next = it }, label = { Text("New password") }, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(again, { again = it }, label = { Text("Repeat new password") }, visualTransformation = PasswordVisualTransformation())
                    Text("At least 6 characters, including a symbol.", fontSize = 12.sp)
                }
                if (message.isNotEmpty()) Text(message, color = Color(0xFF29D3FF))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && current.isNotEmpty() && (deleting || (next.isNotEmpty() && next == again)),
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            if (deleting) {
                                assistantCall(token, "account/delete", JSONObject().put("password", current))
                                close()
                                onDeleted()
                            } else {
                                assistantCall(token, "account/password", JSONObject().put("current", current).put("password", next))
                                current = ""; next = ""; again = ""
                                message = "Password changed."
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = e.message ?: "Couldn't complete that."
                        }
                        busy = false
                    }
                },
            ) { Text(if (deleting) "Delete forever" else "Save") }
        },
        dismissButton = { TextButton(onClick = { close() }) { Text("Close") } },
    )
}
