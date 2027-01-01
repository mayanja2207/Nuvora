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
private val client = com.nuvora.app.Net.client.newBuilder().writeTimeout(5, TimeUnit.MINUTES).readTimeout(5, TimeUnit.MINUTES).build()

fun fileLabel(text: String): String =
    if (text.contains("nvtimer:")) "Disappearing messages changed"
    else if (text.contains("nvdel:")) "Message deleted"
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
    var locked by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var seconds by remember { mutableStateOf(0) }
    val samples = remember { mutableListOf<Int>() }
    val file = remember { java.io.File(context.cacheDir, "recording.m4a") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    DisposableEffect(Unit) { onDispose { recorder?.release(); player?.release(); file.delete() } }
    LaunchedEffect(recorder) {
        var ticks = 0
        if (recorder != null) { samples.clear(); seconds = 0 }
        while (recorder != null) {
            delay(100)
            runCatching { samples.add(recorder!!.maxAmplitude) }
            ticks++
            seconds = ticks / 10
        }
    }
    fun record() {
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
    }
    fun stop(): Boolean {
        val active = recorder ?: return false
        recorder = null
        val saved = runCatching { active.stop() }.isSuccess
        active.release()
        return saved
    }
    fun discard() {
        stop(); player?.release(); player = null
        locked = false; preview = false
        file.delete()
    }
    fun sendNote() {
        player?.release(); player = null
        locked = false; preview = false
        scope.launch {
            try {
                val message = withContext(Dispatchers.IO) {
                    val sent = uploadEncrypted(token, peerId, "voice-${System.currentTimeMillis()}.m4a", file.readBytes()) { status = it }
                    val loudest = (samples.maxOrNull() ?: 1).coerceAtLeast(1)
                    val levels = if (samples.isEmpty()) emptyList() else List(40) { samples[it * samples.size / 40] * 100 / loudest }
                    FILE_PREFIX + JSONObject(sent.removePrefix(FILE_PREFIX)).put("wave", org.json.JSONArray(levels)).toString()
                }
                onSend(message)
                file.delete()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                preview = true
                Toast.makeText(context, e.message ?: "Voice note failed. Tap send to retry.", Toast.LENGTH_LONG).show()
            }
            status = null
        }
    }
    fun listen() {
        if (player != null) { player?.release(); player = null; return }
        runCatching {
            player = android.media.MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener { it.release(); player = null }
                start()
            }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        status?.let { Text(it, color = Color(0xFFAAB8DD), fontSize = 10.sp) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (recorder != null) {
                Text("● %d:%02d".format(seconds / 60, seconds % 60), color = Color(0xFFFF6B6B))
                if (!locked) Text("  ‹ cancel  ▲ lock ", color = Color(0xFFAAB8DD), fontSize = 11.sp)
            }
            if (locked || preview) TextButton(onClick = { discard() }) { Text("Delete") }
            if (preview) TextButton(onClick = { listen() }) { Text(if (player == null) "▶ Play" else "⏹ Stop") }
            Box(
                Modifier.size(52.dp)
                    .background(if (recorder == null) Color(0xFF982BFF) else Color(0xFFE5484D), androidx.compose.foundation.shape.CircleShape)
                    .pointerInput(enabled, peerId) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            if (!enabled || status != null) return@awaitEachGesture
                            if (preview) { sendNote(); return@awaitEachGesture }
                            if (locked) { locked = false; preview = stop(); return@awaitEachGesture }
                            val started = System.currentTimeMillis()
                            record()
                            var cancelled = false
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (change.position.x - down.position.x < -80.dp.toPx()) cancelled = true
                                if (recorder != null && change.position.y - down.position.y < -70.dp.toPx()) locked = true
                                change.consume()
                                if (!change.pressed || cancelled || locked) break
                            }
                            if (locked) return@awaitEachGesture
                            if (cancelled || System.currentTimeMillis() - started < 700) {
                                discard()
                                if (!cancelled) Toast.makeText(context, "Hold to record, slide up to lock", Toast.LENGTH_SHORT).show()
                            } else if (stop()) sendNote()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (preview) Text("➤", color = Color.White, fontSize = 22.sp)
                else if (locked) Text("⏹", color = Color.White, fontSize = 22.sp)
                else Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_mic), contentDescription = "Record a voice note", tint = Color.White)
            }
        }
    }
}

internal suspend fun fetchDecrypted(token: String, info: JSONObject): ByteArray = withContext(Dispatchers.IO) {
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
                    if (!name.contains('.')) {
                        val type = context.contentResolver.getType(uri)
                        android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.let { name = "$name.$it" }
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
        status?.let { Text(it, color = Color(0xFFAAB8DD), fontSize = 10.sp) }
        TextButton(onClick = { picker.launch("*/*") }, enabled = enabled && status == null) { Text("📎", fontSize = 22.sp) }
    }
}

@Composable
fun FileBubble(token: String, text: String, outgoing: Boolean, senderName: String = "", senderPhoto: String? = null) {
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
    val name = info.optString("name")
    val extension = name.substringAfterLast('.').lowercase()
    val voice = name.startsWith("voice-") || extension in setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "amr", "flac")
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
    val wave = remember(text) {
        val list = info.optJSONArray("wave")
        if (list == null) emptyList() else (0 until list.length()).map { list.optInt(it) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start) {
        Column(Modifier.width(290.dp).background(if (outgoing) Color(0xFF4A2BC4) else Color(0xFF17204F), RoundedCornerShape(16.dp)).padding(10.dp)) {
            if (voice) Row(verticalAlignment = Alignment.CenterVertically) {
                FacePhoto(senderName, senderPhoto, 44)
                TextButton(onClick = { play() }) { Text(if (player == null) "▶" else "⏸", color = Color.White, fontSize = 22.sp) }
                Column(Modifier.weight(1f)) {
                    Waveform(wave, if (duration > 0) position.toFloat() / duration else 0f, Modifier.fillMaxWidth().height(34.dp))
                    val time = if (player != null) position else 0
                    Text("%d:%02d".format(time / 60000, time / 1000 % 60), color = Color(0xFFAAB8DD), fontSize = 11.sp)
                }
            } else {
                if (extension in IMAGE_TYPES) MediaPreview(token, info, false)
                if (extension in VIDEO_TYPES) MediaPreview(token, info, true)
                Text(name, color = Color.White, maxLines = 1)
                Text("${info.optLong("size") / 1024} KB", color = Color(0xFFAAB8DD), fontSize = 11.sp)
                if (!outgoing) TextButton(onClick = { save.launch(name) }) { Text("⬇ Save to phone", color = Color.White) }
            }
            if (voice && !name.startsWith("voice-")) Text(name, color = Color.White, fontSize = 12.sp, maxLines = 1)
            status?.let { Text(it, color = Color(0xFFAAB8DD), fontSize = 11.sp) }
        }
    }
}
