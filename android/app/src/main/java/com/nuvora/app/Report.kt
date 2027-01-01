package com.nuvora.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private val reportClient = com.nuvora.app.Net.client

private suspend fun send(token: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(BuildConfig.API_BASE_URL + path).header("Authorization", "Bearer $token")
    if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
    reportClient.newCall(request.build()).execute().use {
        val text = it.body!!.string()
        check(it.isSuccessful) { runCatching { JSONObject(text).getString("error") }.getOrDefault("Server error ${it.code}") }
        text
    }
}

@Composable
private fun ReportForm(label: String, onSubmit: suspend (String) -> String) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    OutlinedTextField(text, { text = it.take(2000) }, Modifier.fillMaxWidth(), label = { Text(label) }, minLines = 3)
    Button(modifier = Modifier.fillMaxWidth().height(50.dp), enabled = !busy && text.trim().length >= 10, onClick = {
        busy = true
        scope.launch {
            result = try { onSubmit(text.trim()).also { text = "" } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { e.message ?: "Couldn't send. Try again." }
            busy = false
        }
    }) { Text("➤  Send Report") }
    if (result.isNotEmpty()) Text(result, fontSize = 13.sp)
}

@Composable
fun ReportProblem(token: String) {
    var category by remember { mutableStateOf("Bug") }
    var mine by remember { mutableStateOf(emptyList<String>()) }
    var sent by remember { mutableStateOf(0) }
    LaunchedEffect(token, sent) {
        runCatching {
            val list = JSONArray(send(token, "api/native/support"))
            mine = (0 until list.length()).map {
                val o = list.getJSONObject(it)
                "#" + o.getString("id").take(8) + " • " + o.getString("status") + "\n" + o.optString("reply").takeIf { r -> r.isNotEmpty() && r != "null" }.orEmpty()
            }
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(R.drawable.nuvora_logo), contentDescription = null, modifier = Modifier.size(96.dp),
        )
        Text("Something not working?", color = Color.White, fontSize = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Text("Tell us what happened. Attach only information you are comfortable sharing with the NUVORA support team.", color = Color(0xFFAAB8DD), fontSize = 12.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Bug", "Login", "Messaging", "Safety").forEach { TextButton(onClick = { category = it }) { Text((if (category == it) "● " else "") + it, fontSize = 12.sp) } }
    }
    ReportForm("What happened?") { body ->
        val info = "\n[app ${BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}]"
        val id = JSONObject(send(token, "api/native/support", JSONObject().put("category", category).put("body", body + info))).getString("id")
        sent++
        "Sent. Reference #" + id.take(8)
    }
    mine.take(5).forEach { Text(it, color = Color(0xFFAAB8DD), fontSize = 12.sp) }
}

@Composable
fun ReportUserDialog(token: String, userId: String, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Report this user") },
        text = {
            Column {
                ReportForm("Why are you reporting? (10+ characters)") { body ->
                    send(token, "api/reports", JSONObject().put("reportedUserId", userId).put("body", body))
                    "Report sent to the administrator."
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
