package com.nuvora.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.RingtoneManager
import androidx.compose.ui.viewinterop.AndroidView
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
object CallRequest {
    var video = false
    var photo: String? = null
    var target by mutableStateOf<Pair<String, String>?>(null)
}

private data class Call(val id: String, val name: String, val peerId: String, val offer: String?, val incoming: Boolean, val video: Boolean, val photo: String?)

private val http = com.nuvora.app.Net.client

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

/** One call connection. Audio travels phone to phone, using a free public STUN server. */
private class Voice(context: Context, val video: Boolean, servers: JSONObject?) {
    private val egl = EglBase.create()
    private var camera: CameraVideoCapturer? = null
    private var helper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private val microphone: AudioTrack
    var localView: SurfaceViewRenderer? = null
        private set
    var remoteView: SurfaceViewRenderer? = null
        private set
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
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(module)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
        if (video) remoteView = SurfaceViewRenderer(context).also { it.init(egl.eglBaseContext, null) }
        val ice = mutableListOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        val relay = servers?.optString("url").orEmpty()
        if (relay.isNotEmpty()) ice.add(
            PeerConnection.IceServer.builder(relay.split(",")).setUsername(servers!!.optString("username"))
                .setPassword(servers.optString("credential")).createIceServer(),
        )
        peer = factory.createPeerConnection(PeerConnection.RTCConfiguration(ice), object : PeerConnection.Observer {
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
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                val track = receiver.track()
                val view = remoteView
                if (track is VideoTrack && view != null) track.addSink(view)
            }
        })!!
        source = factory.createAudioSource(MediaConstraints())
        microphone = factory.createAudioTrack("mic", source)
        peer.addTrack(microphone, listOf("nuvora"))
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        audio.isSpeakerphoneOn = video
        if (video) startCamera(context)
    }

    private fun startCamera(context: Context) {
        val cameras = Camera2Enumerator(context)
        val name = cameras.deviceNames.firstOrNull { cameras.isFrontFacing(it) } ?: cameras.deviceNames.firstOrNull() ?: return
        val capturer = cameras.createCapturer(name, null) ?: return
        val textures = SurfaceTextureHelper.create("camera", egl.eglBaseContext)
        val output = factory.createVideoSource(false)
        capturer.initialize(textures, context, output.capturerObserver)
        capturer.startCapture(640, 480, 24)
        val view = SurfaceViewRenderer(context)
        view.init(egl.eglBaseContext, null)
        view.setZOrderMediaOverlay(true)
        view.setMirror(true)
        val track = factory.createVideoTrack("camera", output)
        track.addSink(view)
        peer.addTrack(track, listOf("nuvora"))
        camera = capturer; helper = textures; videoSource = output; localView = view
    }

    fun mute(on: Boolean) { microphone.setEnabled(!on) }
    @Suppress("DEPRECATION")
    fun speaker(on: Boolean) { audio.isSpeakerphoneOn = on }
    fun flip() { camera?.switchCamera(null) }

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
        runCatching { camera?.stopCapture() }
        camera?.dispose()
        peer.dispose(); source.dispose(); videoSource?.dispose(); helper?.dispose(); factory.dispose(); module.release()
        localView?.release(); remoteView?.release(); egl.release()
        audio.isSpeakerphoneOn = false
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
    var engine by remember { mutableStateOf<Voice?>(null) }
    var muted by remember { mutableStateOf(false) }
    var loud by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.all { it }) answered = true else status = "Microphone and camera permission are needed."
    }
    fun start() {
        val needed = if (call?.video == true) listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        else listOf(Manifest.permission.RECORD_AUDIO)
        if (needed.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) answered = true
        else permission.launch(needed.toTypedArray())
    }
    fun finish() {
        call?.let { logCall(context, it.peerId, it.name, it.incoming, answered) }
        val id = call?.id
        call = null; answered = false; status = ""
        if (!id.isNullOrEmpty()) CoroutineScope(Dispatchers.IO).launch { runCatching { api(token, "/$id/end", JSONObject()) } }
    }

    LaunchedEffect(CallRequest.target) {
        val target = CallRequest.target ?: return@LaunchedEffect
        CallRequest.target = null
        if (call == null) {
            call = Call("", target.second, target.first, null, false, CallRequest.video, CallRequest.photo)
            muted = false; loud = CallRequest.video
            status = "Calling…"
            start()
        }
    }
    LaunchedEffect(token) {
        while (true) {
            if (call == null) runCatching { api(token, "/incoming") }.getOrNull()?.let {
                if (it.has("id") && call == null) {
                    val offer = it.getString("offer")
                    val video = offer.contains("m=video")
                    status = if (video) "Incoming video call" else "Incoming voice call"
                    muted = false; loud = video
                    call = Call(it.getString("id"), it.getString("name"), it.optString("from"), offer, true, video, it.optString("photo"))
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
    // The caller hears ringing until the other person answers.
    DisposableEffect(status) {
        val tone = if (status == "Ringing…") android.media.ToneGenerator(AudioManager.STREAM_VOICE_CALL, 80) else null
        tone?.startTone(android.media.ToneGenerator.TONE_SUP_RINGTONE)
        onDispose { tone?.stopTone(); tone?.release() }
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
            val relay = runCatching { api(token, "/relay") }.getOrNull()
            val v = Voice(context.applicationContext, current.video, relay).also { voice = it }
            engine = v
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
            engine = null
            voice?.close()
        }
    }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xFF030624))) {
            val active = engine
            val remote = active?.remoteView
            val local = active?.localView
            if (remote != null) AndroidView(factory = { remote }, modifier = Modifier.fillMaxSize())
            if (local != null) AndroidView(factory = { local }, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp).size(110.dp, 150.dp))
            Column(
                Modifier.align(if (remote != null) Alignment.BottomCenter else Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (remote == null) {
                    FacePhoto(current.name, current.photo, 160)
                    Spacer(Modifier.height(20.dp))
                }
                Text(current.name, color = Color.White, fontSize = 30.sp)
                Spacer(Modifier.height(10.dp))
                Text(status, color = Color(0xFFAAB8DD))
                Spacer(Modifier.height(32.dp))
                if (active != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { muted = !muted; active.mute(muted) }) { Text(if (muted) "Unmute" else "Mute") }
                    OutlinedButton(onClick = { loud = !loud; active.speaker(loud) }) { Text(if (loud) "Earpiece" else "Speaker") }
                    if (current.video) OutlinedButton(onClick = { active.flip() }) { Text("Flip") }
                }
                Spacer(Modifier.height(16.dp))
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
}

private fun logCall(context: Context, peerId: String, name: String, incoming: Boolean, answered: Boolean) {
    val prefs = context.getSharedPreferences("call_log", Context.MODE_PRIVATE)
    val old = org.json.JSONArray(prefs.getString("items", "[]"))
    val list = org.json.JSONArray().put(
        JSONObject().put("peer", peerId).put("name", name).put("incoming", incoming)
            .put("answered", answered).put("at", System.currentTimeMillis()),
    )
    for (i in 0 until minOf(old.length(), 99)) list.put(old.getJSONObject(i))
    prefs.edit().putString("items", list.toString()).apply()
}

@Composable
fun CallLogPage(onOpen: (String, String) -> Unit) {
    val context = LocalContext.current
    val items = remember(CallRequest.target) {
        val list = org.json.JSONArray(context.getSharedPreferences("call_log", Context.MODE_PRIVATE).getString("items", "[]"))
        (0 until list.length()).map { list.getJSONObject(it) }
    }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item { SectionHeading("Recent calls", "Kept on this phone only") }
        if (items.isEmpty()) item { Text("No calls yet. Open a chat and tap Call.", color = Color(0xFFAAB8DD)) }
        items(items.size) { index ->
            val entry = items[index]
            val peer = entry.optString("peer")
            val missed = entry.getBoolean("incoming") && !entry.getBoolean("answered")
            Row(Modifier.fillMaxWidth().neonCard().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Ring(entry.getString("name"))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(entry.getString("name"), color = if (missed) Color(0xFFFF6B6B) else Color.White, fontSize = 17.sp)
                    val kind = if (missed) "↙ Missed" else if (entry.getBoolean("incoming")) "↙ Incoming" else "↗ Outgoing"
                    Text(kind + " • " + java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(entry.getLong("at")), color = Color(0xFFAAB8DD), fontSize = 12.sp)
                }
                if (peer.isNotEmpty()) {
                    TextButton(onClick = { onOpen(peer, entry.getString("name")) }) { Text("Chat") }
                    androidx.compose.material3.IconButton(onClick = { CallRequest.video = false; CallRequest.photo = null; CallRequest.target = peer to entry.getString("name") }) {
                        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_calls), contentDescription = "Call", tint = Color(0xFF2EE66B))
                    }
                }
            }
        }
    }
}
