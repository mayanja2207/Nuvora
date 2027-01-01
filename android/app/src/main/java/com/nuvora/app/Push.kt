package com.nuvora.app

import androidx.compose.runtime.Composable
import com.nuvora.app.data.ApiClient
import com.nuvora.app.data.NativeRepository
import com.nuvora.app.data.SessionStore
import androidx.compose.runtime.LaunchedEffect
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Wakes the phone when something arrives. The push carries no message text. */
class PushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        if (Notify.foreground) return
        if (message.data["type"] == "call") {
            Notify.ring(applicationContext)
            return
        }
        if (message.data["type"] == "assistant") {
            Notify.show(applicationContext, "NUVORA Assistant sent you a message")
            return
        }
        // The push holds no text. Fetch and decrypt here, on the phone.
        val text = runCatching {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeout(8000) {
                    val store = SessionStore(applicationContext)
                    val repository = NativeRepository(applicationContext, store.restore()!!, ApiClient.create(store).api())
                    repository.syncInbox()
                    val id = repository.unreadCounts().keys.lastOrNull { !ChatTools.muted(applicationContext, it) }
                        ?: return@withTimeout ""
                    val preview = repository.previews()[id] ?: "New message"
                    val name = runCatching { repository.loadContact(id).nickname }.getOrDefault("Group")
                    name + ": " + fileLabel(preview)
                }
            }
        }.getOrDefault("New message")
        if (text.isNotEmpty()) Notify.show(applicationContext, text)
    }
}

/** Tells the server which phone to wake for this account. */
@Composable
fun PushRegistration(session: String) {
    LaunchedEffect(session) {
        val messaging = runCatching { FirebaseMessaging.getInstance() }.getOrNull() ?: return@LaunchedEffect
        messaging.token.addOnSuccessListener { device ->
            Thread {
                runCatching {
                    val body = JSONObject().put("token", device).toString().toRequestBody("application/json".toMediaType())
                    com.nuvora.app.Net.client.newCall(
                        Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/push-token")
                            .header("Authorization", "Bearer $session").post(body).build(),
                    ).execute().close()
                }
            }.start()
        }
    }
}
