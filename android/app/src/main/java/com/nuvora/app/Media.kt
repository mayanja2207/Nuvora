package com.nuvora.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Base64
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

val IMAGE_TYPES = setOf("jpg", "jpeg", "png", "webp")
val VIDEO_TYPES = setOf("mp4", "3gp", "webm", "mkv")

private fun decode(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** A person's real profile photo, or their initial if they haven't set one. */
@Composable
fun FacePhoto(name: String, photo: String?, size: Int) {
    val image = remember(photo) {
        runCatching {
            val bytes = Base64.decode(photo!!.substringAfter("base64,"), Base64.DEFAULT)
            decode(bytes)!!.asImageBitmap()
        }.getOrNull()
    }
    if (image == null) {
        Box(Modifier.size(size.dp).clip(CircleShape).background(Color(0xFF4A3AF0)), contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), color = Color.White, fontSize = (size / 2.4f).sp)
        }
    } else {
        if (photo != Privacy.ownPhoto) ProtectScreen()
        Image(image, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.size(size.dp).clip(CircleShape))
    }
}

/** Bars drawn from the loudness measured while the note was recorded. */
@Composable
fun Waveform(levels: List<Int>, progress: Float, modifier: Modifier) {
    val bars = levels.ifEmpty { List(32) { 20 } }
    Canvas(modifier) {
        val step = size.width / bars.size
        bars.forEachIndexed { index, level ->
            val height = size.height * (level.coerceIn(8, 100) / 100f)
            drawRoundRect(
                color = if (index < progress * bars.size) Color(0xFF29D3FF) else Color(0x88FFFFFF),
                topLeft = Offset(index * step, (size.height - height) / 2),
                size = Size(step * 0.6f, height),
                cornerRadius = CornerRadius(step * 0.3f),
            )
        }
    }
}

/** Photo and video thumbnails that open full screen. Small files load on their own to protect data. */
@Composable
fun MediaPreview(token: String, info: JSONObject, video: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = info.optString("id").filter { it.isLetterOrDigit() || it == '-' }
    val cached = remember(id) { File(context.cacheDir, "media-$id") }
    var thumbnail by remember(id) { mutableStateOf<Bitmap?>(null) }
    var status by remember(id) { mutableStateOf("") }
    var open by remember { mutableStateOf(false) }
    suspend fun load(): Boolean = try {
        status = "Loading…"
        thumbnail = withContext(Dispatchers.IO) {
            if (!cached.exists()) {
                val part = File(context.cacheDir, "media-$id.part")
                part.writeBytes(fetchDecrypted(token, info))
                part.renameTo(cached)
            }
            if (video) {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(cached.absolutePath)
                    reader.getFrameAtTime(0)
                } finally {
                    reader.release()
                }
            } else decode(cached.readBytes())
        }
        status = ""
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        status = "Couldn't load. It may have expired."
        false
    }
    LaunchedEffect(id) { if (cached.exists() || info.optLong("size") < 1_500_000L) load() }
    val shown = thumbnail
    if (shown != null) {
        Box(contentAlignment = Alignment.Center) {
            Image(
                shown.asImageBitmap(), contentDescription = if (video) "Video" else "Photo", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)).clickable { open = true },
            )
            if (video) Text("▶", color = Color.White, fontSize = 40.sp)
        }
    } else {
        TextButton(onClick = { scope.launch { load() } }, enabled = status != "Loading…") {
            Text(status.ifEmpty { if (video) "▶ Load video" else "Load photo" }, color = Color.White)
        }
    }
    if (open && shown != null) Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (video) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { viewContext ->
                        VideoView(viewContext).apply {
                            setMediaController(MediaController(viewContext).also { it.setAnchorView(this) })
                            setVideoPath(cached.absolutePath)
                            setOnPreparedListener { start() }
                        }
                    },
                )
            } else {
                Image(shown.asImageBitmap(), contentDescription = "Photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            TextButton(onClick = { open = false }, modifier = Modifier.align(Alignment.TopStart).padding(12.dp)) {
                Text("✕", color = Color.White, fontSize = 24.sp)
            }
        }
    }
}
