package com.callpilot.phone.ai.stt

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Streaming WebSocket client for `models/gemini-3.5-transcribe-live` matching `WarmGeminiPoolV4`
 * (`ultra_stt_v4.py`): handles RFC 6455 binary UTF-8 JSON frames (`ByteString`), `6400`-byte PCM
 * chunks with `200 ms / 400 ms` silence padding (`1,456 ms` verified Hindi+English sweet spot),
 * interim fallback, contact `customVocabulary`, socket prewarming, and `audioStreamEnd: true`.
 */
class GeminiTranscribeClient(
    private val httpClient: OkHttpClient = com.callpilot.phone.ai.AiHttpClients.liveWebSocketClient,
) {
    data class LiveTranscriptionResult(
        val text: String,
        val languageCode: String,
        val elapsedMs: Double,
        val ok: Boolean,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var prewarmedSocket: PrewarmedSocket? = null

    private companion object {
        const val SOCKET_CLOSED_SENTINEL = "\u0000__WS_CLOSED__"
    }

    private data class PrewarmedSocket(
        val ws: WebSocket,
        val queue: LinkedBlockingQueue<String>,
        val setupReady: CompletableDeferred<Boolean>,
        val failed: CompletableDeferred<String>,
        val closed: CompletableDeferred<Boolean>,
        val cacheSignature: String,
        @Volatile var failureReason: String? = null,
    )

    internal fun buildSignature(apiKey: String, customVocabulary: List<String>): String =
        "$apiKey|${customVocabulary.joinToString("\u0001")}"

    suspend fun transcribe(
        pcm16kMono: ByteArray,
        apiKey: String,
        customVocabulary: List<String> = emptyList(),
        prewarmNext: Boolean = true,
    ): LiveTranscriptionResult {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return LiveTranscriptionResult("", "", 0.0, false, "Missing Gemini API key")
        }
        if (pcm16kMono.size < 640) {
            return LiveTranscriptionResult("", "", 0.0, true, null)
        }

        val durSec = pcm16kMono.size / (SpeechDsp.SAMPLE_RATE * 2.0)
        // Empirically verified sweet spot (task-3815): 200ms lead + 400ms trail @ 6400B chunks
        // finalizes both Hindi & English cleanly in ~1.4-1.5s without endpointing stalls.
        val leadSilence = 6_400
        val trailSilence = 12_800
        val padded = ByteArray(leadSilence + pcm16kMono.size + trailSilence)
        System.arraycopy(pcm16kMono, 0, padded, leadSilence, pcm16kMono.size)
        val longMultiClause = durSec >= 5.5

        var lastError: String? = null
        for (attempt in 0..1) {
            val t0 = System.nanoTime()
            var sock: PrewarmedSocket? = null
            try {
                sock = takeOrConnect(cleanKey, customVocabulary)
                val ready = withTimeoutOrNull(5_000) { sock.setupReady.await() } ?: false
                if (!ready || sock.failed.isCompleted) {
                    val reason = sock.failureReason ?: "Gemini setup timed out"
                    throw IllegalStateException(reason)
                }
                if (prewarmNext && attempt == 0) {
                    prewarm(cleanKey, customVocabulary)
                }

                var off = 0
                while (off < padded.size) {
                    val len = minOf(6_400, padded.size - off)
                    val chunkB64 = Base64.encodeToString(padded, off, len, Base64.NO_WRAP)
                    val frame = """{"realtimeInput":{"audio":{"data":"$chunkB64","mimeType":"audio/pcm;rate=16000"}}}"""
                    sock.ws.send(frame)
                    off += len
                }
                sock.ws.send("""{"realtimeInput":{"audioStreamEnd":true}}""")

                val parts = mutableListOf<String>()
                var lastInterim = ""
                val langs = mutableListOf<String>()
                var gotAny = false
                val totalDeadlineMs = if (longMultiClause) {
                    maxOf(7_500L, ((durSec * 1.15 + 3.5) * 1000).toLong())
                } else {
                    6_000L
                }
                val deadline = System.currentTimeMillis() + totalDeadlineMs

                while (System.currentTimeMillis() < deadline &&
                    !sock.failed.isCompleted &&
                    (!sock.closed.isCompleted || sock.queue.isNotEmpty())
                ) {
                    val waitMs = minOf(
                        if (gotAny || lastInterim.isNotBlank()) 350L else 3_000L,
                        maxOf(50L, deadline - System.currentTimeMillis()),
                    )
                    val raw = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        sock.queue.poll(waitMs, TimeUnit.MILLISECONDS)
                    } ?: break
                    if (raw == SOCKET_CLOSED_SENTINEL) {
                        if (sock.queue.isEmpty()) break else continue
                    }

                    val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                    val sc = obj.optJSONObject("serverContent") ?: continue
                    sc.optJSONObject("interimInputTranscription")
                        ?.optString("text", "")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { lastInterim = it }
                    val it = sc.optJSONObject("inputTranscription")
                    if (it != null) {
                        val lc = it.optString("languageCode", "")
                        if (lc.isNotBlank()) langs.add(lc)
                        val t = it.optString("text", "")
                        if (t.isNotBlank()) {
                            parts.add(t)
                            gotAny = true
                        }
                    }
                    val turnComplete = sc.optBoolean("turnComplete", false) ||
                        sc.optBoolean("generationComplete", false)
                    if (turnComplete && (gotAny || lastInterim.isNotBlank())) {
                        break
                    }
                }

                runCatching { sock.ws.close(1000, "done") }
                val txt = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").trim()
                    .ifEmpty { lastInterim.trim() }
                if (txt.isEmpty() && attempt == 0 && durSec >= 0.35) {
                    continue
                }
                val ms = (System.nanoTime() - t0) / 1_000_000.0
                runCatching { Log.i("PhonexaLatency", "transcribe_ms=${ms.toLong()} len=${txt.length}") }
                return LiveTranscriptionResult(
                    text = txt,
                    languageCode = langs.lastOrNull().orEmpty(),
                    elapsedMs = ms,
                    ok = true,
                )
            } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
                runCatching { sock?.ws?.cancel() }
                if (attempt == 0) delay(350)
            }
        }
        return LiveTranscriptionResult("", "", 0.0, false, lastError)
    }

    fun closePrewarmed() {
        val p = prewarmedSocket
        prewarmedSocket = null
        runCatching { p?.ws?.cancel() }
    }

    fun prewarm(apiKey: String, customVocabulary: List<String> = emptyList()) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return
        val sig = buildSignature(clean, customVocabulary)
        val existing = prewarmedSocket
        if (existing != null &&
            !existing.failed.isCompleted &&
            !existing.closed.isCompleted &&
            existing.cacheSignature == sig
        ) {
            return
        }
        prewarmedSocket = null
        runCatching { existing?.ws?.cancel() }
        prewarmedSocket = connectNew(clean, customVocabulary)
    }

    private fun takeOrConnect(apiKey: String, customVocabulary: List<String>): PrewarmedSocket {
        val sig = buildSignature(apiKey, customVocabulary)
        val existing = prewarmedSocket
        prewarmedSocket = null
        return if (existing != null &&
            !existing.failed.isCompleted &&
            !existing.closed.isCompleted &&
            existing.cacheSignature == sig
        ) {
            existing
        } else {
            runCatching { existing?.ws?.cancel() }
            connectNew(apiKey, customVocabulary)
        }
    }

    private fun connectNew(apiKey: String, customVocabulary: List<String>): PrewarmedSocket {
        val queue = LinkedBlockingQueue<String>()
        val setupReady = CompletableDeferred<Boolean>()
        val failed = CompletableDeferred<String>()
        val closed = CompletableDeferred<Boolean>()
        val signature = buildSignature(apiKey, customVocabulary)
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage." +
            "v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        val req = Request.Builder().url(url).build()

        lateinit var sockRef: PrewarmedSocket
        val ws = httpClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val vocabArr = JSONArray()
                    customVocabulary.take(500).forEach { vocabArr.put(it) }
                    val setup = JSONObject().put(
                        "setup",
                        JSONObject()
                            .put("model", "models/gemini-3.5-transcribe-live")
                            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT")))
                            .put(
                                "inputAudioTranscription",
                                JSONObject()
                                    .put("languageCodes", JSONArray())
                                    .put("customVocabulary", vocabArr),
                            ),
                    )
                    webSocket.send(setup.toString())
                }

                private fun handleRawMessage(raw: String) {
                    if (!setupReady.isCompleted) {
                        val hasComplete = runCatching { JSONObject(raw).has("setupComplete") }.getOrDefault(false)
                        if (hasComplete) {
                            setupReady.complete(true)
                            return
                        }
                    }
                    queue.offer(raw)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleRawMessage(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleRawMessage(bytes.utf8())
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val msg = t.message ?: "WS failure"
                    sockRef.failureReason = msg
                    failed.complete(msg)
                    closed.complete(true)
                    if (!setupReady.isCompleted) setupReady.complete(false)
                    queue.offer(SOCKET_CLOSED_SENTINEL)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(true)
                    if (!setupReady.isCompleted) setupReady.complete(false)
                    queue.offer(SOCKET_CLOSED_SENTINEL)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(true)
                    if (!setupReady.isCompleted) setupReady.complete(false)
                    queue.offer(SOCKET_CLOSED_SENTINEL)
                }
            },
        )
        sockRef = PrewarmedSocket(ws, queue, setupReady, failed, closed, signature)
        return sockRef
    }
}
