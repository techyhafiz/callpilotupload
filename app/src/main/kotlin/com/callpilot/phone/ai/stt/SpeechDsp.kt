package com.callpilot.phone.ai.stt

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin telephony speech cleanup matching `ultra_dsp()` (ultra_stt_v3.py)
 * and `restore_presence()` (ultra_stt_v6.py) for 16 kHz mono 16-bit LE PCM.
 */
object SpeechDsp {
    const val SAMPLE_RATE = 16_000
    private const val FRAME_SAMPLES = 320 // 20 ms
    private const val N_FFT = 512
    private const val HOP = 128 // 75% overlap (noverlap = 384)
    private const val HALF_BINS = (N_FFT / 2) + 1 // 257

    data class DspResult(
        val pcm: ByteArray,
        val snrDb: Double,
        val voicedSec: Double,
        val elapsedMs: Double,
    )

    // Precomputed 4th-order Butterworth 100 Hz HPF @ 16 kHz as 2 cascaded SOS biquads.
    // Computed cleanly once at startup using exact bilinear transform poles.
    private val HPF100_SOS: Array<DoubleArray> = computeButterworthHpf4Sos(100.0, SAMPLE_RATE.toDouble())
    private val PRESENCE_SHELF_SOS: DoubleArray = computeHighShelfBiquad(1900.0, 9.0, 0.707, SAMPLE_RATE.toDouble())

    private val HANN_WINDOW = DoubleArray(N_FFT) { n ->
        0.5 * (1.0 - cos((2.0 * PI * n) / N_FFT))
    }

    private val COS_TABLE = DoubleArray(N_FFT / 2) { k -> cos(2.0 * PI * k / N_FFT) }
    private val SIN_TABLE = DoubleArray(N_FFT / 2) { k -> sin(2.0 * PI * k / N_FFT) }

    fun ultraDsp(
        rawPcm: ByteArray,
        wienerFloor: Double = 0.18,
        snrThresh: Double = 11.5,
    ): DspResult {
        val t0 = System.nanoTime()
        if (rawPcm.size < 2) {
            return DspResult(rawPcm, 20.0, 0.0, 0.0)
        }
        var x = sosFilt(HPF100_SOS, pcmToDoubles(rawPcm))
        val nFrames = x.size / FRAME_SAMPLES
        if (nFrames <= 0) {
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            return DspResult(rawPcm, 20.0, 0.0, ms)
        }

        val frameRms = computeFrameRms(x, nFrames)
        var p85 = percentile(frameRms, 85.0)
        val p15 = percentile(frameRms, 15.0)
        val snrDb = 20.0 * log10(max(1.0, p85) / max(1.0, p15))
        val voicedThreshold = max(p15 * 2.2, 180.0)
        val voicedSec = frameRms.count { it > voicedThreshold } * 0.020

        if (snrThresh > 0.0 && snrDb < snrThresh && x.size >= 1024) {
            x = stftWiener(x, wienerFloor)
            val cleanedRms = computeFrameRms(x, nFrames)
            p85 = percentile(cleanedRms, 85.0)
        }

        if (p85 > 30.0) {
            val gain = min(4.0, max(0.3, 5000.0 / p85))
            for (i in x.indices) {
                x[i] *= gain
            }
        }

        for (i in x.indices) {
            x[i] = 30000.0 * tanh(x[i] / 30000.0)
        }

        val out = doublesToPcm(x, clampAbs = 32767.0)
        val elapsedMs = ((System.nanoTime() - t0) / 10_000.0).roundToInt() / 100.0
        return DspResult(
            pcm = out,
            snrDb = (snrDb * 100.0).roundToInt() / 100.0,
            voicedSec = (voicedSec * 1000.0).roundToInt() / 1000.0,
            elapsedMs = elapsedMs,
        )
    }

    /**
     * Bounded +9 dB @ 1.9 kHz high-shelf lift when Welch 3–6 kHz / 0.4–1.8 kHz energy ratio
     * indicates muffled narrowband SIM speech. Leaves broadband speech untouched.
     */
    fun restorePresence(pcm: ByteArray): ByteArray {
        val x = pcmToDoubles(pcm)
        if (x.size < N_FFT || x.all { it == 0.0 }) return pcm

        val power = welchPower512(x)
        var lowBand = 0.0
        var highBand = 0.0
        val binHz = SAMPLE_RATE.toDouble() / N_FFT
        for (k in 0 until HALF_BINS) {
            val freq = k * binHz
            if (freq in 400.0..1800.0) lowBand += power[k]
            if (freq in 3000.0..6000.0) highBand += power[k]
        }
        val ratio = highBand / max(1.0, lowBand)
        val wet = ((-log10(max(1e-8, ratio)) - 1.4) / 1.5).coerceIn(0.0, 1.0)
        if (wet <= 0.01) return pcm

        val shelved = biquadFilter(PRESENCE_SHELF_SOS, x)
        var maxAbs = 1.0
        val out = DoubleArray(x.size)
        for (i in x.indices) {
            val v = x[i] + wet * (shelved[i] - x[i])
            out[i] = v
            val av = abs(v)
            if (av > maxAbs) maxAbs = av
        }
        val scale = min(1.0, 31500.0 / maxAbs)
        if (scale < 1.0) {
            for (i in out.indices) out[i] *= scale
        }
        return doublesToPcm(out, clampAbs = 32767.0)
    }

    private fun stftWiener(x: DoubleArray, wienerFloor: Double): DoubleArray {
        val n = x.size
        val numFrames = max(1, ((n - N_FFT) / HOP) + 1)
        val mag = Array(numFrames) { DoubleArray(HALF_BINS) }
        val reFrames = Array(numFrames) { DoubleArray(N_FFT) }
        val imFrames = Array(numFrames) { DoubleArray(N_FFT) }

        val bufRe = DoubleArray(N_FFT)
        val bufIm = DoubleArray(N_FFT)
        for (t in 0 until numFrames) {
            val off = t * HOP
            for (i in 0 until N_FFT) {
                val sample = if (off + i < n) x[off + i] else 0.0
                bufRe[i] = sample * HANN_WINDOW[i]
                bufIm[i] = 0.0
            }
            fftRadix2(bufRe, bufIm, inverse = false)
            System.arraycopy(bufRe, 0, reFrames[t], 0, N_FFT)
            System.arraycopy(bufIm, 0, imFrames[t], 0, N_FFT)
            for (k in 0 until HALF_BINS) {
                mag[t][k] = hypot(bufRe[k], bufIm[k])
            }
        }

        // Per-bin 20th-percentile noise magnitude across frames
        val nMag = DoubleArray(HALF_BINS)
        val col = DoubleArray(numFrames)
        for (k in 0 until HALF_BINS) {
            for (t in 0 until numFrames) col[t] = mag[t][k]
            nMag[k] = percentile(col, 20.0)
        }

        val gainRaw = Array(numFrames) { t ->
            DoubleArray(HALF_BINS) { k ->
                val noisePow = max(nMag[k] * nMag[k], 1e-6)
                val snrPost = (mag[t][k] * mag[t][k]) / noisePow
                ((snrPost - 1.0) / max(snrPost, 1.0)).coerceIn(wienerFloor, 1.0)
            }
        }

        // 3x3 symmetric box smoothing
        val gainSmooth = Array(numFrames) { DoubleArray(HALF_BINS) }
        for (t in 0 until numFrames) {
            for (k in 0 until HALF_BINS) {
                var sum = 0.0
                for (dt in -1..1) {
                    val tt = mirrorIndex(t + dt, numFrames)
                    for (dk in -1..1) {
                        val kk = mirrorIndex(k + dk, HALF_BINS)
                        sum += gainRaw[tt][kk]
                    }
                }
                gainSmooth[t][k] = sum / 9.0
            }
        }

        val out = DoubleArray(n)
        val norm = DoubleArray(n)
        for (t in 0 until numFrames) {
            val re = reFrames[t]
            val im = imFrames[t]
            for (k in 0 until HALF_BINS) {
                val g = gainSmooth[t][k]
                re[k] *= g
                im[k] *= g
                if (k in 1 until (N_FFT / 2)) {
                    val sym = N_FFT - k
                    re[sym] *= g
                    im[sym] *= g
                }
            }
            fftRadix2(re, im, inverse = true)
            val off = t * HOP
            for (i in 0 until N_FFT) {
                val idx = off + i
                if (idx < n) {
                    val w = HANN_WINDOW[i]
                    out[idx] += re[i] * w
                    norm[idx] += w * w
                }
            }
        }
        for (i in 0 until n) {
            out[i] = if (norm[i] > 1e-6) out[i] / norm[i] else x[i]
        }
        return out
    }

    private fun welchPower512(x: DoubleArray): DoubleArray {
        val step = N_FFT / 2
        val count = max(1, (x.size - N_FFT) / step + 1)
        val acc = DoubleArray(HALF_BINS)
        val re = DoubleArray(N_FFT)
        val im = DoubleArray(N_FFT)
        for (t in 0 until count) {
            val off = t * step
            for (i in 0 until N_FFT) {
                re[i] = if (off + i < x.size) x[off + i] * HANN_WINDOW[i] else 0.0
                im[i] = 0.0
            }
            fftRadix2(re, im, inverse = false)
            for (k in 0 until HALF_BINS) {
                acc[k] += re[k] * re[k] + im[k] * im[k]
            }
        }
        for (k in 0 until HALF_BINS) acc[k] /= count.toDouble()
        return acc
    }

    private fun mirrorIndex(i: Int, size: Int): Int {
        if (size <= 1) return 0
        var v = i
        while (v < 0 || v >= size) {
            v = if (v < 0) -v - 1 else 2 * size - 1 - v
        }
        return v.coerceIn(0, size - 1)
    }

    private fun fftRadix2(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val tableStep = n / len
            var i = 0
            while (i < n) {
                var k = 0
                for (m in 0 until halfLen) {
                    val wr = COS_TABLE[k]
                    val wi = sign * SIN_TABLE[k]
                    val idx1 = i + m
                    val idx2 = idx1 + halfLen
                    val tr = wr * re[idx2] - wi * im[idx2]
                    val ti = wr * im[idx2] + wi * re[idx2]
                    re[idx2] = re[idx1] - tr
                    im[idx2] = im[idx1] - ti
                    re[idx1] += tr
                    im[idx1] += ti
                    k += tableStep
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) {
            val invN = 1.0 / n
            for (i in 0 until n) {
                re[i] *= invN
                im[i] *= invN
            }
        }
    }

    fun pcmToDoubles(pcm: ByteArray): DoubleArray {
        val n = pcm.size / 2
        return DoubleArray(n) { i ->
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt() shl 8
            (lo or hi).toShort().toDouble()
        }
    }

    fun pcmToNormalizedFloats(pcm: ByteArray): FloatArray {
        val n = pcm.size / 2
        return FloatArray(n) { i ->
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt() shl 8
            (lo or hi).toShort().toFloat() / 32768f
        }
    }

    fun doublesToPcm(x: DoubleArray, clampAbs: Double = 32767.0): ByteArray {
        val out = ByteArray(x.size * 2)
        for (i in x.indices) {
            val v = x[i].coerceIn(-clampAbs, clampAbs).roundToInt().toShort().toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun computeFrameRms(x: DoubleArray, nFrames: Int): DoubleArray {
        return DoubleArray(nFrames) { f ->
            val off = f * FRAME_SAMPLES
            var sumSq = 0.0
            for (i in 0 until FRAME_SAMPLES) {
                val s = x[off + i]
                sumSq += s * s
            }
            sqrt(sumSq / FRAME_SAMPLES)
        }
    }

    private fun percentile(values: DoubleArray, p: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.copyOf().also { it.sort() }
        val rank = (p / 100.0) * (sorted.size - 1)
        val lo = rank.toInt().coerceIn(0, sorted.size - 1)
        val hi = min(sorted.size - 1, lo + 1)
        val frac = rank - lo
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac
    }

    private fun sosFilt(sos: Array<DoubleArray>, input: DoubleArray): DoubleArray {
        var cur = input
        for (sec in sos) {
            cur = biquadFilter(sec, cur)
        }
        return cur
    }

    private fun biquadFilter(c: DoubleArray, input: DoubleArray): DoubleArray {
        val b0 = c[0]; val b1 = c[1]; val b2 = c[2]
        val a1 = c[4]; val a2 = c[5]
        val out = DoubleArray(input.size)
        var z1 = 0.0
        var z2 = 0.0
        for (i in input.indices) {
            val x = input[i]
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            out[i] = y
        }
        return out
    }

    private fun computeButterworthHpf4Sos(fc: Double, fs: Double): Array<DoubleArray> {
        val k = kotlin.math.tan(PI * fc / fs)
        val k2 = k * k
        // Poles of 4th-order Butterworth HPF: two 2nd-order sections
        val qs = doubleArrayOf(1.0 / (2.0 * cos(PI / 8.0)), 1.0 / (2.0 * cos(3.0 * PI / 8.0)))
        // Actually q = 1 / (2*cos(theta)) for Butterworth angles pi/8 and 3pi/8 -> damping = cos(theta)
        return Array(2) { idx ->
            val twoDamping = 2.0 * cos(if (idx == 0) PI / 8.0 else 3.0 * PI / 8.0)
            val norm = 1.0 + twoDamping * k + k2
            doubleArrayOf(
                1.0 / norm,
                -2.0 / norm,
                1.0 / norm,
                1.0,
                2.0 * (k2 - 1.0) / norm,
                (1.0 - twoDamping * k + k2) / norm,
            )
        }
    }

    private fun computeHighShelfBiquad(fc: Double, gainDb: Double, q: Double, fs: Double): DoubleArray {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fc / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q)
        val sqrtA = sqrt(a)
        val b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha)
        val b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
        val b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha)
        val a0 = (a + 1.0) - (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha
        val a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
        val a2 = (a + 1.0) - (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha
        return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, 1.0, a1 / a0, a2 / a0)
    }
}
