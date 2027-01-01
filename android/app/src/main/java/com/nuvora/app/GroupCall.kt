package com.nuvora.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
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

private val roomClient = com.nuvora.app.Net.client

private suspend fun room(token: String, path: String, body: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(BuildConfig.API_BASE_URL + "api/native/rooms/" + path)
        .header("Authorization", "Bearer $token").post(body.toString().toRequestBody("application/json".toMediaType()))
    roomClient.newCall(request.build()).execute().use {
        val text = it.body!!.string()
        check(it.isSuccessful) { runCatching { JSONObject(text).getString("error") }.getOrDefault("Server error ${it.code}") }
        JSONObject(text)
    }
}

private class Mesh(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val module: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val source: AudioSource
    private val microphone: AudioTrack
    private val peers = mutableMapOf<String, PeerConnection>()
    private val ready = mutableMapOf<String, CompletableDeferred<Unit>>()

    init {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        module = JavaAudioDeviceModule.builder(context).createAudioDeviceModule()
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(module).createPeerConnectionFactory()
        source = factory.createAudioSource(MediaConstraints())
        microphone = factory.createAudioTrack("mic", source)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        @Suppress("DEPRECATION")
        audio.isSpeakerphoneOn = true
    }

    private fun create(id: String): PeerConnection {
        drop(id)
        val gathered = CompletableDeferred<Unit>()
        val ice = PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        val peer = factory.createPeerConnection(PeerConnection.RTCConfiguration(listOf(ice)), object : PeerConnection.Observer {
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) { if (s == PeerConnection.IceGatheringState.COMPLETE) gathered.complete(Unit) }
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
            override fun onSignalingChange(s: PeerConnection.SignalingState) {}
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceCandidate(c: IceCandidate) {}
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
            override fun onAddStream(s: MediaStream) {}
            override fun onRemoveStream(s: MediaStream) {}
            override fun onDataChannel(d: DataChannel) {}
            override fun onRenegotiationNeeded() {}
        })!!
        peer.addTrack(microphone, listOf("nuvora"))
        peers[id] = peer
        ready[id] = gathered
        return peer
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

    private suspend fun local(id: String, peer: PeerConnection, description: SessionDescription): String {
        describe { peer.setLocalDescription(it, description) }
        withTimeoutOrNull(4000) { ready[id]?.await() }
        return peer.localDescription.description
    }

    suspend fun offer(id: String): String {
        val peer = create(id)
        return local(id, peer, describe { peer.createOffer(it, MediaConstraints()) }!!)
    }

    suspend fun answer(id: String, offer: String): String {
        val peer = create(id)
        describe { peer.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offer)) }
        return local(id, peer, describe { peer.createAnswer(it, MediaConstraints()) }!!)
    }

    suspend fun accept(id: String, answer: String) {
        val peer = peers[id] ?: return
        describe { peer.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, answer)) }
    }

    fun drop(id: String) { peers.remove(id)?.dispose(); ready.remove(id) }
    fun keep(ids: Set<String>) { peers.keys.toList().filter { it !in ids }.forEach { drop(it) } }
    fun mute(on: Boolean) { microphone.setEnabled(!on) }
    fun close() {
        keep(emptySet()); source.dispose(); factory.dispose(); module.release()
        audio.mode = AudioManager.MODE_NORMAL
    }
}

@Composable
fun GroupCallDialog(token: String, groupId: String, name: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var status by remember { mutableStateOf("Joining…") }
    var people by remember { mutableStateOf(emptyList<String>()) }
    var muted by remember { mutableStateOf(false) }
    var mesh by remember { mutableStateOf<Mesh?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; if (!it) onClose() }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.RECORD_AUDIO) }
    LaunchedEffect(allowed) {
        if (!allowed) return@LaunchedEffect
        var engine: Mesh? = null
        suspend fun signal(to: String, type: String, sdp: String) {
            room(token, "$groupId/signal", JSONObject().put("to", to).put("type", type).put("sdp", sdp))
        }
        try {
            val m = Mesh(context.applicationContext).also { engine = it; mesh = it }
            val joined = room(token, "$groupId/join").getJSONArray("others")
            for (i in 0 until joined.length()) {
                val id = joined.getString(i)
                signal(id, "offer", m.offer(id))
            }
            while (true) {
                val update = room(token, "$groupId/poll")
                val members = update.getJSONArray("members")
                val list = (0 until members.length()).map { members.getJSONObject(it) }
                people = list.map { it.getString("name") }
                m.keep(list.map { it.getString("id") }.toSet())
                val signals = update.getJSONArray("signals")
                for (i in 0 until signals.length()) {
                    val item = signals.getJSONObject(i)
                    val from = item.getString("from")
                    if (item.getString("type") == "offer") signal(from, "answer", m.answer(from, item.getString("sdp")))
                    else m.accept(from, item.getString("sdp"))
                }
                status = if (list.size > 1) "On call" else "Waiting for others…"
                delay(1500)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = e.message ?: "The call couldn't start."
        } finally {
            mesh = null
            engine?.close()
            withContext(NonCancellable) { runCatching { room(token, "$groupId/leave") } }
        }
    }
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF030624)).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            FacePhoto(name, null, 130)
            Text(name, color = Color.White, fontSize = 26.sp)
            Text(status, color = Color(0xFFAAB8DD))
            people.forEach { Text(it, color = Color.White, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(36.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                OutlinedButton(onClick = { muted = !muted; mesh?.mute(muted) }) { Text(if (muted) "Unmute" else "Mute") }
                Button(onClick = onClose, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE5484D))) { Text("Leave") }
            }
        }
    }
}
