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

private class Plan(
    val key: String, val name: String, val price: String, val colour: Color, val picture: Int,
    val perks: List<Pair<String, String>>,
)

private val plans = listOf(
    Plan("free", "Premium", "Free for everyone", Color(0xFF29D3FF), R.drawable.nuvora_logo, listOf(
        "Private messages" to "End-to-end encrypted chats and groups, with replies, reactions, editing and delete for everyone",
        "Voice notes and media" to "Voice notes, photos, videos and files up to 10 MB",
        "Calls" to "Voice and video calls, and group voice calls for up to 4",
        "Spaces" to "Groups, channels and communities",
        "Status" to "24-hour updates with photos and videos",
        "Privacy" to "App lock, blocking and disappearing messages",
    )),
    Plan("elite", "ELITE Members", "$5 a month", Color(0xFFFFC83D), R.drawable.art_premium, listOf(
        "Gold crown badge" to "People you chat with see it under your name",
        "Private viewing" to "Hide read receipts and last seen, and still see others'",
        "ELITE wallpapers" to "Three exclusive chat colours",
        "Everything in Premium" to "All the free features",
    )),
    Plan("grand", "Grand Access", "$10 a month", Color(0xFFB98CFF), R.drawable.art_splash, listOf(
        "Everything in ELITE" to "With your own Grand Access badge",
        "Animated profile and stickers" to "Coming soon, not available yet",
        "Chat folders and early features" to "Coming soon, not available yet",
    )),
    Plan("sponsor", "Grand Sponsor", "$100 a year", Color(0xFF2EE66B), R.drawable.art_premium, listOf(
        "Everything in Grand Access" to "With a Sponsor badge",
        "Support NUVORA" to "Your payment helps keep the service running",
    )),
)

@Composable
fun PremiumDialog(token: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Plan?>(null) }
    var confirm by remember { mutableStateOf<Plan?>(null) }
    var result by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onClose) {
        Surface(color = Color(0xFF0B1030)) {
            Column(Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                val plan = open
                if (plan == null) {
                    Text("Choose a plan", color = Color.White, fontSize = 22.sp)
                    plans.forEach { item ->
                        Button(
                            onClick = { open = item; result = "" },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(64.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = item.colour, contentColor = Color(0xFF030624)),
                        ) { Text(item.name + "  ·  " + item.price + if (Membership.tier == item.key) "  ✓" else "", fontSize = 16.sp) }
                    }
                    TextButton(onClick = onClose) { Text("Close") }
                } else {
                    TextButton(onClick = { open = null }) { Text("‹ All plans") }
                    androidx.compose.foundation.Image(
                        androidx.compose.ui.res.painterResource(plan.picture), contentDescription = plan.name,
                        modifier = Modifier.fillMaxWidth().height(190.dp),
                    )
                    Text(plan.name, color = plan.colour, fontSize = 24.sp)
                    Text(plan.price, color = Color.White)
                    plan.perks.forEach { (title, detail) ->
                        Column(Modifier.padding(top = 10.dp)) {
                            Text("✦ $title", color = Color(0xFFEAF0FF), fontSize = 16.sp)
                            Text(detail, color = Color(0xFFA6B5D8), fontSize = 13.sp)
                        }
                    }
                    if (plan.key != "free" && Membership.tier != plan.key) {
                        Button(onClick = { confirm = plan }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("Upgrade") }
                    }
                    if (result.isNotEmpty()) Text(result, color = Color(0xFF29D3FF), modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
    }
    confirm?.let { plan ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Are you ready to upgrade?") },
            text = { Text("${plan.name}, ${plan.price}. Your request goes to the administrator for approval. NUVORA Assistant will tell you how to pay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        result = try {
                            assistantCall(token, "plan-request", JSONObject().put("tier", plan.key))
                            "Request sent for approval. Watch NUVORA Assistant."
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            e.message ?: "Couldn't send. Try again."
                        }
                    }
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Not yet") } },
        )
    }
}

/** The badge of a paying member, shown under their name. */
@Composable
fun TierBadge(token: String, userId: String) {
    var tier by remember(userId) { mutableStateOf("free") }
    LaunchedEffect(userId) {
        if (userId.isNotEmpty()) runCatching {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/plan/" + userId)
                    .header("Authorization", "Bearer $token").build()
                communityClient.newCall(request).execute().use { JSONObject(it.body!!.string()).optString("tier", "free") }
            }
        }.onSuccess { tier = it }
    }
    val plan = plans.find { it.key == tier && it.key != "free" } ?: return
    Text("👑 " + plan.name, color = plan.colour, fontSize = 11.sp)
}
