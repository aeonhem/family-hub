package com.aeonhem.familyhub.data

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

const val LIVE_VOICE_WS_URL = "ws://192.168.20.105:8092/voice-live"
private const val SAMPLE_RATE = 16000
private const val CHUNK_BYTES = 640 // 20 ms of 16 kHz, 16-bit mono PCM

sealed interface LiveVoiceEvent {
    data object Ready : LiveVoiceEvent
    data class State(val state: String) : LiveVoiceEvent
    data class TranscriptDelta(val delta: String) : LiveVoiceEvent
    data class CallerTranscript(val text: String) : LiveVoiceEvent
    data class Action(val summary: String) : LiveVoiceEvent
    data class Muted(val muted: Boolean) : LiveVoiceEvent
    data class Error(val message: String) : LiveVoiceEvent
    data class Ended(val reason: String, val message: String) : LiveVoiceEvent
}

fun parseLiveVoiceEvent(raw: String): LiveVoiceEvent? {
    val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    return when (obj.optString("type")) {
        "ready" -> LiveVoiceEvent.Ready
        "state" -> LiveVoiceEvent.State(obj.optString("state", "ready"))
        "transcript_delta" -> LiveVoiceEvent.TranscriptDelta(obj.optString("delta"))
        "caller_transcript" -> LiveVoiceEvent.CallerTranscript(obj.optString("text"))
        "action" -> LiveVoiceEvent.Action(obj.optString("summary"))
        "muted" -> LiveVoiceEvent.Muted(obj.optBoolean("muted"))
        "error" -> LiveVoiceEvent.Error(obj.optString("message", "Live voice error"))
        "ended" -> LiveVoiceEvent.Ended(
            reason = obj.optString("reason", "ended"),
            message = obj.optString("message", "Session ended."),
        )
        else -> null
    }
}

fun buildLiveStartPayload(token: String, person: String, autoMute: Boolean): String =
    JSONObject()
        .put("type", "start")
        .put("token", token)
        .put("person", person)
        .put("autoMute", autoMute)
        .toString()

/**
 * Streams 16 kHz mono PCM from the phone mic (with hardware noise suppression via
 * VOICE_COMMUNICATION) to the laptop Fish Realtime bridge on home Wi-Fi.
 */
class LiveVoiceSession(
    private val token: String,
    private val person: String,
    initialAutoMute: Boolean = false,
    private val wsUrl: String = LIVE_VOICE_WS_URL,
    private val onEvent: (LiveVoiceEvent) -> Unit,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val closed = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val autoMute = AtomicBoolean(initialAutoMute)
    @Volatile private var ws: WebSocket? = null
    @Volatile private var recordThread: Thread? = null
    @Volatile private var audioRecord: AudioRecord? = null

    fun start() {
        val req = Request.Builder().url(wsUrl).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(buildLiveStartPayload(token, person, autoMute.get()))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val ev = parseLiveVoiceEvent(text) ?: return
                if (ev is LiveVoiceEvent.Ready) startMicLoop(webSocket)
                onEvent(ev)
                if (ev is LiveVoiceEvent.Ended) closeInternal(sendEnd = false)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (closed.compareAndSet(false, true)) {
                    stopMic()
                    onEvent(LiveVoiceEvent.Ended(
                        reason = "connection_failed",
                        message = "Couldn't reach the TV laptop on home Wi-Fi. Try One-shot mode.",
                    ))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (closed.compareAndSet(false, true)) {
                    stopMic()
                    onEvent(LiveVoiceEvent.Ended("closed", "Session closed."))
                }
            }
        })
    }

    fun setMuted(isMuted: Boolean) {
        muted.set(isMuted)
        ws?.send(JSONObject().put("type", "mute").put("muted", isMuted).toString())
    }

    fun setAutoMute(enabled: Boolean) {
        autoMute.set(enabled)
        ws?.send(JSONObject().put("type", "auto_mute").put("enabled", enabled).toString())
    }

    fun stopTv() {
        ws?.send(JSONObject().put("type", "stop_tv").toString())
    }

    fun end() {
        closeInternal(sendEnd = true)
    }

    private fun closeInternal(sendEnd: Boolean) {
        if (!closed.compareAndSet(false, true)) return
        stopMic()
        val socket = ws
        ws = null
        if (sendEnd) {
            runCatching { socket?.send(JSONObject().put("type", "end").toString()) }
        }
        runCatching { socket?.close(1000, "done") }
        client.dispatcher.executorService.shutdown()
    }

    @SuppressLint("MissingPermission")
    private fun startMicLoop(socket: WebSocket) {
        if (recordThread != null || closed.get()) return
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            onEvent(LiveVoiceEvent.Error("Microphone buffer setup failed."))
            closeInternal(sendEnd = true)
            return
        }
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, CHUNK_BYTES * 4),
            )
        } catch (_: SecurityException) {
            onEvent(LiveVoiceEvent.Error("Microphone permission is required."))
            closeInternal(sendEnd = true)
            return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            onEvent(LiveVoiceEvent.Error("Could not start microphone."))
            closeInternal(sendEnd = true)
            return
        }
        audioRecord = rec
        val t = Thread({
            val buf = ByteArray(CHUNK_BYTES)
            val silence = ByteArray(CHUNK_BYTES)
            try {
                rec.startRecording()
                while (!closed.get()) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) {
                        val payload = if (muted.get()) silence.toByteString(0, n) else buf.toByteString(0, n)
                        socket.send(payload)
                    }
                }
            } catch (_: Exception) {
                // Socket or recorder stopped.
            } finally {
                runCatching { rec.stop() }
                runCatching { rec.release() }
            }
        }, "familyhub-live-mic")
        recordThread = t
        t.start()
    }

    private fun stopMic() {
        val rec = audioRecord
        audioRecord = null
        runCatching { rec?.stop() }
        recordThread = null
    }
}
