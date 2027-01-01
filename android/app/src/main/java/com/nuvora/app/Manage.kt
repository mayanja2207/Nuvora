package com.nuvora.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

private val manageClient = com.nuvora.app.Net.client

/** Owner and admin controls for a group or channel. The server enforces every permission. */
@Composable
fun ManageDialog(token: String, kind: String, id: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    fun request(body: JSONObject?) {
        scope.launch {
            try {
                info = withContext(Dispatchers.IO) {
                    val builder = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/manage/$kind/$id")
                        .header("Authorization", "Bearer $token")
                    if (body != null) builder.post(body.toString().toRequestBody("application/json".toMediaType()))
                    manageClient.newCall(builder.build()).execute().use {
                        val text = it.body!!.string()
                        check(it.isSuccessful) { runCatching { JSONObject(text).getString("error") }.getOrDefault("Server error ${it.code}") }
                        JSONObject(text)
                    }
                }
                error = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Couldn't update"
            }
        }
    }
    LaunchedEffect(id) { request(null) }
    fun act(action: String, userId: String = "", value: String = "") =
        request(JSONObject().put("action", action).put("userId", userId).put("value", value))
    var newMember by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF030624)).verticalScroll(rememberScrollState()).padding(18.dp)) {
            TextButton(onClick = onClose) { Text("‹ Back") }
            val data = info
            if (error.isNotEmpty()) Text(error, color = Color(0xFFFF6B6B))
            if (data == null) Text("Loading…", color = Color.White) else {
                val role = data.getString("role")
                val manager = role == "owner" || role == "admin"
                val members = data.getJSONArray("members")
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    FacePhoto(data.getString("name"), null, 110)
                    Text(data.getString("name"), color = Color.White, fontSize = 24.sp)
                    Text((if (kind == "group") "Group · " else "Channel · ") + data.getInt("count") + " members", color = Color(0xFFAAB8DD))
                }
                if (manager) {
                    Text("Settings", color = Color(0xFF35DFFF), modifier = Modifier.padding(top = 18.dp))
                    OutlinedTextField(name, { name = it.take(48) }, Modifier.fillMaxWidth(), label = { Text("Edit name") }, singleLine = true)
                    TextButton(onClick = { act("rename", value = name); name = "" }, enabled = name.isNotBlank()) { Text("Save name") }
                    if (kind == "group") Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Send new messages", color = Color.White)
                            Text(if (data.getBoolean("adminsOnly")) "Only admins" else "Everyone", color = Color(0xFFAAB8DD), fontSize = 12.sp)
                        }
                        Switch(data.getBoolean("adminsOnly"), { act("adminsOnly", value = it.toString()) })
                    }
                    OutlinedTextField(newMember, { newMember = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Add member by username") }, singleLine = true)
                    TextButton(onClick = { act("add", value = newMember); newMember = "" }, enabled = newMember.isNotBlank()) { Text("➕ Add member") }
                }
                if (manager && kind == "group") {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    Text("Invite link", color = Color(0xFF35DFFF), modifier = Modifier.padding(top = 18.dp))
                    val code = data.optString("invite")
                    if (code.isNotEmpty()) {
                        val link = BuildConfig.API_BASE_URL + "join/" + code
                        Text(link, color = Color.White, fontSize = 12.sp)
                        Row {
                            TextButton(onClick = {
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(android.content.Intent.EXTRA_TEXT, "Join my NUVORA group: $link")
                                context.startActivity(android.content.Intent.createChooser(send, "Share invite"))
                            }) { Text("Share") }
                            TextButton(onClick = { act("revoke") }) { Text("Turn off link") }
                        }
                    } else TextButton(onClick = { act("invite") }) { Text("Create invite link") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Approve who joins by link", color = Color.White, modifier = Modifier.weight(1f))
                        Switch(data.optBoolean("approval"), { act("approval", value = it.toString()) })
                    }
                    val waiting = data.optJSONArray("requests")
                    (0 until (waiting?.length() ?: 0)).map { waiting!!.getJSONObject(it) }.forEach { person ->
                        Text(person.getString("name") + " wants to join", color = Color.White)
                        Row {
                            TextButton(onClick = { act("approveJoin", person.getString("id")) }) { Text("Approve") }
                            TextButton(onClick = { act("rejectJoin", person.getString("id")) }) { Text("Reject") }
                        }
                    }
                }
                Text("Members", color = Color(0xFF35DFFF), modifier = Modifier.padding(top = 18.dp))
                (0 until members.length()).map { members.getJSONObject(it) }.forEach { person ->
                    val theirs = person.getString("role")
                    val userId = person.getString("id")
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        FacePhoto(person.getString("name"), null, 42)
                        Spacer(Modifier.width(12.dp))
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(person.getString("name"), color = Color.White)
                            TierBadge(userId)
                        }
                        if (theirs == "owner" || theirs == "admin") Text(if (theirs == "owner") "Owner" else "Admin", color = Color(0xFF2EE66B), fontSize = 12.sp)
                    }
                    Row {
                        if (role == "owner" && theirs != "owner") TextButton(onClick = { act(if (theirs == "admin") "demote" else "promote", userId) }) {
                            Text(if (theirs == "admin") "Dismiss as admin" else "Make admin")
                        }
                        if (manager && theirs != "owner" && (role == "owner" || theirs != "admin")) TextButton(onClick = { act("remove", userId) }) { Text("Remove") }
                    }
                }
                if (role != "owner") TextButton(onClick = { act("leave"); onClose() }) { Text("Leave", color = Color(0xFFFF6B6B)) }
            }
        }
    }
}
