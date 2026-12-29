package com.nuvora.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
private val categories = listOf("General", "Education", "Technology", "Entertainment", "Business", "Gaming", "Sports")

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
    var filter by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("General") }
    var approval by remember { mutableStateOf(false) }
    var editName by remember(open) { mutableStateOf(open?.optString("name").orEmpty()) }
    var editAbout by remember(open) { mutableStateOf(open?.optString("description").orEmpty()) }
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
        LazyRow { items(categories) { item -> TextButton(onClick = { filter = if (filter == item) "" else item }) { Text(if (filter == item) "● $item" else item) } } }
        listOf("Your communities" to true, "Discover" to false).forEach { (title, joined) ->
            Text(title, color = Color.White, fontSize = 17.sp, modifier = Modifier.padding(top = 14.dp))
            list.filter { it.getBoolean("joined") == joined && (filter.isEmpty() || it.optString("category") == filter) }.forEach { item ->
                Row(Modifier.fillMaxWidth().clickable { if (joined) run { open = JSONObject(communityCall(token, "/" + item.getString("id"))) } }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ring(item.getString("name"))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.getString("name"), color = Color.White)
                        Text("${item.getInt("members")} members · ${item.optString("category")}", color = Color(0xFFA6B5D8), fontSize = 12.sp)
                    }
                    if (!joined) Button(enabled = !item.optBoolean("requested"), onClick = {
                        run { communityCall(token, "/" + item.getString("id"), JSONObject().put("action", "join")); reload(); onChanged() }
                    }) { Text(if (item.optBoolean("requested")) "Requested" else if (item.optBoolean("approval")) "Ask to join" else "Join") }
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
                LazyRow { items(categories) { item -> TextButton(onClick = { category = item }) { Text(if (category == item) "● $item" else item) } } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Approve who joins", Modifier.weight(1f))
                    Switch(approval, { approval = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                creating = false
                run { communityCall(token, "", JSONObject().put("name", name).put("description", about).put("category", category).put("approval", approval)); name = ""; about = ""; reload() }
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
                        OutlinedTextField(editName, { editName = it.take(48) }, label = { Text("Name") })
                        OutlinedTextField(editAbout, { editAbout = it.take(280) }, label = { Text("Description") })
                        TextButton(enabled = editName.isNotBlank(), onClick = {
                            run {
                                communityCall(token, "/$id", JSONObject().put("action", "edit").put("name", editName).put("description", editAbout))
                                open = JSONObject(communityCall(token, "/$id")); reload()
                            }
                        }) { Text("Save changes") }
                        objects(detail.optJSONArray("requests") ?: JSONArray()).forEach { person ->
                            Text(person.getString("name") + " wants to join", color = Color.White)
                            Row {
                                TextButton(onClick = { act("approve", target = person.getString("id")) }) { Text("Approve") }
                                TextButton(onClick = { act("reject", target = person.getString("id")) }) { Text("Reject") }
                            }
                        }
                        Text("Members", color = Color.White)
                        objects(detail.optJSONArray("members") ?: JSONArray()).forEach { person ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(person.getString("name"), color = Color.White, modifier = Modifier.weight(1f))
                                if (!person.getBoolean("owner")) TextButton(onClick = { act("remove", target = person.getString("id")) }) { Text("Remove") }
                            }
                        }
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
        title = { Text("NUVORA ELITE ACCESS") },
        text = {
            Column {
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(R.drawable.art_premium), contentDescription = "Premium badge",
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                )
                Text("Every NUVORA user is Premium, free of charge.")
                Text(if (Membership.premium) "You have joined ELITE ACCESS." else "ELITE ACCESS costs UGX 15,000 a month.")
                Spacer(Modifier.height(8.dp))
                Text("✓ Hide your read receipts and last seen, and still see others'.")
                if (!Membership.premium) Text("To join, send a message with Report a problem in Settings.", fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
