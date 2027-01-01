package com.nuvora.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

object Assistant { var unread by mutableStateOf(0) }

private val assistantClient = com.nuvora.app.Net.client

suspend fun assistantCall(token: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/" + path).header("Authorization", "Bearer $token")
    if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
    assistantClient.newCall(request.build()).execute().use {
        val text = it.body!!.string()
        check(it.isSuccessful) { runCatching { JSONObject(text).getString("error") }.getOrDefault("Server error ${it.code}") }
        text
    }
}

/** The pinned row for messages and announcements from the NUVORA team. */
@Composable
fun AssistantRow(token: String) {
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(token, open) {
        while (!open) {
            runCatching { Assistant.unread = JSONObject(assistantCall(token, "assistant/unread")).getInt("unread") }
            delay(15_000)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .background(if (Assistant.unread > 0) Color(0xFF2A1F6E) else Color(0xFF0B1233), RoundedCornerShape(16.dp))
            .clickable { open = true }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.nuvora_logo), contentDescription = null, modifier = Modifier.size(46.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("NUVORA Assistant ✔", color = Color.White, fontWeight = FontWeight.Bold)
            Text(if (Assistant.unread > 0) "You have new messages" else "Announcements and help", color = Color(0xFFAAB8DD), fontSize = 13.sp)
        }
        UnreadBadge(Assistant.unread)
    }
    if (open) AssistantChat(token) { open = false }
}

@Composable
private fun AssistantChat(token: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var messages by remember { mutableStateOf(emptyList<JSONObject>()) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(reload) {
        while (true) {
            try {
                val data = JSONArray(assistantCall(token, "assistant"))
                messages = (0 until data.length()).map { data.getJSONObject(it) }
                Assistant.unread = 0
                error = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Can't reach NUVORA."
            }
            delay(5_000)
        }
    }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.scrollToItem(messages.size - 1) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF030624)).padding(12.dp)) {
            TextButton(onClick = onClose) { Text("‹ NUVORA Assistant") }
            Text("Messages here are read by the NUVORA team and are not end-to-end encrypted.", color = Color(0xFFAAB8DD), fontSize = 11.sp)
            LazyColumn(Modifier.weight(1f), state = list) {
                items(messages, key = { it.getString("id") }) { item ->
                    val mine = !item.getBoolean("fromAdmin")
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                        Column(Modifier.widthIn(max = 300.dp).background(if (mine) Color(0xFF4A2BC4) else Color(0xFF17204F), RoundedCornerShape(16.dp)).padding(12.dp)) {
                            if (item.getBoolean("announcement")) Text("📢 Announcement", color = Color(0xFFFFC83D), fontSize = 12.sp)
                            LinkedText(item.getString("body"), Color.White, 15.sp, 20.sp)
                        }
                    }
                }
            }
            if (error.isNotEmpty()) Text(error, color = Color(0xFFFF6B6B))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(draft, { draft = it.take(2000) }, Modifier.weight(1f), placeholder = { Text("Message NUVORA") })
                TextButton(enabled = draft.isNotBlank(), onClick = {
                    val body = draft.trim()
                    draft = ""
                    scope.launch {
                        try {
                            assistantCall(token, "assistant", JSONObject().put("body", body))
                            reload++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: "Not sent."
                            draft = body
                        }
                    }
                }) { Text("Send") }
            }
        }
    }
}
