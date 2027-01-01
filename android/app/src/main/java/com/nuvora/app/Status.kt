package com.nuvora.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private val web = com.nuvora.app.Net.client
private val backgrounds = listOf(Color(0xFF141D49), Color(0xFF6D28D9), Color(0xFF0369A1), Color(0xFF9D174D), Color(0xFF065F46))
private val Ink = Color(0xFFEAF0FF)
private val Muted = Color(0xFFAAB8DD)

private suspend fun call(token: String, path: String, method: String = "GET", body: JSONObject? = null): String = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/" + path)
        .header("Authorization", "Bearer $token")
        .method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
    web.newCall(request.build()).execute().use {
        check(it.isSuccessful) { "Server error ${it.code}. Is the server updated?" }
        it.body!!.string()
    }
}

private fun toast(context: Context, e: Throwable) = Toast.makeText(context, e.message ?: "Something went wrong", Toast.LENGTH_LONG).show()

private fun smallPhoto(context: Context, uri: Uri): String {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) sample *= 2
    val bitmap = context.contentResolver.openInputStream(uri)!!.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }!!
    val out = java.io.ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 75, out)
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}

/** Status updates disappear after 24 hours. */
@Composable
fun StatusPage(token: String, people: List<Pair<String, String>>, onReply: (String, String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var background by remember { mutableStateOf(0) }
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    var feed by remember { mutableStateOf(emptyList<JSONObject>()) }
    var draft by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    var reload by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(reload) {
        while (true) {
            try {
                val list = JSONArray(call(token, "statuses"))
                feed = (0 until list.length()).map { list.getJSONObject(it) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(context, e) }
            delay(20_000)
        }
    }
    fun post(photo: Uri?) {
        scope.launch {
            busy = true
            try {
                val body = JSONObject().put("text", draft.trim()).put("audience", JSONArray(people.map { it.first }.filter { it !in hidden })).put("only", hidden.isNotEmpty()).put("background", background)
                if (photo != null) body.put("photo", withContext(Dispatchers.IO) { smallPhoto(context, photo) })
                call(token, "statuses", "POST", body)
                draft = ""; reload++
            } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(context, e) }
            busy = false
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) post(it) }
    var reply by remember(open) { mutableStateOf("") }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val video = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(65536)
                        while (true) {
                            val n = input.read(chunk)
                            if (n < 0) break
                            check(out.size() + n <= 6 * 1024 * 1024) { "Videos can be up to 6 MB" }
                            out.write(chunk, 0, n)
                        }
                        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    }
                }
                call(token, "statuses", "POST", JSONObject().put("text", draft.trim()).put("audience", JSONArray(people.map { it.first }.filter { it !in hidden })).put("only", hidden.isNotEmpty()).put("background", background).put("video", video))
                draft = ""; reload++
            } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(context, e) }
            busy = false
        }
    }
    var composing by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF111A4A), RoundedCornerShape(18.dp)).clickable { composing = true }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ring("+")
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("My Status", color = Ink, fontSize = 17.sp)
                        Text(if (busy) "Posting…" else "Tap to add status", color = Muted, fontSize = 13.sp)
                    }
                }
                SectionHeading("Recent updates", "Shared for 24 hours")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(feed.filter { !it.getBoolean("mine") }.distinctBy { it.getString("userId") }, key = { it.getString("id") }) { item ->
                        Column(Modifier.clickable { open = item }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Ring(item.getString("name"))
                            Text(item.getString("name").take(10), color = Ink, fontSize = 12.sp)
                        }
                    }
                }
                Text("All updates", color = Ink, fontSize = 17.sp, modifier = Modifier.padding(vertical = 12.dp))
            }
            items(feed, key = { "row" + it.getString("id") }) { item ->
                Row(Modifier.fillMaxWidth().neonCard().clickable { open = item }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ring(item.getString("name"))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(if (item.getBoolean("mine")) "My status" else item.getString("name"), color = Ink, fontSize = 16.sp)
                        Text(if (item.getBoolean("hasPhoto")) "Photo" else item.getString("text").ifEmpty { "Video" }, color = Muted, maxLines = 1)
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(18.dp).size(60.dp).background(NeonBrush, CircleShape).clickable { picker.launch("image/*") },
            contentAlignment = Alignment.Center,
        ) { Text("📷", fontSize = 24.sp) }
    }
    if (composing) AlertDialog(
        onDismissRequest = { composing = false },
        title = { Text("Add status") },
        text = {
            Column {
                OutlinedTextField(draft, { draft = it.take(500) }, placeholder = { Text("What's on your mind?") })
                TextButton(onClick = { composing = false; picker.launch("image/*") }) { Text("Choose a photo") }
                TextButton(onClick = { composing = false; videoPicker.launch("video/*") }) { Text("Choose a video (up to 6 MB)") }
                Text("Background", fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    backgrounds.forEachIndexed { index, color ->
                        Box(Modifier.size(if (background == index) 36.dp else 28.dp).background(color, CircleShape).clickable { background = index })
                    }
                }
                TextButton(onClick = { choosing = !choosing }) {
                    Text(if (hidden.isEmpty()) "Who can see: all my contacts" else "Hidden from ${hidden.size}")
                }
                if (choosing) LazyColumn(Modifier.heightIn(max = 180.dp)) {
                    items(people) { (id, name) ->
                        TextButton(onClick = { hidden = if (id in hidden) hidden - id else hidden + id }) {
                            Text((if (id in hidden) "✕ " else "✓ ") + name)
                        }
                    }
                }
                Text("Type first to add a caption to a photo or video.", fontSize = 11.sp)
                Text("Privacy: visible to your selected contacts for 24 hours. Status content is not end-to-end encrypted.", fontSize = 11.sp, color = Color(0xFFFFD27A))
            }
        },
        confirmButton = { TextButton(enabled = draft.isNotBlank() && !busy, onClick = { composing = false; post(null) }) { Text("Post text") } },
    )
    open?.let { item ->
        var detail by remember(item) { mutableStateOf<JSONObject?>(null) }
        LaunchedEffect(item) {
            try { detail = JSONObject(call(token, "statuses/" + item.getString("id"))) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { toast(context, e); open = null }
        }
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(if (item.getBoolean("mine")) "My status" else item.getString("name")) },
            text = {
                Column {
                    val photo = detail?.optString("photo").orEmpty()
                    val bitmap = remember(photo) {
                        if (photo.isEmpty()) null else runCatching {
                            val bytes = Base64.decode(photo, Base64.DEFAULT)
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
                        }.getOrNull()
                    }
                    bitmap?.let { Image(it, contentDescription = "Status photo", modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) }
                    val video = detail?.optString("video").orEmpty()
                    if (video.isNotEmpty()) {
                        val clip = remember(video) {
                            java.io.File(context.cacheDir, "status.mp4").also { it.writeBytes(Base64.decode(video, Base64.DEFAULT)) }
                        }
                        androidx.compose.ui.viewinterop.AndroidView(
                            modifier = Modifier.fillMaxWidth().height(300.dp),
                            factory = { viewContext ->
                                android.widget.VideoView(viewContext).apply {
                                    setZOrderOnTop(true)
                                    setVideoPath(clip.absolutePath)
                                    setOnPreparedListener { start() }
                                }
                            },
                        )
                    }
                    val shade = backgrounds[item.optInt("background").coerceIn(0, backgrounds.lastIndex)]
                    Text(item.getString("text"), fontSize = 18.sp, color = Color.White, modifier = Modifier.fillMaxWidth().background(shade).padding(14.dp))
                    if (!item.getBoolean("mine")) {
                        OutlinedTextField(reply, { reply = it.take(500) }, placeholder = { Text("Reply…") })
                        TextButton(enabled = reply.isNotBlank(), onClick = {
                            val about = item.getString("text").ifBlank { "status" }.take(60)
                            open = null
                            onReply(item.getString("userId"), item.getString("name"), "↩ Status: " + about + "\n" + reply.trim())
                        }) { Text("Reply in chat") }
                    }
                    val viewers = detail?.optJSONArray("viewers")
                    if (viewers != null) Text("👁 " + viewers.length() + "  " + (0 until viewers.length()).joinToString { viewers.getString(it) })
                }
            },
            confirmButton = { TextButton(onClick = { open = null }) { Text("Close") } },
            dismissButton = if (item.getBoolean("mine")) { {
                TextButton(onClick = {
                    scope.launch {
                        try { call(token, "statuses/" + item.getString("id"), "DELETE"); open = null; reload++ }
                        catch (e: CancellationException) { throw e } catch (e: Exception) { toast(context, e) }
                    }
                }) { Text("Delete") }
            } } else null,
        )
    }
}

/** Read receipt switch, plus whether this account is premium. */
object Membership {
    var premium by mutableStateOf(false)
    var tier by mutableStateOf("free")
}

@Composable
fun ReceiptSwitch(token: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(token) {
        runCatching { JSONObject(call(token, "privacy")) }.onSuccess { on = it.getBoolean("readReceipts"); Membership.premium = it.getBoolean("premium"); Membership.tier = it.optString("tier", "free") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Read receipts", color = Ink, modifier = Modifier.weight(1f))
        Switch(checked = on ?: true, enabled = on != null, onCheckedChange = { value ->
            scope.launch {
                try { call(token, "privacy", "PATCH", JSONObject().put("readReceipts", value)); on = value }
                catch (e: CancellationException) { throw e } catch (e: Exception) { toast(context, e) }
            }
        })
    }
    Text(
        if (Membership.premium) "ELITE: you can hide yours and still see others'."
        else "If you hide read receipts or last seen, you won't see other people's either.",
        color = Muted, fontSize = 11.sp,
    )
}

fun inviteText() = "Join me on NUVORA: https://github.com/mayanja2207/Nuvora/releases/download/android-latest/nuvora.apk"

/** Phone contacts with an Invite button. Opens the SMS app; nothing is sent automatically. */
@Composable
fun InviteContacts() {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    var people by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { show = it }
    TextButton(onClick = {
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED) show = true
        else permission.launch(android.Manifest.permission.READ_CONTACTS)
    }) { Text("✉ Invite friends from your contacts") }
    if (!show) return
    LaunchedEffect(Unit) {
        people = withContext(Dispatchers.IO) {
            val found = mutableListOf<Pair<String, String>>()
            context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, Phone.DISPLAY_NAME)?.use {
                while (it.moveToNext()) found.add((it.getString(0) ?: "") to (it.getString(1) ?: ""))
            }
            found.distinctBy { it.second.filter(Char::isDigit).takeLast(9) }
        }
    }
    AlertDialog(
        onDismissRequest = { show = false },
        title = { Text("Invite to NUVORA") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(people) { (name, number) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(name); Text(number, fontSize = 11.sp) }
                        TextButton(onClick = {
                            val sms = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", inviteText())
                            runCatching { context.startActivity(sms) }.onFailure { toast(context, it) }
                        }) { Text("Invite") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { show = false }) { Text("Close") } },
    )
}
