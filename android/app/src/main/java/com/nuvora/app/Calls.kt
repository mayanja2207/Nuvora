package com.nuvora.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.RingtoneManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule

/** Set by a chat's call button. */
object CallRequest { var target by mutableStateOf<Pair<String, String>?>(null) }

private data class Call(val id: String, val name: String, val peerId: String, val offer: String?, val incoming: Boolean)

private val http = OkHttpClient()

private suspend fun api(token: String, path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
    val request = Request.Builder()
        .url(BuildConfig.API_BASE_URL + "api/native/calls" + path)
        .header("Authorization", "Bearer $token")
    if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
    http.newCall(request.build()).execute().use {
        check(it.isSuccessful) { "Call server error ${it.code}" }
        JSONObject(it.body!!.string())
    }
}

/** One voice connection. Audio travels phone to phone, using a free public STUN server. */
private class Voice(context: Context) {
    private val gathered = CompletableDeferred<Unit>()
    @Volatile var failed = false
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val module: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val source: AudioSource
    private val peer: PeerConnection

    init {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        module = JavaAudioDeviceModule.builder(context).createAudioDeviceModule()
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(module).createPeerConnectionFactory()
        val ice = PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        peer = factory.createPeerConnection(PeerConnection.RTCConfiguration(listOf(ice)), object : PeerConnection.Observer {
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) { if (s == PeerConnection.IceGatheringState.COMPLETE) gathered.complete(Unit) }
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) { if (s == PeerConnection.IceConnectionState.FAILED) failed = true }
            override fun onSignalingChange(s: PeerConnection.SignalingState) {}
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceCandidate(c: IceCandidate) {}
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
            override fun onAddStream(s: MediaStream) {}
            override fun onRemoveStream(s: MediaStream) {}
            override fun onDataChannel(d: DataChannel) {}
            override fun onRenegotiationNeeded() {}
        })!!
        source = factory.createAudioSource(MediaConstraints())
        peer.addTrack(factory.createAudioTrack("mic", source), listOf("nuvora"))
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
    }

    private suspend fun describe(run: (SdpObserver) -> Unit): SessionDescription? {
        val result = CompletableDeferred<SessionDescription?>()
        run(object : SdpObserver {
            override fun onCreateSuccess(d: SessionDescription) { result.complete(d) }
            override fun onSetSuccess() { result.complete(null) }
            override fun onCreateFailure(e: String) { result.completeExceptionally(IllegalStateException(e)) }
            override fun onSetFailure(e: String) { result.completeExceptionally(IllegalStateException(e)) }
        })
        return result.await()
    }

    private suspend fun local(description: SessionDescription): String {
        describe { peer.setLocalDescription(it, description) }
        withTimeoutOrNull(4000) { gathered.await() }
        return peer.localDescription.description
    }

    suspend fun offer() = local(describe { peer.createOffer(it, MediaConstraints()) }!!)
    suspend fun answer(offer: String): String {
        describe { peer.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offer)) }
        return local(describe { peer.createAnswer(it, MediaConstraints()) }!!)
    }
    suspend fun accept(answer: String) {
        describe { peer.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, answer)) }
    }
    fun close() {
        peer.dispose(); source.dispose(); factory.dispose(); module.release()
        audio.mode = AudioManager.MODE_NORMAL
    }
}

/** Watches for incoming calls while NUVORA is open and draws the call screen. */
@Composable
fun CallHost(token: String) {
    val context = LocalContext.current
    var call by remember { mutableStateOf<Call?>(null) }
    var answered by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) answered = true else status = "Microphone permission is needed. Tap Accept to try again."
    }
    fun start() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) answered = true
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun finish() {
        val id = call?.id
        call = null; answered = false; status = ""
        if (!id.isNullOrEmpty()) CoroutineScope(Dispatchers.IO).launch { runCatching { api(token, "/$id/end", JSONObject()) } }
    }

    LaunchedEffect(CallRequest.target) {
        val target = CallRequest.target ?: return@LaunchedEffect
        CallRequest.target = null
        if (call == null) {
            call = Call("", target.second, target.first, null, false)
            status = "Calling…"
            start()
        }
    }
    LaunchedEffect(token) {
        while (true) {
            if (call == null) runCatching { api(token, "/incoming") }.getOrNull()?.let {
                if (it.has("id") && call == null) {
                    status = "Incoming voice call"
                    call = Call(it.getString("id"), it.getString("name"), "", it.getString("offer"), true)
                }
            }
            delay(3000)
        }
    }

    val current = call ?: return
    DisposableEffect(current.incoming, answered) {
        val tone = if (current.incoming && !answered)
            RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)) else null
        tone?.play()
        onDispose { tone?.stop() }
    }
    // Stop ringing if the caller gives up.
    LaunchedEffect(current.id, answered) {
        if (current.incoming && !answered) while (true) {
            delay(2000)
            if (runCatching { api(token, "/${current.id}").getBoolean("ended") }.getOrDefault(false)) finish()
        }
    }
    LaunchedEffect(answered) {
        if (!answered) return@LaunchedEffect
        var voice: Voice? = null
        var id = current.id
        try {
            val v = Voice(context.applicationContext).also { voice = it }
            if (current.incoming) {
                status = "Connecting…"
                api(token, "/$id/answer", JSONObject().put("answer", v.answer(current.offer!!)))
                status = "On call"
            } else {
                id = api(token, "", JSONObject().put("calleeId", current.peerId).put("offer", v.offer())).getString("id")
                call = current.copy(id = id)
                status = "Ringing…"
            }
            var connected = current.incoming
            while (!v.failed) {
                delay(2000)
                val info = api(token, "/$id")
                if (info.getBoolean("ended")) break
                if (!connected && info.has("answer")) {
                    v.accept(info.getString("answer")); connected = true; status = "On call"
                }
            }
            if (v.failed) { status = "Couldn't connect on this network"; delay(2500) }
            finish()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = "Call failed. Check your connection."
            delay(2500)
            finish()
        } finally {
            voice?.close()
        }
    }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF070B24)).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(current.name, color = Color.White, fontSize = 30.sp)
            Spacer(Modifier.height(10.dp))
            Text(status, color = Color(0xFFA6B5D8))
            Spacer(Modifier.height(56.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Button(onClick = { finish() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE5484D))) {
                    Text(if (current.incoming && !answered) "Decline" else "End call")
                }
                if (current.incoming && !answered) Button(onClick = { start() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF12B76A))) {
                    Text("Accept")
                }
            }
        }
    }
}
