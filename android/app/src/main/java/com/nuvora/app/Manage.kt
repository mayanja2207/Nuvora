package com.nuvora.app

import androidx.compose.foundation.layout.*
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

private val manageClient = OkHttpClient()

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
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(info?.optString("name") ?: "Settings") },
        text = {
            val data = info
            Column {
                if (error.isNotEmpty()) Text(error)
                if (data != null) {
                    val role = data.getString("role")
                    val manager = role == "owner" || role == "admin"
                    if (manager) {
                        OutlinedTextField(name, { name = it.take(48) }, label = { Text("New name") }, singleLine = true)
                        TextButton(onClick = { act("rename", value = name) }, enabled = name.isNotBlank()) { Text("Rename") }
                        if (kind == "group") Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Only admins can send", Modifier.weight(1f))
                            Switch(data.getBoolean("adminsOnly"), { act("adminsOnly", value = it.toString()) })
                        }
                    }
                    val members = data.getJSONArray("members")
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items((0 until members.length()).map { members.getJSONObject(it) }) { person ->
                            val theirs = person.getString("role")
                            val userId = person.getString("id")
                            Column {
                                Text(person.getString("name") + "  • " + theirs, fontSize = 15.sp)
                                Row {
                                    if (role == "owner" && theirs != "owner") TextButton(onClick = { act(if (theirs == "admin") "demote" else "promote", userId) }) {
                                        Text(if (theirs == "admin") "Remove admin" else "Make admin")
                                    }
                                    if (manager && theirs != "owner" && (role == "owner" || theirs != "admin")) {
                                        TextButton(onClick = { act("remove", userId) }) { Text("Remove") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
