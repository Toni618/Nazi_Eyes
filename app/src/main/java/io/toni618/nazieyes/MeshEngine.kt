package io.toni618.nazieyes

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionResult
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

internal data class Peer(val endpointId: String, val name: String)

internal class MeshEngine(
    private val context: Context,
    @Volatile private var localName: String,
    private val listener: Listener
) {
    interface Listener {
        fun onStatus(text: String)
        fun onPeers(peers: List<Peer>)
        fun onConnectionRequest(endpointId: String, name: String, token: String)
        fun onMessage(message: ChatMessage)
        fun onIncomingCall(endpointId: String, name: String, callId: String)
        fun onCallState(text: String)
    }

    private val client: ConnectionsClient = Nearby.getConnectionsClient(context)
    private val store = MessageStore(context)
    private val serviceId = "io.toni618.nazieyes.mesh"
    @Volatile private var activeRoom: String = "general"
    private val endpoints = ConcurrentHashMap<String, String>()
    private val connecting = ConcurrentHashMap.newKeySet<String>()
    private val seen = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var running = false
    @Volatile private var activeCallId: String? = null
    @Volatile private var activeCallEndpoint: String? = null
    @Volatile private var audioRunning = false
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var player: AudioTrack? = null
    @Volatile private var audioThread: Thread? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeaker: Boolean = false

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            if (bytes.size >= 40 && String(bytes, 0, 4, Charsets.UTF_8) == "AUD1") {
                val callId = String(bytes, 4, 36, Charsets.UTF_8)
                if (activeCallId == callId) {
                    val audio = player ?: return
                    runCatching { audio.write(bytes, 40, bytes.size - 40, AudioTrack.WRITE_NON_BLOCKING) }
                }
                return
            }
            val packet = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return
            when (packet.optString("type")) {
                "CHAT" -> receiveChat(endpointId, packet)
                "CALL" -> receiveCall(endpointId, packet)
            }
        }
        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            listener.onConnectionRequest(endpointId, info.endpointName, info.authenticationToken)
        }
        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            connecting.remove(endpointId)
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                val name = endpoints[endpointId] ?: "Nearby device"
                endpoints[endpointId] = name
                listener.onStatus("اتصال امن برقرار شد: $name")
            } else {
                listener.onStatus("اتصال برقرار نشد؛ کد ${result.status.statusCode}")
            }
            publishPeers()
        }
        override fun onDisconnected(endpointId: String) {
            endpoints.remove(endpointId)
            connecting.remove(endpointId)
            if (activeCallEndpoint == endpointId) stopAudio("ارتباط تماس قطع شد")
            publishPeers()
        }
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (endpoints.containsKey(endpointId) || !connecting.add(endpointId)) return
            endpoints[endpointId] = info.endpointName
            client.requestConnection(localName, endpointId, lifecycle)
                .addOnFailureListener { connecting.remove(endpointId); endpoints.remove(endpointId); listener.onStatus("درخواست اتصال ناموفق بود") }
        }
        override fun onEndpointLost(endpointId: String) {
            if (!endpoints.containsKey(endpointId)) connecting.remove(endpointId)
        }
    }

    fun setRoom(room: String) { activeRoom = room.trim().ifBlank { "general" } }
    fun setDisplayName(name: String) { if (name.isNotBlank()) localName = name.trim() }

    fun start() {
        if (running) return
        running = true
        val strategy = Strategy.P2P_CLUSTER
        val advertising = AdvertisingOptions.Builder().setStrategy(strategy).build()
        val discovering = DiscoveryOptions.Builder().setStrategy(strategy).build()
        client.startAdvertising(localName, serviceId, lifecycle, advertising)
            .addOnSuccessListener { listener.onStatus("در حال معرفی دستگاه؛ جست‌وجوی همتاها فعال است") }
            .addOnFailureListener { listener.onStatus("تبلیغ دستگاه ناموفق: ${it.localizedMessage ?: "خطا"}") }
        client.startDiscovery(serviceId, discovery, discovering)
            .addOnFailureListener { listener.onStatus("جست‌وجوی دستگاه‌ها ناموفق: ${it.localizedMessage ?: "خطا"}") }
    }

    fun stop() {
        running = false
        stopAudio("تماس متوقف شد")
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        endpoints.clear()
        connecting.clear()
        publishPeers()
        listener.onStatus("مش متوقف شد")
    }

    fun acceptConnection(endpointId: String) {
        client.acceptConnection(endpointId, payloadCallback)
            .addOnFailureListener { listener.onStatus("پذیرش اتصال ناموفق بود: ${it.localizedMessage}") }
    }

    fun rejectConnection(endpointId: String) {
        client.rejectConnection(endpointId)
    }

    fun sendChat(room: String, text: String) {
        setRoom(room)
        val message = ChatMessage(UUID.randomUUID().toString(), localName, room, text, System.currentTimeMillis(), true)
        store.saveMessage(message)
        seen.add(message.id)
        listener.onMessage(message)
        val packet = JSONObject().apply {
            put("type", "CHAT"); put("id", message.id); put("sender", message.sender)
            put("room", message.room); put("body", message.body); put("time", message.time); put("ttl", 5)
        }
        broadcast(packet)
    }

    private fun receiveChat(from: String, packet: JSONObject) {
        val id = packet.optString("id")
        val packetRoom = packet.optString("room", "general")
        if (packetRoom != activeRoom) return
        if (id.isBlank() || !seen.add(id) || store.hasMessage(id)) return
        val msg = ChatMessage(
            id = id,
            sender = packet.optString("sender", "Unknown"),
            room = packetRoom,
            body = packet.optString("body"),
            time = packet.optLong("time", System.currentTimeMillis()),
            outgoing = false
        )
        store.saveMessage(msg)
        listener.onMessage(msg)
        val ttl = packet.optInt("ttl", 0)
        if (ttl > 0) {
            packet.put("ttl", ttl - 1)
            broadcast(packet, from)
        }
    }

    private fun receiveCall(from: String, packet: JSONObject) {
        val action = packet.optString("action")
        val callId = packet.optString("callId")
        when (action) {
            "INVITE" -> if (activeCallId == null) listener.onIncomingCall(from, endpoints[from] ?: "Nearby device", callId)
            "ACCEPT" -> if (activeCallId == callId) startAudio(from, callId)
            "REJECT" -> if (activeCallId == callId) stopAudio("تماس رد شد")
            "END" -> if (activeCallId == callId) stopAudio("طرف مقابل تماس را پایان داد")
        }
    }

    fun call(endpointId: String) {
        if (activeCallId != null) { listener.onCallState("یک تماس در حال اجراست"); return }
        if (!endpoints.containsKey(endpointId)) { listener.onCallState("دستگاه دیگر متصل نیست"); return }
        val id = UUID.randomUUID().toString()
        activeCallId = id
        activeCallEndpoint = endpointId
        sendCallControl(endpointId, "INVITE", id)
        listener.onCallState("در انتظار پاسخ ${endpoints[endpointId] ?: "دستگاه"}…")
    }

    fun acceptCall(endpointId: String, callId: String) {
        activeCallId = callId
        activeCallEndpoint = endpointId
        sendCallControl(endpointId, "ACCEPT", callId)
        startAudio(endpointId, callId)
    }

    fun rejectCall(endpointId: String, callId: String) {
        sendCallControl(endpointId, "REJECT", callId)
    }

    fun endCall() {
        val endpoint = activeCallEndpoint
        val id = activeCallId
        if (endpoint != null && id != null) sendCallControl(endpoint, "END", id)
        stopAudio("تماس پایان یافت")
    }

    private fun sendCallControl(endpointId: String, action: String, callId: String) {
        val packet = JSONObject().apply { put("type", "CALL"); put("action", action); put("callId", callId) }
        send(endpointId, packet)
    }

    private fun startAudio(endpointId: String, callId: String) {
        if (activeCallId != callId || activeCallEndpoint != endpointId) return
        if (audioRunning) return
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            previousAudioMode = audioManager.mode
            @Suppress("DEPRECATION")
            run { previousSpeaker = audioManager.isSpeakerphoneOn; audioManager.mode = AudioManager.MODE_IN_COMMUNICATION; audioManager.isSpeakerphoneOn = true }
            val sampleRate = 16_000
            val inputMin = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val outputMin = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            require(inputMin > 0 && outputMin > 0) { "Audio device unavailable" }
            val inputFormat = AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            val outputFormat = AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            val input = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION).setAudioFormat(inputFormat).setBufferSizeInBytes(max(inputMin * 2, 2560)).build()
            val output = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(outputFormat)
                .setBufferSizeInBytes(max(outputMin * 2, 5120))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            recorder = input
            player = output
            input.startRecording()
            output.play()
            audioRunning = true
            audioThread = Thread {
                val frame = ByteArray(640) // 20 ms, 16 kHz, mono, 16-bit PCM
                val header = ("AUD1" + callId).toByteArray(Charsets.UTF_8)
                while (audioRunning && activeCallId == callId) {
                    val count = runCatching { input.read(frame, 0, frame.size) }.getOrDefault(-1)
                    if (count > 0) {
                        val packet = ByteArray(header.size + count)
                        System.arraycopy(header, 0, packet, 0, header.size)
                        System.arraycopy(frame, 0, packet, header.size, count)
                        client.sendPayload(endpointId, Payload.fromBytes(packet))
                    }
                }
            }.apply { name = "eye-mesh-audio"; isDaemon = true; start() }
            listener.onCallState("تماس صوتی فعال است با ${endpoints[endpointId] ?: "دستگاه"}")
        } catch (error: Exception) {
            stopAudio("شروع صدا ناموفق بود: ${error.localizedMessage ?: "خطا"}")
        }
    }

    private fun stopAudio(message: String) {
        audioRunning = false
        runCatching { recorder?.stop() }; runCatching { recorder?.release() }; recorder = null
        runCatching { player?.pause() }; runCatching { player?.flush() }; runCatching { player?.stop() }; runCatching { player?.release() }; player = null
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        @Suppress("DEPRECATION")
        run { audioManager.mode = previousAudioMode; audioManager.isSpeakerphoneOn = previousSpeaker }
        activeCallId = null
        activeCallEndpoint = null
        listener.onCallState(message)
    }

    private fun broadcast(packet: JSONObject, except: String? = null) {
        val bytes = packet.toString().toByteArray(Charsets.UTF_8)
        endpoints.keys.toList().filter { it != except }.forEach { endpoint ->
            client.sendPayload(endpoint, Payload.fromBytes(bytes))
        }
    }

    private fun send(endpointId: String, packet: JSONObject) {
        if (endpoints.containsKey(endpointId)) client.sendPayload(endpointId, Payload.fromBytes(packet.toString().toByteArray(Charsets.UTF_8)))
    }

    private fun publishPeers() = listener.onPeers(endpoints.entries.map { Peer(it.key, it.value) }.sortedBy { it.name })
}
