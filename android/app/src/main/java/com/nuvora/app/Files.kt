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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
private const val MAX_BYTES = 10 * 1024 * 1024
private val client = OkHttpClient.Builder().writeTimeout(5, TimeUnit.MINUTES).readTimeout(5, TimeUnit.MINUTES).build()

fun fileLabel(text: String): String =
    if (!text.contains(FILE_PREFIX)) text
    else runCatching { "📎 " + JSONObject(text.substringAfter(FILE_PREFIX)).getString("name") }.getOrDefault("📎 File")

private fun progressText(done: Long, total: Long, started: Long): String {
    val seconds = (System.currentTimeMillis() - started).coerceAtLeast(1) / 1000.0
    return "${if (total > 0) done * 100 / total else 0}% • ${(done / 1024 / seconds).toInt()} KB/s"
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
                    val random = java.security.SecureRandom()
                    val key = ByteArray(32).also(random::nextBytes)
                    val iv = ByteArray(12).also(random::nextBytes)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                    val data = cipher.doFinal(plain.toByteArray())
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
                                status = "Uploading " + progressText(sent.toLong(), data.size.toLong(), started)
                            }
                        }
                    }
                    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/files?to=" + peerId)
                        .header("Authorization", "Bearer $token").post(body).build()
                    client.newCall(request).execute().use {
                        check(it.isSuccessful) { "Upload failed (${it.code})" }
                        FILE_PREFIX + JSONObject()
                            .put("id", JSONObject(it.body!!.string()).getString("id"))
                            .put("name", name.take(100)).put("size", data.size)
                            .put("key", Base64.encodeToString(key, Base64.NO_WRAP))
                            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                    }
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = 300.dp).background(Color(0xFF3B2A8C), RoundedCornerShape(16.dp)).padding(12.dp)) {
            Text("📎 " + info.optString("name"), color = Color.White)
            Text("${info.optLong("size") / 1024} KB", color = Color(0xFFA6B5D8), fontSize = 11.sp)
            status?.let { Text(it, color = Color(0xFFA6B5D8), fontSize = 11.sp) }
            if (!outgoing) TextButton(onClick = { save.launch(info.optString("name")) }) { Text("⬇ Download", color = Color.White) }
        }
    }
}
