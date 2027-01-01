package com.nuvora.app

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One patient connection for the whole app: a sleeping server can take about a minute to wake. */
object Net {
    // Only reads are repeated, so a message or payment request is never sent twice.
    private val retryReads = Interceptor { chain ->
        val request = chain.request()
        var attempts = if (request.method == "GET") 3 else 1
        while (true) {
            try {
                return@Interceptor chain.proceed(request)
            } catch (error: IOException) {
                attempts--
                if (attempts == 0 || chain.call().isCanceled()) throw error
                Thread.sleep(1500)
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .addInterceptor(retryReads)
        .build()

    /** Says in plain words why this phone can't reach NUVORA. */
    fun explain(error: Throwable): String = when (error) {
        is java.net.UnknownHostException ->
            "This phone can't find the NUVORA server. Turn Private DNS and VPN off, or switch between Wi-Fi and mobile data."
        is javax.net.ssl.SSLException ->
            "Secure connection failed. Set the phone's date and time to automatic, and turn off VPN or ad blockers."
        is java.net.SocketTimeoutException ->
            "The server is waking up or your network is slow. Wait a minute and try again."
        else -> "Can't reach NUVORA (${error.javaClass.simpleName}). Check data saver and VPN, then try again."
    }

    fun test(): String = try {
        val started = System.currentTimeMillis()
        client.newCall(Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/version").build()).execute().use {
            val seconds = (System.currentTimeMillis() - started) / 1000
            if (it.isSuccessful) "Connected to NUVORA in $seconds s." else "The server answered with error ${it.code}."
        }
    } catch (error: IOException) {
        explain(error)
    }
}
