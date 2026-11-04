package uk.jimtec.tunewright.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * A plucked-string reference tone. It's built from exact harmonics rather than a delay line, so its
 * pitch is exact. The strong upper harmonics keep low notes audible on a phone speaker,
 * which can't reproduce a bass fundamental.
 */
object StringSynth {
    fun render(hz: Double, sampleRate: Int, seconds: Double = 3.0): ShortArray {
        val out = DoubleArray((sampleRate * seconds).toInt())
        val nyquistLimit = sampleRate * 0.45
        // Low notes lean on their upper harmonics, because the fundamental can't be heard on a phone.
        val fundamentalGain = if (hz < 110) 0.35 else 0.8
        for (harmonic in 1..10) {
            val f = hz * harmonic
            if (f > nyquistLimit) break
            val gain = if (harmonic == 1) fundamentalGain else 1.0 / (1 + (harmonic - 2) * 0.55)
            val decay = 1.3 + harmonic * 0.45
            val step = 2 * PI * f / sampleRate
            for (i in out.indices) out[i] += gain * sin(step * i) * exp(-decay * i / sampleRate)
        }
        val attack = (sampleRate * 0.004).toInt()
        val release = (sampleRate * 0.05).toInt()
        val peak = out.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-9)
        return ShortArray(out.size) { i ->
            val fade = min(1.0, min(i.toDouble() / attack, (out.size - 1 - i).toDouble() / release))
            (out[i] / peak * fade * 0.85 * Short.MAX_VALUE).toInt().toShort()
        }
    }
}
