package com.callpilot.phone.ai.stt

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed class IndicModelState {
    data object NotInstalled : IndicModelState()
    data class Downloading(
        val fileLabel: String,
        val bytesRead: Long,
        val totalBytes: Long,
    ) : IndicModelState()
    data class Ready(val sizeMb: Int) : IndicModelState()
    data class Error(val message: String) : IndicModelState()
}

/**
 * Optional 188 MB Hindi ASR Boost (`NiranjanYadavIN/indicconformer-sherpa-onnx`, NeMo CTC)
 * downloaded on-demand in-app into `filesDir/models/indicconformer-hi` and loaded via `sherpa-onnx` v2.0.3.
 */
object IndicConformerManager {
    private const val MODEL_URL =
        "https://huggingface.co/NiranjanYadavIN/indicconformer-sherpa-onnx/resolve/main/hi/model.int8.onnx"
    private const val TOKENS_URL =
        "https://huggingface.co/NiranjanYadavIN/indicconformer-sherpa-onnx/resolve/main/tokens.txt"
    private const val MODEL_FILENAME = "model.int8.onnx"
    private const val TOKENS_FILENAME = "tokens.txt"
    private const val MIN_MODEL_BYTES = 50L * 1024 * 1024 // Sanity threshold (>50 MB)

    private val _state = MutableStateFlow<IndicModelState>(IndicModelState.NotInstalled)
    val state: StateFlow<IndicModelState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val onnxLock = Any()

    @Volatile
    private var downloadJob: Job? = null

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun modelDir(context: Context): File = File(context.applicationContext.filesDir, "models/indicconformer-hi")

    fun isInstalled(context: Context): Boolean {
        val dir = modelDir(context)
        val model = File(dir, MODEL_FILENAME)
        val tokens = File(dir, TOKENS_FILENAME)
        return model.isFile && model.length() >= MIN_MODEL_BYTES && tokens.isFile && tokens.length() > 0
    }

    fun refreshState(context: Context) {
        if (downloadJob?.isActive == true) return
        _state.value = if (isInstalled(context)) {
            val mb = (File(modelDir(context), MODEL_FILENAME).length() / (1024 * 1024)).toInt()
            IndicModelState.Ready(mb)
        } else {
            IndicModelState.NotInstalled
        }
    }

    fun startDownload(context: Context) {
        val appContext = context.applicationContext
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            val dir = modelDir(appContext).apply { mkdirs() }
            _state.value = IndicModelState.Downloading("Starting...", 0L, -1L)
            try {
                downloadFile(TOKENS_URL, File(dir, TOKENS_FILENAME), "tokens.txt")
                downloadFile(MODEL_URL, File(dir, MODEL_FILENAME), "IndicConformer-HI (188 MB)")
                if (isInstalled(appContext)) {
                    val mb = (File(dir, MODEL_FILENAME).length() / (1024 * 1024)).toInt()
                    _state.value = IndicModelState.Ready(mb)
                } else {
                    _state.value = IndicModelState.Error("Downloaded model file was incomplete")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.value = IndicModelState.Error(t.message ?: "Download failed")
            }
        }
    }

    fun cancelDownload(context: Context) {
        downloadJob?.cancel()
        downloadJob = null
        val dir = modelDir(context)
        runCatching { File(dir, "$MODEL_FILENAME.part").delete() }
        runCatching { File(dir, "$TOKENS_FILENAME.part").delete() }
        refreshState(context)
    }

    fun deleteModel(context: Context) {
        cancelDownload(context)
        synchronized(onnxLock) {
            runCatching { recognizer?.release() }
            recognizer = null
        }
        runCatching { modelDir(context).deleteRecursively() }
        _state.value = IndicModelState.NotInstalled
    }

    fun transcribe(context: Context, pcm16kMono: ByteArray): Pair<String, Long> {
        if (pcm16kMono.size < 4000 || !isInstalled(context)) return "" to 0L
        val t0 = System.nanoTime()
        return try {
            synchronized(onnxLock) {
                val rec = ensureRecognizer(context) ?: return "" to 0L
                val floats = SpeechDsp.pcmToNormalizedFloats(pcm16kMono)
                val stream = rec.createStream()
                try {
                    stream.acceptWaveform(floats, SpeechDsp.SAMPLE_RATE)
                    rec.decode(stream)
                    val raw = rec.getResult(stream).text
                    val cleaned = SttHeuristics.cleanHypV5(raw)
                    val ms = (System.nanoTime() - t0) / 1_000_000L
                    cleaned to ms
                } finally {
                    stream.release()
                }
            }
        } catch (_: Throwable) {
            "" to ((System.nanoTime() - t0) / 1_000_000L)
        }
    }

    fun release() {
        synchronized(onnxLock) {
            runCatching { recognizer?.release() }
            recognizer = null
        }
    }

    private fun ensureRecognizer(context: Context): OfflineRecognizer? {
        recognizer?.let { return it }
        if (!isInstalled(context)) return null
        val dir = modelDir(context)
        val modelConfig = OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(
                model = File(dir, MODEL_FILENAME).absolutePath,
            ),
            tokens = File(dir, TOKENS_FILENAME).absolutePath,
            numThreads = 4,
            debug = false,
            provider = "cpu",
        )
        val config = OfflineRecognizerConfig(
            modelConfig = modelConfig,
            decodingMethod = "greedy_search",
        )
        return OfflineRecognizer(null, config).also { recognizer = it }
    }

    private fun downloadFile(url: String, target: File, label: String) {
        val partFile = File(target.parentFile, "${target.name}.part")
        val request = Request.Builder().url(url).build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} downloading $label")
            }
            val body = resp.body ?: throw IllegalStateException("Empty response for $label")
            val total = body.contentLength()
            _state.value = IndicModelState.Downloading(label, 0L, total)
            var downloaded = 0L
            var lastEmit = 0L
            body.byteStream().use { input ->
                FileOutputStream(partFile).use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120) {
                            _state.value = IndicModelState.Downloading(label, downloaded, total)
                            lastEmit = now
                        }
                    }
                    output.fd.sync()
                }
            }
            if (target.exists()) target.delete()
            if (!partFile.renameTo(target)) {
                throw IllegalStateException("Failed saving $label")
            }
        }
    }
}
