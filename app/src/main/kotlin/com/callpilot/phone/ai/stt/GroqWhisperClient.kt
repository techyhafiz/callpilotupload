package com.callpilot.phone.ai.stt

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * Groq Whisper rescue ear (`whisper-large-v3` primary, `whisper-large-v3-turbo` on 429 cooldown)
 * matching `android_phase1_stt_spec.md` and verified faster/higher Hindi spelling accuracy.
 */
class GroqWhisperClient(
    private val httpClient: OkHttpClient = com.callpilot.phone.ai.AiHttpClients.restApiClient,
) {
    data class GroqResult(
        val text: String,
        val modelUsed: String,
        val elapsedMs: Double,
        val ok: Boolean,
        val error: String? = null,
    )

    @Volatile
    private var primaryBlockedUntilMs = 0L

    @Volatile
    private var turboBlockedUntilMs = 0L

    internal fun selectModelOrder(nowMs: Long, preferTurbo: Boolean): List<String> = buildList {
        if (preferTurbo) {
            if (nowMs >= turboBlockedUntilMs) add("whisper-large-v3-turbo")
            if (nowMs >= primaryBlockedUntilMs) add("whisper-large-v3")
        } else {
            if (nowMs >= primaryBlockedUntilMs) add("whisper-large-v3")
            if (nowMs >= turboBlockedUntilMs) add("whisper-large-v3-turbo")
        }
    }

    fun transcribe(
        pcm16kMono: ByteArray,
        apiKey: String,
        languageHint: String = "",
        customVocabulary: List<String> = emptyList(),
        preferTurbo: Boolean = false,
    ): GroqResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return GroqResult("", "", 0.0, false, "Missing Groq API key")
        if (pcm16kMono.size < 9600) return GroqResult("", "", 0.0, true, null) // < 0.3s @ 16kHz

        val wavBytes = pcm16ToWavBytes(pcm16kMono, SpeechDsp.SAMPLE_RATE)
        val vocabPrompt = customVocabulary
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(40)
            .joinToString(", ")
            .take(450)
        val now = System.currentTimeMillis()
        val order = selectModelOrder(now, preferTurbo)
            .ifEmpty { return GroqResult("", "", 0.0, false, "Groq rate limited") }

        var lastError: String? = null
        for (modelName in order) {
            val bodyBuilder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("model", modelName)
                .addFormDataPart("temperature", "0")
                .addFormDataPart("response_format", "json")
            if (languageHint.isNotBlank()) {
                bodyBuilder.addFormDataPart("language", languageHint.trim())
            }
            if (vocabPrompt.isNotBlank()) {
                bodyBuilder.addFormDataPart("prompt", vocabPrompt)
            }
            bodyBuilder.addFormDataPart(
                "file",
                "audio.wav",
                wavBytes.toRequestBody("audio/wav".toMediaType()),
            )

            val request = Request.Builder()
                .url("https://api.groq.com/openai/v1/audio/transcriptions")
                .header("Authorization", "Bearer $key")
                .header("User-Agent", "PhonexaDialer/1.8")
                .post(bodyBuilder.build())
                .build()

            val t0 = System.nanoTime()
            try {
                httpClient.newCall(request).execute().use { resp ->
                    val rawBody = resp.body?.string().orEmpty()
                    val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                    if (resp.code == 429) {
                        val retrySec = resp.header("Retry-After")?.toLongOrNull()?.coerceIn(5L, 90L) ?: 45L
                        val until = System.currentTimeMillis() + retrySec * 1000L
                        if (modelName == "whisper-large-v3") primaryBlockedUntilMs = until
                        else turboBlockedUntilMs = until
                        lastError = "HTTP 429 on $modelName"
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        lastError = "HTTP ${resp.code}: ${rawBody.take(120)}"
                        return@use
                    }
                    val txt = SttHeuristics.cleanHypV5(
                        runCatching { JSONObject(rawBody).optString("text", "") }.getOrDefault("")
                    )
                    if (SttHeuristics.isBadWhisperV5(txt)) {
                        return GroqResult("", modelName, elapsedMs, true, null)
                    }
                    return GroqResult(txt, modelName, elapsedMs, true, null)
                }
            } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
            }
        }
        return GroqResult("", order.first(), 0.0, false, lastError)
    }

    companion object {
        fun pcm16ToWavBytes(pcmBytes: ByteArray, sampleRate: Int = 16_000): ByteArray {
            val out = ByteArrayOutputStream(44 + pcmBytes.size)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(36 + pcmBytes.size)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM fmt chunk size
                putShort(1) // PCM format
                putShort(1) // mono
                putInt(sampleRate)
                putInt(sampleRate * 2) // byte rate
                putShort(2) // block align
                putShort(16) // bits per sample
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(pcmBytes.size)
            }
            out.write(header.array())
            out.write(pcmBytes)
            return out.toByteArray()
        }
    }
}
