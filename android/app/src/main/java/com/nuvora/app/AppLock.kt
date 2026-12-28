package com.nuvora.app

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

object Privacy {
    var locked by mutableStateOf(false)
    var ownPhoto: String? = null
    var protectedPhotos = 0
    private var leftAt = 1L // 1 = fresh start, 0 = in use
    fun prefs(context: Context) = context.getSharedPreferences("privacy", Context.MODE_PRIVATE)
    fun start(activity: Activity) {
        val away = if (leftAt == 0L) 0L else System.currentTimeMillis() - leftAt
        if (prefs(activity).getBoolean("lock", false) && away > 30_000) locked = true
        leftAt = 0L
        applyScreenshots(activity)
    }
    fun stop() { if (!locked) leftAt = System.currentTimeMillis() }
    fun applyScreenshots(activity: Activity) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        if (protectedPhotos > 0 || prefs(activity).getBoolean("secure", false)) activity.window.addFlags(flag) else activity.window.clearFlags(flag)
    }
}

@Composable
fun LockGate() {
    if (!Privacy.locked) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) Privacy.locked = false
    }
    fun unlock() {
        val guard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        val intent = guard.createConfirmDeviceCredentialIntent("Unlock NUVORA", "Use your phone's screen lock")
        if (intent == null) Privacy.locked = false else launcher.launch(intent)
    }
    LaunchedEffect(Unit) { unlock() }
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF070B24)), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("🔒 NUVORA is locked", color = Color.White, fontSize = 22.sp)
            Spacer(Modifier.height(24.dp))
            Button(onClick = { unlock() }) { Text("Unlock") }
        }
    }
}

@Composable
fun PrivacySwitches() {
    val context = LocalContext.current
    var lock by remember { mutableStateOf(Privacy.prefs(context).getBoolean("lock", false)) }
    var secure by remember { mutableStateOf(Privacy.prefs(context).getBoolean("secure", false)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("App lock", color = Color(0xFFEAF0FF), modifier = Modifier.weight(1f))
        Switch(checked = lock, onCheckedChange = { on ->
            val guard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (on && !guard.isDeviceSecure) {
                Toast.makeText(context, "Set a screen lock on your phone first.", Toast.LENGTH_LONG).show()
            } else {
                lock = on
                Privacy.prefs(context).edit().putBoolean("lock", on).apply()
            }
        })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Block screenshots", color = Color(0xFFEAF0FF), modifier = Modifier.weight(1f))
        Switch(checked = secure, onCheckedChange = {
            secure = it
            Privacy.prefs(context).edit().putBoolean("secure", it).apply()
            (context as? Activity)?.let { activity -> Privacy.applyScreenshots(activity) }
        })
    }
}

private fun android.content.Context.activity(): Activity? =
    this as? Activity ?: (this as? android.content.ContextWrapper)?.baseContext?.activity()

/** Blocks screenshots and screen recording while this is on screen. */
@Composable
fun ProtectScreen() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val activity = context.activity()
        Privacy.protectedPhotos++
        activity?.let { Privacy.applyScreenshots(it) }
        onDispose {
            Privacy.protectedPhotos--
            activity?.let { Privacy.applyScreenshots(it) }
        }
    }
}

/** Full-size view of a profile photo in a window that can't be captured. */
@Composable
fun PhotoViewer(name: String, photo: androidx.compose.ui.graphics.ImageBitmap, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
    ) {
        Column(Modifier.fillMaxSize().background(Color.Black), Arrangement.Center, Alignment.CenterHorizontally) {
            androidx.compose.foundation.Image(photo, contentDescription = "$name profile photo",
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(320.dp).clip(androidx.compose.foundation.shape.CircleShape))
            Spacer(Modifier.height(16.dp))
            Text(name, color = Color.White, fontSize = 20.sp)
            TextButton(onClick = onClose) { Text("Close") }
        }
    }
}
