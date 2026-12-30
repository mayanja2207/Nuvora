package com.nuvora.app

import android.content.Context
import android.net.TrafficStats
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject

/** An invite code waiting to be opened, from a tapped link. */
object JoinLink {
    var code by mutableStateOf("")
    fun from(link: String) {
        val found = link.substringAfter("/join/", "").ifEmpty { link.substringAfter("nuvora://join/", "") }
        code = found.takeWhile { it.isLetterOrDigit() || it == '-' || it == '_' }
    }
}

@Composable
fun JoinDialog(token: String, onJoined: () -> Unit) {
    val code = JoinLink.code
    if (code.isEmpty()) return
    val scope = rememberCoroutineScope()
    var text by remember(code) { mutableStateOf("Loading…") }
    var ready by remember(code) { mutableStateOf(false) }
    LaunchedEffect(code) {
        try {
            val info = JSONObject(assistantCall(token, "invite/$code"))
            text = "${info.getString("name")} · ${info.getInt("members")} members" +
                if (info.getBoolean("approval")) "\nAn admin must approve you." else ""
            ready = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            text = e.message ?: "This link doesn't work."
        }
    }
    AlertDialog(
        onDismissRequest = { JoinLink.code = "" },
        title = { Text("Group invite") },
        text = { Text(text) },
        confirmButton = {
            TextButton(enabled = ready, onClick = {
                ready = false
                scope.launch {
                    try {
                        val result = JSONObject(assistantCall(token, "invite/$code", JSONObject()))
                        if (result.getBoolean("joined")) {
                            onJoined()
                            JoinLink.code = ""
                        } else text = "Request sent. An admin will review it."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        text = e.message ?: "Couldn't join."
                    }
                }
            }) { Text("Join group") }
        },
        dismissButton = { TextButton(onClick = { JoinLink.code = "" }) { Text("Close") } },
    )
}

/** The pinned message id and my role. The server never sees the pinned text. */
class GroupMeta {
    var pinned by mutableStateOf("")
    var manager by mutableStateOf(false)
    suspend fun load(token: String, kind: String, id: String, body: JSONObject? = null) {
        runCatching {
            val data = JSONObject(assistantCall(token, "manage/$kind/$id", body))
            pinned = data.optString("pinned")
            manager = data.optString("role") in setOf("owner", "admin")
        }
    }
}

/** Counts NUVORA's own data each day and warns when it passes the limit you choose. */
object DataBudget {
    private fun store(context: Context) = context.getSharedPreferences("data_budget", Context.MODE_PRIVATE)
    fun limit(context: Context) = store(context).getInt("limit", 0)
    fun setLimit(context: Context, megabytes: Int) = store(context).edit().putInt("limit", megabytes).apply()

    fun usedToday(context: Context): Long {
        val prefs = store(context)
        val uid = android.os.Process.myUid()
        val now = (TrafficStats.getUidRxBytes(uid) + TrafficStats.getUidTxBytes(uid)).coerceAtLeast(0)
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val last = prefs.getLong("last", now)
        // The phone's counter restarts from zero after a reboot.
        val added = if (now >= last) now - last else now
        val used = (if (prefs.getString("day", day) == day) prefs.getLong("used", 0) else 0L) + added
        prefs.edit().putString("day", day).putLong("last", now).putLong("used", used).apply()
        return used
    }
}

@Composable
fun DataBudgetWarning() {
    val context = LocalContext.current
    var over by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val used = DataBudget.usedToday(context) / 1_048_576
            val limit = DataBudget.limit(context)
            over = if (limit > 0 && used >= limit) "Data budget reached: $used MB of $limit MB today" else ""
            delay(30_000)
        }
    }
    if (over.isNotEmpty()) Text(over, color = Color(0xFFFFC83D), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
fun DataBudgetSettings() {
    val context = LocalContext.current
    var limit by remember { mutableStateOf(DataBudget.limit(context)) }
    val used = remember { DataBudget.usedToday(context) / 1_048_576.0 }
    Text("Data budget", color = Color.White)
    Text("NUVORA used %.1f MB today. Get a warning at:".format(used), color = Color(0xFFA6B5D8), fontSize = 12.sp)
    Row {
        listOf(0, 20, 50, 100).forEach { value ->
            TextButton(onClick = { limit = value; DataBudget.setLimit(context, value) }) {
                Text((if (limit == value) "● " else "") + if (value == 0) "Off" else "$value MB", fontSize = 12.sp)
            }
        }
    }
}
