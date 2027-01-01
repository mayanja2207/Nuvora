package com.nuvora.app

import android.content.Context
import com.nuvora.app.data.NuvoraDatabase
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Mute, stars, enter-to-send and disappearing timers, all kept on this phone. */
object ChatTools {
    private fun store(context: Context) = context.getSharedPreferences("chat_tools", Context.MODE_PRIVATE)
    private fun set(context: Context, key: String) = store(context).getStringSet(key, emptySet()).orEmpty()
    private fun toggle(context: Context, key: String, value: String) {
        val old = set(context, key)
        store(context).edit().putStringSet(key, if (value in old) old - value else old + value).apply()
    }
    fun muted(context: Context, id: String) = id in set(context, "muted")
    fun toggleMute(context: Context, id: String) = toggle(context, "muted", id)
    fun starred(context: Context) = set(context, "starred").toSet()
    fun toggleStar(context: Context, id: String) = toggle(context, "starred", id)
    fun enterSends(context: Context) = store(context).getBoolean("enter", false)
    fun setEnterSends(context: Context, on: Boolean) = store(context).edit().putBoolean("enter", on).apply()

    /** 0 turns the timer off. Only messages sent after turning it on disappear. */
    fun setTimer(context: Context, chat: String, seconds: Long) {
        store(context).edit().putString("timer:$chat", "${System.currentTimeMillis()}:$seconds").apply()
    }
    fun timer(context: Context, chat: String): Long =
        store(context).getString("timer:$chat", null)?.substringAfter(':')?.toLongOrNull() ?: 0L

    suspend fun sweep(context: Context, account: String) {
        val now = System.currentTimeMillis()
        store(context).all.forEach { (key, value) ->
            if (!key.startsWith("timer:")) return@forEach
            val parts = (value as? String)?.split(":") ?: return@forEach
            val since = parts[0].toLong()
            val seconds = parts[1].toLong()
            if (seconds > 0) {
                NuvoraDatabase.get(context).nativeDao().expire(account, key.removePrefix("timer:"), since, now - seconds * 1000)
            }
        }
    }

    fun report(token: String, userId: String, reason: String) {
        runCatching {
            val body = JSONObject().put("reportedUserId", userId).put("body", "Blocked and reported: $reason")
                .toString().toRequestBody("application/json".toMediaType())
            com.nuvora.app.Net.client.newCall(
                Request.Builder().url(BuildConfig.API_BASE_URL + "api/reports").header("Authorization", "Bearer $token").post(body).build(),
            ).execute().close()
        }
    }

    /** Null when the list can't be fetched. */
    fun isBlocked(token: String, userId: String): Boolean? = runCatching {
        com.nuvora.app.Net.client.newCall(
            Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/blocks").header("Authorization", "Bearer $token").build(),
        ).execute().use {
            val ids = JSONObject(it.body!!.string()).getJSONArray("ids")
            (0 until ids.length()).any { index -> ids.getString(index) == userId }
        }
    }.getOrNull()

    fun block(token: String, userId: String, blocked: Boolean): Boolean = runCatching {
        val body = JSONObject().put("userId", userId).put("blocked", blocked).toString().toRequestBody("application/json".toMediaType())
        com.nuvora.app.Net.client.newCall(
            Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/block").header("Authorization", "Bearer $token").post(body).build(),
        ).execute().use { it.isSuccessful }
    }.getOrDefault(false)
}
