package com.nuvora.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private val communityClient = OkHttpClient()

private suspend fun communityCall(token: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/communities" + path).header("Authorization", "Bearer $token")
    if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
    communityClient.newCall(request.build()).execute().use {
        val text = it.body!!.string()
        check(it.isSuccessful) { runCatching { JSONObject(text).getString("error") }.getOrDefault("Server error ${it.code}") }
        text
    }
}

private fun objects(list: JSONArray) = (0 until list.length()).map { list.getJSONObject(it) }

/** Communities gather related groups and channels in one place. */
@Composable
fun CommunitiesPage(token: String, groups: List<Pair<String, String>>, channels: List<Pair<String, String>>, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(emptyList<JSONObject>()) }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    fun run(action: suspend () -> Unit) {
        scope.launch {
            try { action(); message = "" }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "Something went wrong" }
        }
    }
    suspend fun reload() { list = objects(JSONArray(communityCall(token, ""))) }
    LaunchedEffect(token) { run { reload() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Banner("Find your people", "Join communities", "Create") { creating = true }
        if (message.isNotEmpty()) Text(message, color = Color(0xFFFF6B6B))
        listOf("Your communities" to true, "Discover" to false).forEach { (title, joined) ->
            Text(title, color = Color.White, fontSize = 17.sp, modifier = Modifier.padding(top = 14.dp))
            list.filter { it.getBoolean("joined") == joined }.forEach { item ->
                Row(Modifier.fillMaxWidth().clickable { if (joined) run { open = JSONObject(communityCall(token, "/" + item.getString("id"))) } }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ring(item.getString("name"))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.getString("name"), color = Color.White)
                        Text("${item.getInt("members")} members", color = Color(0xFFA6B5D8), fontSize = 12.sp)
                    }
                    if (!joined) Button(onClick = {
                        run { communityCall(token, "/" + item.getString("id"), JSONObject().put("action", "join")); reload(); onChanged() }
                    }) { Text("Join") }
                }
            }
        }
    }
    if (creating) AlertDialog(
        onDismissRequest = { creating = false },
        title = { Text("New community") },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(48) }, label = { Text("Name") })
                OutlinedTextField(about, { about = it.take(280) }, label = { Text("Description") })
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                creating = false
                run { communityCall(token, "", JSONObject().put("name", name).put("description", about)); name = ""; about = ""; reload() }
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } },
    )
    open?.let { detail ->
        val id = detail.getString("id")
        val owner = detail.getBoolean("owner")
        fun act(action: String, kind: String = "", target: String = "") = run {
            communityCall(token, "/$id", JSONObject().put("action", action).put("kind", kind).put("targetId", target))
            open = if (action == "leave") null else JSONObject(communityCall(token, "/$id"))
            reload(); onChanged()
        }
        Dialog(onDismissRequest = { open = null }) {
            Surface(color = Color(0xFF10163A)) {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(18.dp)) {
                    Text(detail.getString("name"), color = Color.White, fontSize = 20.sp)
                    Text(detail.getString("description"), color = Color(0xFFA6B5D8))
                    Text("Linked groups and channels", color = Color.White, modifier = Modifier.padding(top = 10.dp))
                    objects(detail.getJSONArray("links")).forEach { Text("• ${it.getString("name")} (${it.getString("kind")})", color = Color.White) }
                    if (owner) {
                        Text("Add one of yours. Members who join get access to it.", color = Color(0xFFA6B5D8), fontSize = 12.sp)
                        groups.forEach { (groupId, groupName) -> TextButton(onClick = { act("link", "group", groupId) }) { Text("+ group: $groupName") } }
                        channels.forEach { (channelId, channelName) -> TextButton(onClick = { act("link", "channel", channelId) }) { Text("+ channel: $channelName") } }
                    } else TextButton(onClick = { act("leave") }) { Text("Leave community") }
                    TextButton(onClick = { open = null }) { Text("Close") }
                }
            }
        }
    }
}

@Composable
fun PremiumDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("👑 NUVORA Premium") },
        text = {
            Column {
                Text(if (Membership.premium) "You are a Premium member." else "Premium is granted by the NUVORA administrator.")
                Spacer(Modifier.height(8.dp))
                Text("✓ Hide your read receipts and last seen, and still see others'.")
                if (!Membership.premium) Text("Ask for it with Report a problem in Settings.", fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
