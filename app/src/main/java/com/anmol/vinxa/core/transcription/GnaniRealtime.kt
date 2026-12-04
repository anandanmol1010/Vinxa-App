package com.anmol.vinxa.core.transcription

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToLong

/** Events from one Gnani Realtime stream (API_CONTRACT §2.2). Final-only: there are no partial results. */
sealed interface LiveEvent {
    data class Connected(val sampleRate: Int?, val languageCode: String?) : LiveEvent
    data class SpeechStarted(val utteranceId: String?) : LiveEvent
    data object Processing : LiveEvent
    data class Final(
        val segmentId: String,
        val segmentIndex: Int?,
        val utteranceId: String?,
        val text: String,
        val audioDurationMs: Long,
        val latencyMs: Long?,
        val languageCode: String?,
    ) : LiveEvent
    /** A provider `error` message. The stream may stay open (single utterance failure). */
    data class ProviderError(val message: String) : LiveEvent
    data class Failed(val kind: LiveErrorKind, val message: String) : LiveEvent
    data object Closed : LiveEvent
}

enum class LiveErrorKind { AUTH, CREDIT, SCOPE, RATE_LIMIT, CONFIG, NETWORK, SESSION_LIMIT, PROVIDER }

object GnaniRealtimeParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): LiveEvent? {
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return when (o.str("type")) {
            "connected" -> {
                val cfg = o["config"]?.let { runCatching { it.jsonObject }.getOrNull() }
                LiveEvent.Connected(cfg?.int("sample_rate"), cfg?.str("language_code"))
            }
            "speech_start" -> LiveEvent.SpeechStarted(o.str("utterance_id"))
            "processing" -> LiveEvent.Processing
            "transcript" -> {
                val id = o.str("segment_id") ?: return null
                LiveEvent.Final(
                    segmentId = id,
                    segmentIndex = o.int("segment_index"),
                    utteranceId = o.str("utterance_id"),
                    text = o.str("text").orEmpty().trim(),
                    audioDurationMs = (o.dbl("audio_duration_ms") ?: 0.0).roundToLong(),
                    latencyMs = o.dbl("latency")?.roundToLong(),
                    languageCode = o.str("detected_language_code"),
                )
            }
            "error" -> LiveEvent.ProviderError(o.str("message") ?: "Speech provider error")
            else -> null // settings_updated and future message types
        }
    }

    private fun JsonObject.str(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    private fun JsonObject.int(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
    private fun JsonObject.dbl(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
}

interface LiveStream {
    val events: Flow<LiveEvent>
    /** Audio bytes accepted by this stream so far; used to place `speech_start` on the session timeline. */
    val sentBytes: Long
    /** Non-blocking. False when the stream is not open yet, closed, or its send queue is over the bound. */
    fun send(frame: ByteArray, length: Int): Boolean
    /** Flushes the open utterance, waits up to [timeoutMs] for its transcript, then closes normally. */
    suspend fun finish(timeoutMs: Long)
    fun cancel()
}

fun interface LiveTranscriptionProvider {
    fun open(apiKey: String, sampleRate: Int): LiveStream
}

class GnaniRealtimeProvider(
    private val client: OkHttpClient,
    private val url: String = "wss://api.vachana.ai/stt/v3/stream",
) : LiveTranscriptionProvider {

    fun request(apiKey: String, sampleRate: Int): Request = Request.Builder()
        .url(url)
        .header("x-api-key-id", apiKey)
        .header("model", "prisma-v3.0")
        .header("language_code", "hi-IN,en-IN")
        .header("format", "transcribe")
        .header("x-sample-rate", sampleRate.toString())
        .header("x-min-silence-ms", "700")
        .header("x-max-speech-s", "15")
        .header("x-idle-timeout-sec", "300")
        .header("x-api-request-id", UUID.randomUUID().toString())
        .build()

    override fun open(apiKey: String, sampleRate: Int): LiveStream = Stream(client, request(apiKey, sampleRate))

    private class Stream(client: OkHttpClient, request: Request) : LiveStream {
        private val channel = Channel<LiveEvent>(Channel.UNLIMITED)
        private val terminal = AtomicBoolean(false)
        private val open = AtomicBoolean(false)
        private val sent = AtomicLong(0)
        private var awaitingFinal: CompletableDeferred<Unit>? = null
        private val closed = CompletableDeferred<Unit>()
        private val socket: WebSocket

        override val events: Flow<LiveEvent> = channel.receiveAsFlow()
        override val sentBytes: Long get() = sent.get()

        init {
            socket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val event = GnaniRealtimeParser.parse(text) ?: return
                    if (event is LiveEvent.Connected) open.set(true)
                    if (event is LiveEvent.Final) awaitingFinal?.complete(Unit)
                    channel.trySend(event)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) = Unit

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    when (code) {
                        1000, 1005 -> end(LiveEvent.Closed)
                        1001 -> end(LiveEvent.Failed(LiveErrorKind.SESSION_LIMIT, "The live transcript session reached its time limit."))
                        1008 -> end(LiveEvent.Failed(LiveErrorKind.CONFIG, "The speech service rejected the connection settings."))
                        else -> end(LiveEvent.Failed(LiveErrorKind.PROVIDER, "The speech service closed the connection."))
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    end(classify(t, response))
                }
            })
        }

        private fun end(event: LiveEvent) {
            open.set(false)
            if (terminal.compareAndSet(false, true)) {
                channel.trySend(event)
                channel.close()
            }
            awaitingFinal?.complete(Unit)
            closed.complete(Unit)
        }

        override fun send(frame: ByteArray, length: Int): Boolean {
            if (!open.get() || terminal.get()) return false
            if (socket.queueSize() > MAX_QUEUE_BYTES) return false
            val ok = socket.send(frame.toByteString(0, length))
            if (ok) sent.addAndGet(length.toLong())
            return ok
        }

        override suspend fun finish(timeoutMs: Long) {
            if (terminal.get()) return
            if (open.get() && sent.get() > 0) {
                val wait = CompletableDeferred<Unit>().also { awaitingFinal = it }
                socket.send("""{"type":"commit"}""")
                // There is no end-of-stream acknowledgement; wait for the next transcript or the bound.
                withTimeoutOrNull(timeoutMs) { wait.await() }
            }
            socket.close(1000, "done")
            if (withTimeoutOrNull(2_000) { closed.await() } == null) {
                socket.cancel()
                end(LiveEvent.Closed)
            }
        }

        override fun cancel() {
            socket.cancel()
            end(LiveEvent.Closed)
        }

        private fun classify(t: Throwable, response: Response?): LiveEvent.Failed = when (response?.code) {
            401 -> LiveEvent.Failed(LiveErrorKind.AUTH, "Gnani rejected the API key.")
            402 -> LiveEvent.Failed(LiveErrorKind.CREDIT, "Speech credits are exhausted.")
            403 -> LiveEvent.Failed(LiveErrorKind.SCOPE, "This Gnani key does not have Speech-to-Text access.")
            429 -> LiveEvent.Failed(LiveErrorKind.RATE_LIMIT, "Gnani rate limit reached.")
            null -> if (t is IOException) {
                LiveEvent.Failed(LiveErrorKind.NETWORK, "Connection to the speech service was lost.")
            } else {
                LiveEvent.Failed(LiveErrorKind.PROVIDER, "Live transcription failed.")
            }
            else -> LiveEvent.Failed(LiveErrorKind.PROVIDER, "The speech service returned HTTP ${response.code}.")
        }
    }

    companion object {
        /** About 2 s of 16 kHz PCM16. Gnani needs real-time cadence, so a larger backlog is dropped and marked as a gap. */
        const val MAX_QUEUE_BYTES = 64_000L
    }
}
