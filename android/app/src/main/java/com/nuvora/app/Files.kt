package com.nuvora.app

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okio.BufferedSink
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

const val FILE_PREFIX = "nvfile:"
const val REACT_PREFIX = "nvreact:" // nvreact:<message id>:<emoji>
private const val MAX_BYTES = 10 * 1024 * 1024
private val client = OkHttpClient.Builder().writeTimeout(5, TimeUnit.MINUTES).readTimeout(5, TimeUnit.MINUTES).build()

fun fileLabel(text: String): String =
    if (text.contains("nvdel:")) "Message deleted"
    else if (text.contains("nvedit:")) "Edited a message"
    else if (text.contains(REACT_PREFIX)) "Reacted " + text.substringAfterLast(":")
    else if (!text.contains(FILE_PREFIX)) text
    else runCatching { "📎 " + JSONObject(text.substringAfter(FILE_PREFIX)).getString("name") }.getOrDefault("📎 File")

private fun progressText(done: Long, total: Long, started: Long): String {
    val seconds = (System.currentTimeMillis() - started).coerceAtLeast(1) / 1000.0
    return "${if (total > 0) done * 100 / total else 0}% • ${(done / 1024 / seconds).toInt()} KB/s"
}

private fun uploadEncrypted(token: String, peerId: String, name: String, bytes: ByteArray, onProgress: (String) -> Unit): String {
                    val random = java.security.SecureRandom()
                    val key = ByteArray(32).also(random::nextBytes)
                    val iv = ByteArray(12).also(random::nextBytes)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                    val data = cipher.doFinal(bytes)
                    val body = object : RequestBody() {
                        override fun contentType() = "application/octet-stream".toMediaType()
                        override fun contentLength() = data.size.toLong()
                        override fun writeTo(sink: BufferedSink) {
                            val started = System.currentTimeMillis()
                            var sent = 0
                            while (sent < data.size) {
                                val n = minOf(32768, data.size - sent)
                                sink.write(data, sent, n)
                                sink.flush()
                                sent += n
                                onProgress("Uploading " + progressText(sent.toLong(), data.size.toLong(), started))
                            }
                        }
                    }
                    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/files?to=" + peerId)
                        .header("Authorization", "Bearer $token").post(body).build()
                    return client.newCall(request).execute().use {
                        check(it.isSuccessful) { "Upload failed (${it.code})" }
                        FILE_PREFIX + JSONObject()
                            .put("id", JSONObject(it.body!!.string()).getString("id"))
                            .put("name", name.take(100)).put("size", data.size)
                            .put("key", Base64.encodeToString(key, Base64.NO_WRAP))
                            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                    }
}

/** Hold-free voice notes: tap to record, tap again to send. */
@Composable
fun VoiceButton(token: String, peerId: String, enabled: Boolean, onSend: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var recorder by remember { mutableStateOf<android.media.MediaRecorder?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val file = remember { java.io.File(context.cacheDir, "recording.m4a") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    DisposableEffect(Unit) { onDispose { recorder?.release(); file.delete() } }
    var seconds by remember { mutableStateOf(0) }
    LaunchedEffect(recorder) { seconds = 0; while (recorder != null) { delay(1000); seconds++ } }
    fun toggle() {
        val active = recorder
        if (active == null) {
            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                permission.launch(android.Manifest.permission.RECORD_AUDIO)
                return
            }
            val next = android.media.MediaRecorder()
            runCatching {
                next.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
                next.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
                next.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
                next.setAudioEncodingBitRate(32000)
                next.setMaxDuration(300000)
                next.setOutputFile(file.absolutePath)
                next.prepare()
                next.start()
                recorder = next
            }.onFailure { next.release() }
            return
        }
        recorder = null
        val recorded = runCatching { active.stop() }.isSuccess
        active.release()
        if (!recorded) return
        scope.launch {
            try {
                val message = withContext(Dispatchers.IO) {
                    uploadEncrypted(token, peerId, "voice-${System.currentTimeMillis()}.m4a", file.readBytes()) { status = it }
                }
                onSend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Voice note failed", Toast.LENGTH_LONG).show()
            }
            file.delete()
            status = null
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        status?.let { Text(it, color = Color(0xFFA6B5D8), fontSize = 10.sp) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (recorder != null) {
                Text("● %d:%02d".format(seconds / 60, seconds % 60), color = Color(0xFFFF6B6B))
                Text("  ‹ slide to cancel  ", color = Color(0xFFA6B5D8), fontSize = 11.sp)
            }
            Box(
                Modifier.size(if (recorder == null) 48.dp else 64.dp)
                    .background(if (recorder == null) Color(0xFF7C3AED) else Color(0xFFE5484D), androidx.compose.foundation.shape.CircleShape)
                    .pointerInput(enabled, peerId) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            if (!enabled || status != null) return@awaitEachGesture
                            val started = System.currentTimeMillis()
                            toggle()
                            var cancelled = false
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (change.position.x - down.position.x < -80.dp.toPx()) cancelled = true
                                change.consume()
                                if (!change.pressed || cancelled) break
                            }
                            if (cancelled || System.currentTimeMillis() - started < 700) {
                                recorder?.release(); recorder = null; file.delete()
                                if (!cancelled) Toast.makeText(context, "Hold to record, release to send", Toast.LENGTH_SHORT).show()
                            } else if (recorder != null) toggle()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_mic), contentDescription = "Hold to record a voice note", tint = Color.White) }
        }
    }
}

private suspend fun fetchDecrypted(token: String, info: JSONObject): ByteArray = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/files/" + info.getString("id"))
        .header("Authorization", "Bearer $token").build()
    val data = client.newCall(request).execute().use { check(it.isSuccessful); it.body!!.bytes() }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(
        Cipher.DECRYPT_MODE, SecretKeySpec(Base64.decode(info.getString("key"), Base64.NO_WRAP), "AES"),
        GCMParameterSpec(128, Base64.decode(info.getString("iv"), Base64.NO_WRAP)),
    )
    cipher.doFinal(data)
}

/** Loads a photo only when tapped, to save data. */
@Composable
private fun PhotoPreview(token: String, info: JSONObject) {
    val scope = rememberCoroutineScope()
    var photo by remember(info.optString("id")) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var label by remember { mutableStateOf("🖼 View photo") }
    val shown = photo
    if (shown != null) {
        androidx.compose.foundation.Image(shown, contentDescription = "Photo", modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp))
    } else TextButton(enabled = label != "Loading…", onClick = {
        label = "Loading…"
        scope.launch {
            try {
                val bytes = fetchDecrypted(token, info)
                photo = withContext(Dispatchers.Default) {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) sample *= 2
                    android.graphics.BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
                    )!!.asImageBitmap()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                label = "Couldn't load. Tap to retry."
            }
        }
    }) { Text(label, color = Color.White) }
}

/** Paperclip button. The file is encrypted on the phone; its key travels inside the encrypted message. */
@Composable
fun AttachButton(token: String, peerId: String, enabled: Boolean, onSend: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                status = "Encrypting…"
                val message = withContext(Dispatchers.IO) {
                    var name = "file"
                    context.contentResolver.query(uri, null, null, null, null)?.use {
                        if (it.moveToFirst()) name = it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                    }
                    val plain = ByteArrayOutputStream()
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        val chunk = ByteArray(65536)
                        while (true) {
                            val n = input.read(chunk)
                            if (n < 0) break
                            check(plain.size() + n <= MAX_BYTES) { "Files can be up to 10 MB" }
                            plain.write(chunk, 0, n)
                        }
                    }
                    uploadEncrypted(token, peerId, name, plain.toByteArray()) { status = it }
                }
                onSend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Upload failed", Toast.LENGTH_LONG).show()
            }
            status = null
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        status?.let { Text(it, color = Color(0xFFA6B5D8), fontSize = 10.sp) }
        TextButton(onClick = { picker.launch("*/*") }, enabled = enabled && status == null) { Text("📎", fontSize = 22.sp) }
    }
}

@Composable
fun FileBubble(token: String, text: String, outgoing: Boolean) {
    val info = remember(text) { runCatching { JSONObject(text.removePrefix(FILE_PREFIX)) }.getOrNull() } ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            status = "Starting…"
            status = try {
                withContext(Dispatchers.IO) {
                    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/files/" + info.getString("id"))
                        .header("Authorization", "Bearer $token").build()
                    val data = client.newCall(request).execute().use {
                        check(it.isSuccessful)
                        val out = ByteArrayOutputStream()
                        val chunk = ByteArray(32768)
                        val started = System.currentTimeMillis()
                        val input = it.body!!.byteStream()
                        while (true) {
                            val n = input.read(chunk)
                            if (n < 0) break
                            out.write(chunk, 0, n)
                            check(out.size() <= MAX_BYTES + 16)
                            status = "Downloading " + progressText(out.size().toLong(), info.getLong("size"), started)
                        }
                        out.toByteArray()
                    }
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(
                        Cipher.DECRYPT_MODE, SecretKeySpec(Base64.decode(info.getString("key"), Base64.NO_WRAP), "AES"),
                        GCMParameterSpec(128, Base64.decode(info.getString("iv"), Base64.NO_WRAP)),
                    )
                    context.contentResolver.openOutputStream(uri)!!.use { out -> out.write(cipher.doFinal(data)) }
                }
                "Saved ✓"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Failed or expired. Tap to retry."
            }
        }
    }
    val voice = info.optString("name").startsWith("voice-")
    var player by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    DisposableEffect(Unit) { onDispose { player?.release() } }
    var position by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }
    LaunchedEffect(player) {
        while (player != null) {
            runCatching { position = player!!.currentPosition; duration = player!!.duration }
            delay(200)
        }
        position = 0
    }
    fun play() {
        if (player != null) { player?.release(); player = null; return }
        scope.launch {
            status = "Loading…"
            status = try {
                val audio = java.io.File(context.cacheDir, "play-" + info.getString("id").filter { it.isLetterOrDigit() })
                withContext(Dispatchers.IO) {
                    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/files/" + info.getString("id"))
                        .header("Authorization", "Bearer $token").build()
                    val data = client.newCall(request).execute().use { check(it.isSuccessful); it.body!!.bytes() }
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(
                        Cipher.DECRYPT_MODE, SecretKeySpec(Base64.decode(info.getString("key"), Base64.NO_WRAP), "AES"),
                        GCMParameterSpec(128, Base64.decode(info.getString("iv"), Base64.NO_WRAP)),
                    )
                    audio.writeBytes(cipher.doFinal(data))
                }
                player = android.media.MediaPlayer().apply {
                    setDataSource(audio.absolutePath)
                    prepare()
                    setOnCompletionListener { it.release(); player = null; audio.delete() }
                    start()
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Couldn't play. It may have expired."
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = 300.dp).background(Color(0xFF3B2A8C), RoundedCornerShape(16.dp)).padding(12.dp)) {
            Text(if (voice) "🎤 Voice note" else "📎 " + info.optString("name"), color = Color.White)
            Text("${info.optLong("size") / 1024} KB", color = Color(0xFFA6B5D8), fontSize = 11.sp)
            status?.let { Text(it, color = Color(0xFFA6B5D8), fontSize = 11.sp) }
            val extension = info.optString("name").substringAfterLast('.').lowercase()
            if (extension in setOf("jpg", "jpeg", "png", "webp")) PhotoPreview(token, info)
            if (voice) LinearProgressIndicator(
                progress = { if (duration > 0) position.toFloat() / duration else 0f },
                modifier = Modifier.width(220.dp).padding(top = 8.dp), color = Color(0xFF29D3FF),
            )
            if (voice && duration > 0) Text("%d:%02d / %d:%02d".format(position / 60000, position / 1000 % 60, duration / 60000, duration / 1000 % 60), color = Color.White, fontSize = 11.sp)
            if (voice) TextButton(onClick = { play() }) { Text(if (player == null) "▶ Play" else "⏹ Stop", color = Color.White) }
            else if (!outgoing) TextButton(onClick = { save.launch(info.optString("name")) }) { Text("⬇ Download", color = Color.White) }
        }
    }
}
