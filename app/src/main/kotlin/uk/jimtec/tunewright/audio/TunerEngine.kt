package uk.jimtec.tunewright.audio

import uk.jimtec.tunewright.music.Notes
import uk.jimtec.tunewright.music.Tuning
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** What the tuner should compare against. [lockedString] is null in Auto, where the nearest string is used. */
data class TunerTarget(val tuning: Tuning, val lockedString: Int?, val a4: Double)

data class TunerReading(
    /** True while sound is coming in. False during the brief hold after a note dies away. */
    val live: Boolean = false,
    val hz: Double = 0.0,
    val stringIndex: Int? = null,
    val cents: Double = 0.0,
    val inTune: Boolean = false,
    /** Strings that have held in tune, so you can see which ones you've done. */
    val tuned: Set<Int> = emptySet(),
) {
    val hasPitch: Boolean get() = stringIndex != null
}

/**
 * Turns raw audio windows into a steady reading: gates out room noise, rejects one-frame glitches,
 * works out which string is being played and decides when it's in tune. It has no Android
 * dependencies, and time is counted in samples, so tests can run it faster than real time.
 */
class TunerEngine(sampleRate: Int, private val hopSize: Int, windowSize: Int = PitchDetector.defaultWindow(sampleRate)) {
    private val detector = PitchDetector(sampleRate, windowSize)
    private val hopMs = hopSize * 1000.0 / sampleRate
    val windowSize: Int get() = detector.windowSize
    val reading: TunerReading get() = last

    private var target: TunerTarget? = null
    private var noiseFloor = FLOOR_START
    private val history = ArrayDeque<Double>() // Recent pitches as log2(hz).
    private var pendingJump: Double? = null
    private var missedFrames = 0
    private var smoothed = Double.NaN
    private var currentString: Int? = null
    private var msSinceSound = Double.MAX_VALUE
    private var msInTune = 0.0
    private var msOutOfTune = 0.0
    private var inTune = false
    private val tuned = linkedSetOf<Int>()
    private var last = TunerReading()

    /** Updates what to compare against. A different tuning or reference pitch clears the done marks. */
    fun setTarget(new: TunerTarget) {
        val old = target
        target = new
        if (old == new) return
        if (old == null || old.tuning != new.tuning || old.a4 != new.a4) {
            tuned.clear()
            last = last.copy(tuned = emptySet())
        }
        if (old?.lockedString != new.lockedString || old?.tuning != new.tuning) {
            currentString = null
            inTune = false
            msInTune = 0.0
            last = last.copy(stringIndex = null, inTune = false, tuned = tuned.toSet())
            history.clear()
            pendingJump = null
            smoothed = Double.NaN
            msSinceSound = Double.MAX_VALUE
        }
    }

    /** Forgets the pitch in progress but keeps the done marks, for when the mic has been paused. */
    fun resetSignal() {
        history.clear()
        pendingJump = null
        smoothed = Double.NaN
        currentString = null
        inTune = false
        msInTune = 0.0
        msSinceSound = Double.MAX_VALUE
        last = TunerReading(tuned = tuned.toSet())
    }

    /** Processes one window of [windowSize] samples, the newest [hopSize] of which are new. */
    fun process(window: FloatArray): TunerReading {
        val t = target ?: return last
        val rms = detector.analyse(window)
        val candidate = if (isLoudEnough(rms)) choosePitch(t)?.let(detector::refine) else null
        if (candidate != null) missedFrames = 0
        if (candidate != null && accept(candidate)) {
            msSinceSound = 0.0
            updateReading(t)
        } else {
            msSinceSound = if (msSinceSound == Double.MAX_VALUE) msSinceSound else msSinceSound + hopMs
            if (candidate == null) {
                history.clear()
                // Two stray sounds far apart shouldn't add up to a note.
                if (++missedFrames > PENDING_FRAMES) pendingJump = null
            }
            if (msSinceSound >= HOLD_MS) {
                currentString = null
                inTune = false
                msInTune = 0.0
                smoothed = Double.NaN
                last = TunerReading(tuned = tuned.toSet())
            } else {
                last = last.copy(live = false)
            }
        }
        return last
    }

    private fun isLoudEnough(rms: Double): Boolean {
        val loud = rms > ABSOLUTE_GATE && rms > noiseFloor * FLOOR_MARGIN
        // The floor drops at once but climbs slowly, so a held note isn't mistaken for background noise.
        val riseAllowed = 1.0 + FLOOR_RISE_PER_SECOND * hopMs / 1000.0
        noiseFloor = minOf(noiseFloor * riseAllowed, maxOf(rms, FLOOR_START))
        return loud
    }

    private fun choosePitch(t: TunerTarget): PitchDetector.Candidate? {
        val general = detector.pitch()
        val locked = t.lockedString
        val needed = if (history.isEmpty()) CLARITY_START else CLARITY_KEEP
        if (locked != null) {
            val expected = Notes.hz(t.tuning.notes[locked], t.a4)
            // With a string chosen, we look around that string first, so strong overtones can't fool it.
            val near = detector.pitchNear(expected / LOCK_SPAN, expected * LOCK_SPAN)
            val pick = if (near != null && general != null && isHigherNote(general, near)) general else near ?: general
            return pick?.takeIf { it.clarity >= needed }
        }
        if (general == null || general.clarity < needed) return null
        return settleOctave(general, t)
    }

    /**
     * A phone mic can hear a low string's second or third harmonic much better than the string
     * itself. If what we heard isn't near any string but a fraction of it is, that string is the
     * better explanation, provided the sound also has harmonics that only the lower string makes.
     * Without them it's a higher string that needs a lot of tuning, such as a high E still at D.
     */
    private fun settleOctave(heard: PitchDetector.Candidate, t: TunerTarget): PitchDetector.Candidate {
        val hzList = t.tuning.notes.map { Notes.hz(it, t.a4) }
        val closest = hzList.minOf { abs(Notes.cents(heard.hz, it)) }
        if (closest <= NEAR_STRING_CENTS) return heard
        for (divisor in 2..4) {
            val low = heard.hz / divisor
            if (hzList.none { abs(Notes.cents(low, it)) <= HARMONIC_MATCH_CENTS }) continue
            val down = detector.pitchNear(low * 0.97, low * 1.03) ?: continue
            if (down.clarity >= heard.clarity * 0.9 && hasOwnHarmonics(down.hz, divisor)) return down
        }
        return heard
    }

    /** Whether [low] only fits because every note also repeats at whole multiples of its period. */
    private fun isHigherNote(heard: PitchDetector.Candidate, low: PitchDetector.Candidate): Boolean {
        val ratio = heard.hz / low.hz
        val multiple = ratio.roundToInt()
        return multiple >= 2 && abs(ratio / multiple - 1) < 0.02 && !hasOwnHarmonics(low.hz, multiple)
    }

    private fun hasOwnHarmonics(lowHz: Double, multiple: Int): Boolean {
        // Once a low note is showing, less proof keeps it, because its harmonics fade at different rates.
        val showing = history.isNotEmpty() && abs(ln(lowHz) / LN2 - median()) * 1200 <= JUMP_CENTS
        return detector.ownShare(lowHz, multiple) >= if (showing) OWN_SHARE_KEEP else OWN_SHARE_START
    }

    /** Median filtering removes glitches. A big change must hold for two frames to count as a new note. */
    private fun accept(candidate: PitchDetector.Candidate): Boolean {
        val value = ln(candidate.hz) / LN2
        if (history.isEmpty()) {
            val pending = pendingJump
            if (pending == null || abs(value - pending) * 1200 > JUMP_CENTS) {
                pendingJump = value // A first note must also show up twice before it's displayed.
                return false
            }
            pendingJump = null
            history.addLast(pending)
            smoothed = Double.NaN
        } else if (abs(value - median()) * 1200 > JUMP_CENTS) {
            val pending = pendingJump
            if (pending == null || abs(value - pending) * 1200 > JUMP_CENTS) {
                pendingJump = value
                return false
            }
            pendingJump = null
            history.clear()
            smoothed = Double.NaN
            history.addLast(pending)
        } else {
            pendingJump = null
        }
        history.addLast(value)
        while (history.size > HISTORY) history.removeFirst()
        return true
    }

    private fun median(): Double {
        val sorted = history.sorted()
        return sorted[sorted.size / 2]
    }

    private fun updateReading(t: TunerTarget) {
        val m = median()
        smoothed = if (smoothed.isNaN()) m else smoothed + SMOOTHING * (m - smoothed)
        val hz = exp(smoothed * LN2)
        val index = t.lockedString ?: pickString(t, hz)
        if (index != currentString) {
            currentString = index
            inTune = false
            msInTune = 0.0
            msOutOfTune = 0.0
        }
        val cents = Notes.cents(hz, Notes.hz(t.tuning.notes[index], t.a4))
        inTune = if (inTune) abs(cents) <= IN_TUNE_EXIT else abs(cents) <= IN_TUNE_ENTER
        if (inTune) {
            msInTune += hopMs
            msOutOfTune = 0.0
            if (msInTune >= CONFIRM_MS) tuned += index
        } else {
            msInTune = 0.0
            msOutOfTune += hopMs
            if (abs(cents) > TUNED_LOST_CENTS && msOutOfTune >= LOST_MS) tuned -= index
        }
        last = TunerReading(true, hz, index, cents, inTune, tuned.toSet())
    }

    /** The nearest string, with some stickiness so the display doesn't flip between two strings. */
    private fun pickString(t: TunerTarget, hz: Double): Int {
        val distances = t.tuning.notes.map { abs(Notes.cents(hz, Notes.hz(it, t.a4))) }
        var best = distances.indices.minBy { distances[it] }
        val current = currentString
        if (current != null && distances[current] < distances[best] + STICKY_CENTS) return current
        // Repeated notes (such as two D3 strings) should favour one that still needs doing.
        val ties = distances.indices.filter { abs(distances[it] - distances[best]) < 1e-6 }
        if (ties.size > 1) best = ties.firstOrNull { it !in tuned } ?: ties.first()
        return best
    }

    companion object {
        private val LN2 = ln(2.0)
        private val LOCK_SPAN = 2.0.pow(8.0 / 12.0)
        private const val ABSOLUTE_GATE = 0.0004 // Around -68 dBFS.
        private const val FLOOR_START = 0.0002
        private const val FLOOR_MARGIN = 2.0
        private const val FLOOR_RISE_PER_SECOND = 0.06
        private const val CLARITY_START = 0.88
        private const val CLARITY_KEEP = 0.72
        private const val NEAR_STRING_CENTS = 120.0
        private const val HARMONIC_MATCH_CENTS = 90.0
        private const val JUMP_CENTS = 70.0
        private const val HISTORY = 5
        private const val PENDING_FRAMES = 3
        private const val OWN_SHARE_START = 0.005
        private const val OWN_SHARE_KEEP = 0.001
        private const val SMOOTHING = 0.4
        private const val HOLD_MS = 1500.0
        private const val STICKY_CENTS = 50.0
        const val IN_TUNE_ENTER = 3.0
        const val IN_TUNE_EXIT = 5.0
        private const val CONFIRM_MS = 400.0
        private const val TUNED_LOST_CENTS = 15.0
        private const val LOST_MS = 300.0
    }
}
