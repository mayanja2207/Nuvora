package com.nuvora.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** Blocks the app until it is updated, when the server reports a newer published build. */
@Composable
fun UpdateGate() {
    val context = LocalContext.current
    var needed by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            // If the check fails, people keep using the app.
            runCatching {
                val data = withContext(Dispatchers.IO) {
                    com.nuvora.app.Net.client.newCall(Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/version").build())
                        .execute().use { JSONObject(it.body!!.string()) }
                }
                needed = if (data.optInt("build") > BuildConfig.VERSION_CODE) data.getString("url") else ""
            }
            delay(30 * 60_000L)
        }
    }
    if (needed.isEmpty()) return
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF030624)).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.nuvora_logo), contentDescription = null, modifier = Modifier.size(150.dp))
            Text("Update required", color = Color.White, fontSize = 26.sp)
            Spacer(Modifier.height(10.dp))
            Text("A new version of NUVORA is ready. Update to continue.", color = Color(0xFFAAB8DD))
            Spacer(Modifier.height(24.dp))
            Button(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(needed))) } }) { Text("Update now") }
        }
    }
}
