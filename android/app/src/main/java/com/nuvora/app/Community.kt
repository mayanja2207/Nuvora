package com.nuvora.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.font.FontWeight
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

private val communityClient = com.nuvora.app.Net.client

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
            SectionHeading(title, if (joined) "Places you belong to" else "Find your people")
            list.filter { it.getBoolean("joined") == joined && (filter.isEmpty() || it.optString("category") == filter) }.forEach { item ->
                Row(Modifier.fillMaxWidth().neonCard().clickable { if (joined) run { open = JSONObject(communityCall(token, "/" + item.getString("id"))) } }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ring(item.getString("name"))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.getString("name"), color = Color.White)
                        Text("${item.getInt("members")} members · ${item.optString("category")}", color = Color(0xFFAAB8DD), fontSize = 12.sp)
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
            Surface(color = Color(0xFF0B1233)) {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(18.dp)) {
                    Text(detail.getString("name"), color = Color.White, fontSize = 20.sp)
                    Text(detail.getString("description"), color = Color(0xFFAAB8DD))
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
                        Text("Add one of yours. Members who join get access to it.", color = Color(0xFFAAB8DD), fontSize = 12.sp)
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
    val key: String, val name: String, val price: String, val colour: Color, val picture: Int, val perks: List<String>,
)

private val plans = listOf(
    Plan("elite", "ELITE Members", "$5 / month", Color(0xFFFFC21A), R.drawable.badge_elite,
        listOf("Gold crown badge", "Exclusive wallpapers", "Hide your read receipts", "Hide your last seen", "ELITE profile picture")),
    Plan("grand", "Grand Access", "$10 / month", Color(0xFFA64BFF), R.drawable.badge_grand,
        listOf("Grand Access badge", "Everything in ELITE", "Priority support", "Early feature access as it arrives")),
    Plan("sponsor", "Grand Sponsor", "$100 / year", Color(0xFF35DFFF), R.drawable.badge_sponsor,
        listOf("Sponsor badge", "Everything in Grand Access", "Priority support", "Special recognition")),
)

@Composable
fun PremiumDialog(token: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<Plan?>(null) }
    var result by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun send(path: String, body: JSONObject, done: String) {
        scope.launch {
            result = try {
                assistantCall(token, path, body)
                done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "Couldn't send. Try again."
            }
            android.widget.Toast.makeText(context, result, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF05060F)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                TextButton(onClick = onClose) { Text("‹ Back") }
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(R.drawable.plan_header), contentDescription = "Nuvora Premium. Unlock more.",
                    modifier = Modifier.fillMaxWidth(), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                )
                Text("💎 Messaging stays free. Premium adds profile identity, extra customization and supporter perks.",
                    color = Color(0xFFEAF0FF), modifier = Modifier.padding(16.dp))
                plans.forEach { plan ->
                    val mine = Membership.tier == plan.key
                    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                            .background(Color(0xFF0D0F22), shape).border(2.dp, plan.colour, shape).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (plan.key == "elite") Text("★ MOST POPULAR", color = plan.colour, fontSize = 12.sp)
                        androidx.compose.foundation.Image(
                            androidx.compose.ui.res.painterResource(plan.picture), contentDescription = plan.name + " badge",
                            modifier = Modifier.size(130.dp),
                        )
                        Text(plan.name, color = Color.White, fontSize = 23.sp)
                        Text(plan.price, color = plan.colour, fontSize = 26.sp)
                        plan.perks.forEach { Text("✔  $it", color = Color(0xFFEAF0FF), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) }
                        if (mine) {
                            Text("✓ Your plan is active", color = plan.colour, modifier = Modifier.padding(top = 12.dp))
                            OutlinedButton(onClick = {
                                send("badge-photo", JSONObject(), "Your profile picture is now the badge. It shows after a refresh.")
                            }) { Text("Use badge as my profile photo") }
                        } else {
                            Button(
                                onClick = { confirm = plan },
                                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = plan.colour, contentColor = Color(0xFF05060F)),
                            ) { Text("Subscribe Now") }
                        }
                    }
                }
                Column(Modifier.padding(16.dp)) {
                    Text("Your upgrade journey", color = Cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    listOf("Choose a plan", "NUVORA Assistant sends you payment details", "We verify your payment", "Your badge is activated")
                        .forEachIndexed { index, step -> Text("${index + 1}.  $step", color = Color.White, modifier = Modifier.padding(top = 6.dp)) }
                    if (result.isNotEmpty()) Text(result, color = Color(0xFF35DFFF), modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
    }
    confirm?.let { plan ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Are you ready to upgrade?") },
            text = { Text("${plan.name}, ${plan.price}. Your request goes to the administrator for approval.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    send("plan-request", JSONObject().put("tier", plan.key), "Request sent. Watch NUVORA Assistant.")
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Not yet") } },
        )
    }
}

/** Who currently holds a paid plan, as decided by the server. */
object Badges { var tiers by mutableStateOf(emptyMap<String, String>()) }

@Composable
fun BadgeSync(token: String) {
    LaunchedEffect(token) {
        while (true) {
            runCatching {
                val data = JSONObject(assistantCall(token, "badges"))
                Badges.tiers = data.keys().asSequence().associateWith { data.getString(it) }
            }
            delay(60_000)
        }
    }
}

/** The badge that follows a paying member's name. */
@Composable
fun TierBadge(userId: String, size: Int = 20) {
    val plan = plans.find { it.key == Badges.tiers[userId] } ?: return
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(plan.picture), contentDescription = plan.name,
        modifier = Modifier.padding(start = 4.dp).size(size.dp),
    )
    androidx.compose.material3.Icon(
        androidx.compose.ui.res.painterResource(R.drawable.ic_elite_tick), contentDescription = "Verified paid member",
        tint = plan.colour, modifier = Modifier.padding(start = 3.dp).size((size * 0.8f).dp),
    )
}
