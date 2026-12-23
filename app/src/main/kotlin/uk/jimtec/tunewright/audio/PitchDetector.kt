package uk.jimtec.tunewright.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds the period of a window of audio with the McLeod Pitch Method: a normalised
 * autocorrelation, computed by FFT, whose peaks mark how well the signal repeats at each lag.
 *
 * Because it measures repetition rather than looking for the fundamental itself, it still works
 * on a phone microphone, which barely picks up the fundamental of a low bass string.
 */
class PitchDetector(
    val sampleRate: Int,
    val windowSize: Int = defaultWindow(sampleRate),
    minHz: Double = MIN_HZ,
    maxHz: Double = MAX_HZ,
) {
    private val fftSize = windowSize * 2
    private val cosTable = DoubleArray(fftSize / 2) { cos(2 * PI * it / fftSize) }
    private val sinTable = DoubleArray(fftSize / 2) { sin(2 * PI * it / fftSize) }
    private val re = DoubleArray(fftSize)
    private val im = DoubleArray(fftSize)
    private val spectrumRe = DoubleArray(fftSize)
    private val spectrumIm = DoubleArray(fftSize)
    private val nsdf = DoubleArray(windowSize)
    private val minLag = (sampleRate / maxHz).toInt().coerceAtLeast(2)
    private val maxLag = (sampleRate / minHz).toInt().coerceAtMost(windowSize * 3 / 4)

    /** Peaks of the last analysed window, in order of increasing lag. */
    private val peakLag = DoubleArray(MAX_PEAKS)
    private val peakValue = DoubleArray(MAX_PEAKS)
    private var peakCount = 0

    /** Analyses [window], which must hold [windowSize] samples, and returns the level in RMS. */
    fun analyse(window: FloatArray): Double {
        var energy = 0.0
        for (i in 0 until windowSize) {
            re[i] = window[i].toDouble()
            im[i] = 0.0
            energy += re[i] * re[i]
        }
        re.fill(0.0, windowSize, fftSize)
        im.fill(0.0, windowSize, fftSize)
        peakCount = 0
        if (energy <= 1e-12) return 0.0

        fft(re, im)
        System.arraycopy(re, 0, spectrumRe, 0, fftSize)
        System.arraycopy(im, 0, spectrumIm, 0, fftSize)
        for (i in 0 until fftSize) {
            re[i] = re[i] * re[i] + im[i] * im[i]
            im[i] = 0.0
        }
        fft(re, im) // Forward again: the power spectrum is real and even, so this is the inverse up to scale.

        // m(lag) = sum of x[j]^2 + x[j+lag]^2, updated as samples leave the shrinking overlap.
        val scale = 1.0 / fftSize
        var m = 2 * energy
        nsdf[0] = 1.0
        for (lag in 1..maxLag + 1) {
            val a = window[lag - 1].toDouble()
            val b = window[windowSize - lag].toDouble()
            m -= a * a + b * b
            nsdf[lag] = if (m > 1e-12) 2 * re[lag] * scale / m else 0.0
        }
        findPeaks()
        return sqrt(energy / windowSize)
    }

    /** One highest peak per positive lobe of the NSDF, each refined to a fraction of a sample. */
    private fun findPeaks() {
        var lag = 1
        while (lag <= maxLag && nsdf[lag] > 0) lag++ // Skip the lobe around lag 0.
        while (lag <= maxLag && peakCount < MAX_PEAKS) {
            while (lag <= maxLag && nsdf[lag] <= 0) lag++
            var best = -1
            var bestValue = 0.0
            while (lag <= maxLag && nsdf[lag] > 0) {
                val isPeak = nsdf[lag] >= nsdf[lag - 1] && nsdf[lag] > nsdf[lag + 1]
                if (isPeak && nsdf[lag] > bestValue && lag >= minLag) {
                    best = lag
                    bestValue = nsdf[lag]
                }
                lag++
            }
            if (best > 0) {
                val a = nsdf[best - 1]
                val b = nsdf[best]
                val c = nsdf[best + 1]
                val denominator = a - 2 * b + c
                val shift = if (abs(denominator) > 1e-12) 0.5 * (a - c) / denominator else 0.0
                peakLag[peakCount] = best + shift
                peakValue[peakCount] = b - 0.25 * (a - c) * shift
                peakCount++
            }
        }
    }

    /**
     * The pitch of the last window: the shortest lag that repeats nearly as well as the best one.
     * Taking the best one alone would land on a multiple of the true period.
     */
    fun pitch(): Candidate? {
        if (peakCount == 0) return null
        var highest = 0.0
        for (i in 0 until peakCount) if (peakValue[i] > highest) highest = peakValue[i]
        for (i in 0 until peakCount) {
            if (peakValue[i] >= PEAK_RATIO * highest) return Candidate(sampleRate / peakLag[i], peakValue[i])
        }
        return null
    }

    /** The strongest repetition between [lowHz] and [highHz], for when we know what to expect. */
    fun pitchNear(lowHz: Double, highHz: Double): Candidate? {
        var best: Candidate? = null
        for (i in 0 until peakCount) {
            val hz = sampleRate / peakLag[i]
            if (hz in lowHz..highHz && (best == null || peakValue[i] > best.clarity)) {
                best = Candidate(hz, peakValue[i])
            }
        }
        return best
    }

    /**
     * How much of the sound belongs to a note at [lowHz] and couldn't come from one [multiple] times
     * higher, from 0 to 1. Anything that repeats every period also repeats every two or three, so
     * repetition alone can't tell a high string from a low one. The low one's other harmonics can.
     */
    fun ownShare(lowHz: Double, multiple: Int): Double {
        val spacing = lowHz * fftSize / sampleRate
        var own = 0.0
        var shared = 0.0
        for (harmonic in 1..(multiple * 4).coerceAtMost(MAX_HARMONIC)) {
            val centre = harmonic * spacing
            val spread = (centre * 0.01).coerceIn(1.0, maxOf(1.0, spacing / 4)) // Real overtones run a little sharp.
            val from = (centre - spread).roundToInt().coerceAtLeast(2)
            val to = (centre + spread).roundToInt()
            if (to + 2 > fftSize / 2) break
            val power = (from..to).maxOf(::smoothPower)
            if (harmonic % multiple == 0) shared += power else own += power
        }
        return if (own + shared > 0) own / (own + shared) else 0.0
    }

    /** Power at one bin with a Hann window applied, which stops loud harmonics leaking into the gaps between them. */
    private fun smoothPower(bin: Int): Double {
        // The spectrum is padded to twice the window, so the window's neighbouring bins are two apart.
        val r = 0.5 * spectrumRe[bin] - 0.25 * (spectrumRe[bin - 2] + spectrumRe[bin + 2])
        val i = 0.5 * spectrumIm[bin] - 0.25 * (spectrumIm[bin - 2] + spectrumIm[bin + 2])
        return r * r + i * i
    }

    /**
     * Re-measures a pitch using only its lowest few harmonics. A real string's overtones run
     * progressively sharp, and on low notes heard through a phone they would pull the whole
     * reading sharp by several cents. Dropping the higher ones also removes a lot of noise.
     */
    fun refine(candidate: Candidate): Candidate {
        val binHz = sampleRate.toDouble() / fftSize
        val cutoff = candidate.hz * REFINE_HARMONICS / binHz
        val fade = candidate.hz / binHz
        for (bin in 0 until fftSize) {
            val distance = minOf(bin, fftSize - bin).toDouble()
            val gain = when {
                distance <= cutoff -> 1.0
                distance >= cutoff + fade -> 0.0
                else -> 0.5 + 0.5 * cos(PI * (distance - cutoff) / fade)
            }
            re[bin] = spectrumRe[bin] * gain
            im[bin] = -spectrumIm[bin] * gain // Conjugated, so the forward FFT acts as the inverse.
        }
        fft(re, im) // re now holds the filtered signal, scaled by fftSize. Only the ratios below matter.

        val expected = sampleRate / candidate.hz
        val margin = (expected / 2).toInt() // Skip the edges, where the filter rings.
        val low = (expected * 0.97).toInt().coerceAtLeast(2)
        val high = (expected * 1.03 + 1).toInt().coerceAtMost(windowSize - 2 * margin - 2)
        if (high - low < 2) return candidate
        val values = DoubleArray(high - low + 1) { filteredNsdf(low + it, margin) }
        var best = -1
        for (i in 1 until values.size - 1) {
            val peak = values[i] >= values[i - 1] && values[i] > values[i + 1]
            if (peak && (best < 0 || values[i] > values[best])) best = i
        }
        if (best < 0) return candidate
        val a = values[best - 1]
        val b = values[best]
        val c = values[best + 1]
        val denominator = a - 2 * b + c
        val shift = if (abs(denominator) > 1e-12) 0.5 * (a - c) / denominator else 0.0
        return candidate.copy(hz = sampleRate / (low + best + shift))
    }

    private fun filteredNsdf(lag: Int, margin: Int): Double {
        var cross = 0.0
        var energy = 0.0
        for (j in margin until windowSize - lag - margin) {
            val x = re[j]
            val y = re[j + lag]
            cross += x * y
            energy += x * x + y * y
        }
        return if (energy > 0) 2 * cross / energy else 0.0
    }

    private fun fft(x: DoubleArray, y: DoubleArray) {
        val n = fftSize
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tx = x[i]; x[i] = x[j]; x[j] = tx
                val ty = y[i]; y[i] = y[j]; y[j] = ty
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (a in start until start + half) {
                    val b = a + half
                    val wr = cosTable[k]
                    val wi = -sinTable[k]
                    val tr = x[b] * wr - y[b] * wi
                    val ti = x[b] * wi + y[b] * wr
                    x[b] = x[a] - tr
                    y[b] = y[a] - ti
                    x[a] += tr
                    y[a] += ti
                    k += step
                }
                start += size
            }
            size *= 2
        }
    }

    data class Candidate(val hz: Double, val clarity: Double)

    companion object {
        const val MIN_HZ = 25.0 // Below A0 on a 5-string bass in drop A.
        const val MAX_HZ = 1400.0
        private const val PEAK_RATIO = 0.9
        private const val MAX_PEAKS = 96
        private const val MAX_HARMONIC = 32
        private const val REFINE_HARMONICS = 5.0

        /** About 170 ms: at least four periods of the lowest note, without feeling sluggish. */
        fun defaultWindow(sampleRate: Int): Int {
            var size = 1024
            while (size < sampleRate * 0.17) size *= 2
            return size
        }
    }
}
