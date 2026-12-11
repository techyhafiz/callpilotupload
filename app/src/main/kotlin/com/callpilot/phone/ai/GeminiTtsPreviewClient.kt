package com.callpilot.phone.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class VoicePreviewState(
    val activeVoiceId: String? = null,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val statusMessage: String? = null,
)

internal data class DecodedPcmAudio(
    val sampleRate: Int,
    val channels: Int,
    val pcm: ByteArray,
)

/**
 * Plays authentic Gemini neural voices (`gemini-3.8-flash-tts`, `gemini-3.8-flash-lite-tts`,
 * and `models/gemini-3.8-live` matching live in-call audio) for in-app voice auditions.
 *
 * Uses strict atomic generation tokens and synchronized hardware/network teardown so rapid taps,
 * Stop clicks, or sheet dismissals never play two voices simultaneously or replay stale requests.
 */
object GeminiTtsPreviewClient {
    private const val TAG = "GeminiTtsPreview"
    private const val LIVE_WS_MODEL = "models/gemini-3.8-live"
    private const val LIVE_WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    private const val TTS_INTERACTIONS_MODEL = "gemini-3.8-flash-tts"

    private data class PendingFallback(
        val gen: Long,
        val text: String,
        val locale: Locale,
    )

    private sealed class GeminiFetchOutcome {
        data class Audio(val decoded: DecodedPcmAudio, val sourceLabel: String) : GeminiFetchOutcome()
        data class Failed(val userMessage: String) : GeminiFetchOutcome()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _previewState = MutableStateFlow(VoicePreviewState())
    val previewState: StateFlow<VoicePreviewState> = _previewState.asStateFlow()

    private val generationSeq = AtomicLong(0L)
    private val playbackLock = Any()
    private val ttsLock = Any()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var activeCall: Call? = null

    @Volatile
    private var activeWs: WebSocket? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var fallbackTts: TextToSpeech? = null

    @Volatile
    private var fallbackTtsReady: Boolean = false

    @Volatile
    private var pendingFallback: PendingFallback? = null

    @Volatile
    private var skipInteractionsRest: Boolean = false

    @Volatile
    private var skipGenerateContentTtsRest: Boolean = false

    fun stop() {
        generationSeq.incrementAndGet()
        teardownActivePlaybackAndNetwork()
        _previewState.value = VoicePreviewState()
    }

    internal fun currentGenerationForTest(): Long = generationSeq.get()

    internal fun bumpGenerationForTest(): Long {
        val next = generationSeq.incrementAndGet()
        teardownActivePlaybackAndNetwork()
        _previewState.value = VoicePreviewState()
        return next
    }

    private fun teardownActivePlaybackAndNetwork() {
        runCatching { activeJob?.cancel() }
        activeJob = null
        runCatching { activeCall?.cancel() }
        activeCall = null
        runCatching { activeWs?.cancel() }
        activeWs = null
        synchronized(playbackLock) {
            activeTrack?.let { track ->
                runCatching { track.pause() }
                runCatching { track.flush() }
                runCatching { track.stop() }
                runCatching { track.release() }
            }
            activeTrack = null
        }
        synchronized(ttsLock) {
            pendingFallback = null
            runCatching { fallbackTts?.stop() }
        }
    }

    fun speakPreview(
        context: Context,
        text: String,
        voiceName: String,
        fallbackLocale: Locale = Locale.UK,
        onStatus: (String) -> Unit = {},
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return

        val appCtx = context.applicationContext
        val settings = AiSettingsStore.ensureLoaded(appCtx)
        val resolvedVoice = AiSettingsStore.voiceOptionFor(voiceName).id

        val gen = generationSeq.incrementAndGet()
        teardownActivePlaybackAndNetwork()

        val loadingMsg = "Loading $resolvedVoice voice..."
        _previewState.value = VoicePreviewState(
            activeVoiceId = resolvedVoice,
            isLoading = true,
            isPlaying = false,
            statusMessage = loadingMsg,
        )
        onStatus(loadingMsg)

        activeJob = scope.launch {
            try {
                if (gen != generationSeq.get()) return@launch

                if (settings.geminiApiKey.isBlank()) {
                    val noKeyMsg = "Add Gemini API key to preview voices (playing device voice)"
                    _previewState.value = VoicePreviewState(
                        activeVoiceId = resolvedVoice,
                        isLoading = false,
                        isPlaying = true,
                        statusMessage = noKeyMsg,
                    )
                    onStatus(noKeyMsg)
                    speakLocalFallback(appCtx, cleanText, fallbackLocale, gen)
                    return@launch
                }

                when (val outcome = fetchGeminiTtsAudio(settings.geminiApiKey.trim(), cleanText, resolvedVoice, gen)) {
                    is GeminiFetchOutcome.Audio -> {
                        if (gen != generationSeq.get()) return@launch
                        val playMsg = "Playing Gemini $resolvedVoice voice..."
                        _previewState.value = VoicePreviewState(
                            activeVoiceId = resolvedVoice,
                            isLoading = false,
                            isPlaying = true,
                            statusMessage = playMsg,
                        )
                        onStatus(playMsg)

                        val played = playDecodedPcm(outcome.decoded, gen)
                        if (gen == generationSeq.get()) {
                            _previewState.value = if (played) {
                                VoicePreviewState()
                            } else {
                                VoicePreviewState(
                                    activeVoiceId = resolvedVoice,
                                    isLoading = false,
                                    isPlaying = false,
                                    statusMessage = "Audio playback unavailable on this device",
                                )
                            }
                        }
                    }

                    is GeminiFetchOutcome.Failed -> {
                        if (gen != generationSeq.get()) return@launch
                        _previewState.value = VoicePreviewState(
                            activeVoiceId = resolvedVoice,
                            isLoading = false,
                            isPlaying = false,
                            statusMessage = outcome.userMessage,
                        )
                        onStatus(outcome.userMessage)
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                runCatching { Log.w(TAG, "speakPreview failed: ${t.message}") }
                if (gen == generationSeq.get()) {
                    val msg = "Could not load $resolvedVoice sample — check network"
                    _previewState.value = VoicePreviewState(
                        activeVoiceId = resolvedVoice,
                        isLoading = false,
                        isPlaying = false,
                        statusMessage = msg,
                    )
                    onStatus(msg)
                }
            }
        }
    }

    private suspend fun fetchGeminiTtsAudio(
        apiKey: String,
        text: String,
        voiceName: String,
        gen: Long,
    ): GeminiFetchOutcome {
        var lastErrorMsg = "Could not load $voiceName sample — check Gemini key or internet"

        // 1. Live WebSocket (`models/gemini-3.8-live`) guarantees exact voice match with live calls
        // and distinct voice timbre for every catalog voice (`Charon`, `Fenrir`, `Kore`, etc.).
        if (gen != generationSeq.get()) return GeminiFetchOutcome.Failed("Cancelled")
        val liveResult = fetchViaLiveWebSocket(apiKey, text, voiceName, gen)
        if (liveResult.audio != null) {
            return GeminiFetchOutcome.Audio(liveResult.audio, "live-ws")
        }
        if (liveResult.errorMessage != null) {
            lastErrorMsg = liveResult.errorMessage
        }

        // 2. Fallback to dedicated unary Gemini TTS over v1beta/interactions if REST is supported.
        if (gen != generationSeq.get()) return GeminiFetchOutcome.Failed("Cancelled")
        if (!skipInteractionsRest) {
            val interResult = fetchViaInteractions(apiKey, text, voiceName, gen)
            if (interResult.audio != null) {
                return GeminiFetchOutcome.Audio(interResult.audio, "interactions-tts")
            }
            if (interResult.unsupportedSchemaOrModel) {
                skipInteractionsRest = true
            }
            if (interResult.errorMessage != null) {
                lastErrorMsg = interResult.errorMessage
            }
        }

        // 3. Fallback to unary generateContent TTS endpoints with explicit ?key=.
        if (gen != generationSeq.get()) return GeminiFetchOutcome.Failed("Cancelled")
        if (!skipGenerateContentTtsRest) {
            val models = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts", "gemini-2.5-flash-preview-tts")
            var allUnsupported = true
            for (model in models) {
                if (gen != generationSeq.get()) return GeminiFetchOutcome.Failed("Cancelled")
                val gcResult = fetchViaGenerateContent(apiKey, model, text, voiceName, gen)
                if (gcResult.audio != null) {
                    return GeminiFetchOutcome.Audio(gcResult.audio, model)
                }
                if (!gcResult.unsupportedSchemaOrModel) {
                    allUnsupported = false
                }
                if (gcResult.errorMessage != null) {
                    lastErrorMsg = gcResult.errorMessage
                }
            }
            if (allUnsupported) {
                skipGenerateContentTtsRest = true
            }
        }

        return GeminiFetchOutcome.Failed(lastErrorMsg)
    }

    private data class EndpointAttemptResult(
        val audio: DecodedPcmAudio? = null,
        val errorMessage: String? = null,
        val unsupportedSchemaOrModel: Boolean = false,
    )

    private suspend fun fetchViaLiveWebSocket(
        apiKey: String,
        sampleText: String,
        voiceName: String,
        gen: Long,
    ): EndpointAttemptResult {
        if (gen != generationSeq.get()) return EndpointAttemptResult()

        val setupDone = CompletableDeferred<Boolean>()
        val audioDone = CompletableDeferred<DecodedPcmAudio?>()
        val pcmBuffer = ByteArrayOutputStream()
        val chunkLock = Any()
        val finished = AtomicBoolean(false)
        var failureReason: String? = null

        val setupFrame = JSONObject().put(
            "setup",
            JSONObject()
                .put("model", LIVE_WS_MODEL)
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseModalities", JSONArray().put("AUDIO"))
                        .put(
                            "speechConfig",
                            JSONObject().put(
                                "voiceConfig",
                                JSONObject().put(
                                    "prebuiltVoiceConfig",
                                    JSONObject().put("voiceName", voiceName),
                                ),
                            ),
                        ),
                )
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "You are a pure text-to-speech synthesizer. Read ONLY the exact text inside <read_aloud> tags word for word once, cleanly and naturally in its original language (English or Hinglish). Never reply conversationally, never greet back, never paraphrase, and never repeat.",
                            ),
                        ),
                    ),
                ),
        ).toString()

        val promptFrame = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", "<read_aloud>$sampleText</read_aloud>"))),
                    ),
                )
                .put("turnComplete", true),
        ).toString()

        val req = Request.Builder()
            .url("$LIVE_WS_ENDPOINT?key=$apiKey")
            .build()

        var wsRef: WebSocket? = null
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != generationSeq.get() || finished.get()) {
                    webSocket.cancel()
                    return
                }
                webSocket.send(setupFrame)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleLiveMessage(webSocket, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                handleLiveMessage(webSocket, bytes.utf8())
            }

            private fun handleLiveMessage(webSocket: WebSocket, raw: String) {
                if (gen != generationSeq.get() || finished.get()) {
                    if (!setupDone.isCompleted) setupDone.complete(false)
                    if (!audioDone.isCompleted) audioDone.complete(null)
                    webSocket.close(1000, "cancelled")
                    return
                }
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
                if (obj.has("setupComplete")) {
                    if (!setupDone.isCompleted) setupDone.complete(true)
                    webSocket.send(promptFrame)
                    return
                }

                obj.optJSONObject("error")?.let { err ->
                    failureReason = err.optString("message", "").takeIf { it.isNotBlank() }
                        ?: "Gemini Live rejected voice request"
                    finished.set(true)
                    if (!setupDone.isCompleted) setupDone.complete(false)
                    if (!audioDone.isCompleted) audioDone.complete(null)
                    webSocket.close(1000, "error")
                    return
                }

                val sc = obj.optJSONObject("serverContent") ?: return
                val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                        val mime = inline.optString("mimeType", "")
                        if (!mime.startsWith("audio/") && mime.isNotBlank()) continue
                        val b64 = inline.optString("data", "")
                        if (b64.isNotEmpty()) {
                            val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                            if (decoded != null && decoded.isNotEmpty()) {
                                val normalized = decodeWavOrRawPcmDetailed(decoded)
                                synchronized(chunkLock) {
                                    if (!finished.get()) {
                                        pcmBuffer.write(normalized.pcm)
                                    }
                                }
                            }
                        }
                    }
                }

                if (sc.optBoolean("turnComplete", false)) {
                    if (finished.compareAndSet(false, true)) {
                        val allPcm = synchronized(chunkLock) { pcmBuffer.toByteArray() }
                        val alignedLen = allPcm.size and 1.inv()
                        val audio = if (alignedLen > 0) {
                            DecodedPcmAudio(24000, 1, allPcm.copyOf(alignedLen))
                        } else {
                            null
                        }
                        if (!setupDone.isCompleted) setupDone.complete(true)
                        if (!audioDone.isCompleted) audioDone.complete(audio)
                        webSocket.close(1000, "done")
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code
                failureReason = when (code) {
                    401, 403 -> "Invalid Gemini API key (HTTP $code)"
                    else -> t.message?.take(80) ?: "Gemini voice connection failed"
                }
                if (!setupDone.isCompleted) setupDone.complete(false)
                val partial = synchronized(chunkLock) { pcmBuffer.toByteArray() }
                if (!audioDone.isCompleted) {
                    audioDone.complete(
                        if (partial.size >= 4800) DecodedPcmAudio(24000, 1, partial.copyOf(partial.size and 1.inv())) else null,
                    )
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!setupDone.isCompleted) setupDone.complete(false)
                if (!audioDone.isCompleted) {
                    val partial = synchronized(chunkLock) { pcmBuffer.toByteArray() }
                    audioDone.complete(
                        if (partial.size >= 2400) DecodedPcmAudio(24000, 1, partial.copyOf(partial.size and 1.inv())) else null,
                    )
                }
            }
        }

        wsRef = AiHttpClients.liveWebSocketClient.newWebSocket(req, listener)
        activeWs = wsRef

        val audio = try {
            withTimeoutOrNull(10_000L) {
                val ready = setupDone.await()
                if (!ready || gen != generationSeq.get()) null else audioDone.await()
            }
        } finally {
            runCatching { wsRef.close(1000, "finished") }
            if (activeWs === wsRef) activeWs = null
        }

        return EndpointAttemptResult(
            audio = audio,
            errorMessage = failureReason,
        )
    }

    private fun fetchViaInteractions(
        apiKey: String,
        text: String,
        voiceName: String,
        gen: Long,
    ): EndpointAttemptResult {
        if (gen != generationSeq.get()) return EndpointAttemptResult()
        val bodyJson = JSONObject()
            .put("model", TTS_INTERACTIONS_MODEL)
            .put(
                "input",
                JSONArray().put(
                    JSONObject()
                        .put("type", "text")
                        .put("text", text)
                        .put(
                            "annotations",
                            JSONArray().put(
                                JSONObject()
                                    .put("type", "speech_metadata")
                                    .put("style", "Clear, warm, natural"),
                            ),
                        ),
                ),
            )
            .put("response_modalities", JSONArray().put("audio"))
            .put(
                "response_format",
                JSONObject()
                    .put("type", "audio")
                    .put("mime_type", "audio/l16"),
            )
            .put(
                "generation_config",
                JSONObject().put(
                    "speech_config",
                    JSONArray().put(
                        JSONObject().put("voice", voiceName),
                    ),
                ),
            )
            .toString()

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/interactions?key=$apiKey")
            .addHeader("x-goog-api-key", apiKey)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val call = AiHttpClients.restApiClient.newCall(req)
        activeCall = call
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    return EndpointAttemptResult(
                        errorMessage = if (resp.code in 401..403) "Invalid Gemini API key (HTTP ${resp.code})" else "TTS HTTP ${resp.code}",
                        unsupportedSchemaOrModel = resp.code in listOf(400, 404),
                    )
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val chunks = mutableListOf<ByteArray>()

                val steps = root.optJSONArray("steps")
                if (steps != null) {
                    for (i in 0 until steps.length()) {
                        val content = steps.optJSONObject(i)?.optJSONArray("content") ?: continue
                        for (k in 0 until content.length()) {
                            val part = content.optJSONObject(k) ?: continue
                            if (part.optString("type") == "audio") {
                                val d = part.optString("data", "")
                                if (d.isNotEmpty()) {
                                    runCatching { Base64.decode(d, Base64.DEFAULT) }.getOrNull()?.let { chunks += it }
                                }
                            }
                        }
                    }
                }

                if (chunks.isEmpty()) {
                    val outputs = root.optJSONArray("outputs")
                    if (outputs != null) {
                        for (i in 0 until outputs.length()) {
                            val part = outputs.optJSONObject(i) ?: continue
                            if (part.optString("type") == "audio") {
                                val d = part.optString("data", "")
                                if (d.isNotEmpty()) {
                                    runCatching { Base64.decode(d, Base64.DEFAULT) }.getOrNull()?.let { chunks += it }
                                }
                            }
                        }
                    }
                }

                val merged = mergeEncodedAudioChunks(chunks)
                EndpointAttemptResult(audio = merged)
            }
        } catch (t: Throwable) {
            EndpointAttemptResult(errorMessage = t.message?.take(80))
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    private fun fetchViaGenerateContent(
        apiKey: String,
        model: String,
        text: String,
        voiceName: String,
        gen: Long,
    ): EndpointAttemptResult {
        if (gen != generationSeq.get()) return EndpointAttemptResult()
        val bodyJson = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", text)),
                    ),
                ),
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", voiceName),
                            ),
                        ),
                    ),
            )
            .toString()

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
            .addHeader("x-goog-api-key", apiKey)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val call = AiHttpClients.restApiClient.newCall(req)
        activeCall = call
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    return EndpointAttemptResult(
                        errorMessage = if (resp.code in 401..403) "Invalid Gemini API key (HTTP ${resp.code})" else "TTS HTTP ${resp.code}",
                        unsupportedSchemaOrModel = resp.code in listOf(400, 404),
                    )
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val parts = root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?: return EndpointAttemptResult()
                val chunks = mutableListOf<ByteArray>()
                for (i in 0 until parts.length()) {
                    val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val data = inline.optString("data", "")
                    if (data.isNotEmpty()) {
                        runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull()?.let { chunks += it }
                    }
                }
                EndpointAttemptResult(audio = mergeEncodedAudioChunks(chunks))
            }
        } catch (t: Throwable) {
            EndpointAttemptResult(errorMessage = t.message?.take(80))
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    internal fun mergeEncodedAudioChunks(chunks: List<ByteArray>): DecodedPcmAudio? {
        if (chunks.isEmpty()) return null
        val out = ByteArrayOutputStream()
        var sampleRate = 24000
        var channels = 1
        var first = true
        for (chunk in chunks) {
            if (chunk.isEmpty()) continue
            val decoded = decodeWavOrRawPcmDetailed(chunk)
            if (first) {
                sampleRate = decoded.sampleRate
                channels = decoded.channels
                first = false
            }
            if (decoded.pcm.isNotEmpty()) {
                out.write(decoded.pcm)
            }
        }
        val frameAlign = channels * 2
        val rawPcm = out.toByteArray()
        val alignedLen = (rawPcm.size / frameAlign) * frameAlign
        if (alignedLen <= 0) return null
        return DecodedPcmAudio(sampleRate, channels, rawPcm.copyOf(alignedLen))
    }

    private fun playDecodedPcm(decoded: DecodedPcmAudio, gen: Long): Boolean {
        val sampleRate = decoded.sampleRate.coerceIn(8000, 48000)
        val channels = decoded.channels.coerceIn(1, 2)
        val pcm = decoded.pcm
        if (pcm.isEmpty() || gen != generationSeq.get()) return false

        val channelMask = if (channels == 2) {
            AudioFormat.CHANNEL_OUT_STEREO
        } else {
            AudioFormat.CHANNEL_OUT_MONO
        }
        val frameBytes = channels * 2

        return try {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(frameBytes * 2048)

            val track = synchronized(playbackLock) {
                if (gen != generationSeq.get()) return false
                val created = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelMask)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                if (created.state != AudioTrack.STATE_INITIALIZED) {
                    runCatching { created.release() }
                    return false
                }
                created.play()
                activeTrack = created
                created
            }

            var offset = 0
            while (offset < pcm.size && gen == generationSeq.get()) {
                val chunkSize = minOf(4096, pcm.size - offset)
                val written = track.write(pcm, offset, chunkSize, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }

            if (gen == generationSeq.get()) {
                // Allow the small hardware buffer tail to finish playing cleanly without cutting off last syllable.
                val bufferTailMs = ((minBuf.toLong() * 1000L) / (sampleRate.toLong() * frameBytes)).coerceIn(80L, 450L)
                var slept = 0L
                while (slept < bufferTailMs && gen == generationSeq.get()) {
                    val step = minOf(40L, bufferTailMs - slept)
                    Thread.sleep(step)
                    slept += step
                }
            }

            synchronized(playbackLock) {
                if (activeTrack === track) {
                    runCatching {
                        if (gen != generationSeq.get()) {
                            track.pause()
                            track.flush()
                        }
                        track.stop()
                    }
                    runCatching { track.release() }
                    activeTrack = null
                } else {
                    runCatching { track.pause(); track.flush(); track.stop(); track.release() }
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    internal fun decodeWavOrRawPcm24k(raw: ByteArray): Pair<Int, ByteArray> {
        val detailed = decodeWavOrRawPcmDetailed(raw)
        return detailed.sampleRate to detailed.pcm
    }

    internal fun decodeWavOrRawPcmDetailed(raw: ByteArray): DecodedPcmAudio {
        if (raw.size >= 44 &&
            raw[0] == 'R'.code.toByte() &&
            raw[1] == 'I'.code.toByte() &&
            raw[2] == 'F'.code.toByte() &&
            raw[3] == 'F'.code.toByte() &&
            raw[8] == 'W'.code.toByte() &&
            raw[9] == 'A'.code.toByte() &&
            raw[10] == 'V'.code.toByte() &&
            raw[11] == 'E'.code.toByte()
        ) {
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            var sampleRate = 24000
            var channels = 1
            var pos = 12
            while (pos + 8 <= raw.size) {
                val id = String(raw, pos, 4)
                val rawSize = bb.getInt(pos + 4)
                val body = pos + 8
                val unsignedSize = rawSize.toLong() and 0xFFFF_FFFFL

                if (id == "fmt " && unsignedSize >= 16 && body + 16 <= raw.size) {
                    channels = bb.getShort(body + 2).toInt().coerceIn(1, 2)
                    sampleRate = bb.getInt(body + 4).takeIf { it in 8000..48000 } ?: 24000
                } else if (id == "data") {
                    val dataLen = if (unsignedSize == 0xFFFF_FFFFL || unsignedSize == 0L) {
                        (raw.size - body).coerceAtLeast(0)
                    } else {
                        minOf(unsignedSize, (raw.size - body).toLong()).toInt().coerceAtLeast(0)
                    }
                    val frameBytes = channels * 2
                    val aligned = (dataLen / frameBytes) * frameBytes
                    return DecodedPcmAudio(sampleRate, channels, raw.copyOfRange(body, body + aligned))
                }

                if (unsignedSize >= (raw.size - body).toLong() || unsignedSize == 0xFFFF_FFFFL) {
                    break
                }
                val chunkBytes = unsignedSize.toInt()
                val pad = chunkBytes and 1
                pos = body + chunkBytes + pad
            }
            val frameBytes = channels * 2
            val start = minOf(44, raw.size)
            val aligned = ((raw.size - start) / frameBytes) * frameBytes
            return DecodedPcmAudio(sampleRate, channels, raw.copyOfRange(start, start + aligned))
        }
        val aligned = raw.size and 1.inv()
        return DecodedPcmAudio(24000, 1, raw.copyOf(aligned))
    }

    private fun speakLocalFallback(
        context: Context,
        text: String,
        locale: Locale,
        gen: Long,
    ) {
        if (gen != generationSeq.get()) return
        synchronized(ttsLock) {
            if (gen != generationSeq.get()) return
            val existing = fallbackTts
            if (existing != null && fallbackTtsReady) {
                runCatching {
                    existing.language = locale
                    existing.speak(text.take(220), TextToSpeech.QUEUE_FLUSH, null, "gemini_preview_$gen")
                }
                return
            }
            pendingFallback = PendingFallback(gen = gen, text = text, locale = locale)
            if (existing != null) {
                // Engine already initializing; OnInitListener will read latest pendingFallback if still active.
                return
            }
            var created: TextToSpeech? = null
            created = TextToSpeech(context) { status ->
                synchronized(ttsLock) {
                    fallbackTtsReady = status == TextToSpeech.SUCCESS
                    val pending = pendingFallback
                    pendingFallback = null
                    val ttsInstance = created
                    if (status == TextToSpeech.SUCCESS &&
                        ttsInstance != null &&
                        pending != null &&
                        pending.gen == generationSeq.get()
                    ) {
                        runCatching {
                            ttsInstance.language = pending.locale
                            ttsInstance.speak(
                                pending.text.take(220),
                                TextToSpeech.QUEUE_FLUSH,
                                null,
                                "gemini_preview_${pending.gen}",
                            )
                        }
                    }
                }
            }
            fallbackTts = created
        }
    }
}
