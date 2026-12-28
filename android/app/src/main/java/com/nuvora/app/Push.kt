package com.nuvora.app

import androidx.compose.runtime.Composable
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
        Notify.show(applicationContext, if (message.data["type"] == "call") "Incoming call. Tap to answer." else "New message")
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
                    OkHttpClient().newCall(
                        Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/push-token")
                            .header("Authorization", "Bearer $session").post(body).build(),
                    ).execute().close()
                }
            }.start()
        }
    }
}
