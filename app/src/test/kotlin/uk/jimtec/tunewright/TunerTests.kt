package uk.jimtec.tunewright

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.jimtec.tunewright.audio.PitchDetector
import uk.jimtec.tunewright.audio.StringSynth
import uk.jimtec.tunewright.audio.TunerEngine
import uk.jimtec.tunewright.audio.TunerReading
import uk.jimtec.tunewright.audio.TunerTarget
import uk.jimtec.tunewright.music.Instrument
import uk.jimtec.tunewright.music.Notes
import uk.jimtec.tunewright.music.Presets
import uk.jimtec.tunewright.music.Tuning
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val SR = 48000
private const val HOP = 2048

/** A decaying plucked string, with slightly stretched overtones like real steel strings. */
private fun pluck(
    hz: Double,
    seconds: Double = 2.0,
    level: Double = 0.2,
    noise: Double = 0.0,
    inharmonicity: Double = 0.0002,
    gains: (Int) -> Double = { 1.0 / it },
    seed: Long = 1,
): FloatArray {
    val n = (SR * seconds).toInt()
    val out = DoubleArray(n)
    for (h in 1..24) {
        val f = hz * h * sqrt(1 + inharmonicity * h * h)
        if (f > SR * 0.45) break
        val g = gains(h)
        if (g == 0.0) continue
        val decay = 0.8 + h * 0.25
        // Turned a step at a time, because calling sin and exp for every sample was most of the test run.
        val turnRe = exp(-decay / SR) * cos(2 * PI * f / SR)
        val turnIm = exp(-decay / SR) * sin(2 * PI * f / SR)
        var re = g
        var im = 0.0
        for (i in 0 until n) {
            out[i] += im
            val next = re * turnRe - im * turnIm
            im = re * turnIm + im * turnRe
            re = next
        }
    }
    val peak = out.maxOf { abs(it) }
    val random = Random(seed)
    return FloatArray(n) { (out[it] / peak * level + random.nextGaussian() * noise).toFloat() }
}

/** How a phone mic hears a low string: little fundamental, stronger harmonics, room noise. */
private fun phoneMic(hz: Double, seconds: Double = 2.0, seed: Long = 1) = pluck(
    hz, seconds, level = 0.05, noise = 0.0008, seed = seed,
    gains = { h -> if (hz * h < 80) 0.02 * h else 1.0 / (1 + 0.35 * (h - 1)) },
)

private fun run(engine: TunerEngine, audio: FloatArray, each: (TunerReading) -> Unit = {}): TunerReading {
    var last = TunerReading()
    val window = FloatArray(engine.windowSize)
    var pos = 0
    while (pos + HOP <= audio.size) {
        System.arraycopy(window, HOP, window, 0, window.size - HOP)
        System.arraycopy(audio, pos, window, window.size - HOP, HOP)
        last = engine.process(window)
        each(last)
        pos += HOP
    }
    return last
}

/** Runs [audio] and returns live readings from the settled part, skipping the attack. */
private fun settled(tuning: Tuning, audio: FloatArray, locked: Int? = null, a4: Double = 440.0): List<TunerReading> {
    val engine = TunerEngine(SR, HOP)
    engine.setTarget(TunerTarget(tuning, locked, a4))
    val readings = mutableListOf<TunerReading>()
    run(engine, audio) { readings += it }
    return readings.drop(readings.size / 3).filter { it.live }
}

private fun tuning(instrument: Instrument, name: String) =
    Presets.all.first { it.instrument == instrument && it.name == name }

class DetectorTest {
    @Test fun everyPresetStringReadsInTuneInAuto() {
        for (t in Presets.all) for ((i, midi) in t.notes.withIndex()) {
            val r = settled(t, pluck(Notes.hz(midi)))
            assertTrue("${t.id} ${t.label(midi)}: no reading", r.size > 5)
            val wrong = r.filter { t.notes[it.stringIndex!!] != midi }
            assertTrue("${t.id} ${t.label(midi)}: heard as another string", wrong.isEmpty())
            assertTrue("${t.id} ${t.label(midi)}: ${r.last().cents} cents", abs(r.last().cents) < 2.0)
            assertTrue(t.notes[r.last().stringIndex!!] == t.notes[i])
        }
    }

    @Test fun measuresKnownDetuningAccurately() {
        val t = tuning(Instrument.GUITAR_6, "Standard")
        for ((i, midi) in t.notes.withIndex()) for (offset in listOf(-30.0, -10.0, -4.0, 4.0, 10.0, 30.0)) {
            val hz = Notes.hz(midi) * 2.0.pow(offset / 1200)
            val r = settled(t, pluck(hz, inharmonicity = 0.0), locked = i)
            assertEquals("${t.label(midi)} at $offset", offset, r.last().cents, 0.5)
        }
    }

    @Test fun lowBassNotesThroughAPhoneMic() {
        for (name in listOf("Standard", "Drop D", "Drop C", "BEAD")) {
            val t = tuning(Instrument.BASS_4, name)
            for ((i, midi) in t.notes.withIndex()) {
                val heard = settled(t, phoneMic(Notes.hz(midi)), locked = i)
                assertTrue("$name ${t.label(midi)} locked: none", heard.size > 5)
                assertEquals("$name ${t.label(midi)} locked", 0.0, heard.last().cents, 3.0)
                val auto = settled(t, phoneMic(Notes.hz(midi)))
                assertTrue("$name ${t.label(midi)} auto: none", auto.size > 5)
                assertEquals("$name ${t.label(midi)} auto string", midi, t.notes[auto.last().stringIndex!!])
                assertEquals("$name ${t.label(midi)} auto", 0.0, auto.last().cents, 3.0)
            }
        }
    }

    @Test fun fiveStringLowestNotesWithoutAnyFundamental() {
        for (name in listOf("Standard", "Drop A")) {
            val t = tuning(Instrument.BASS_5, name)
            val midi = t.notes[0]
            val r = settled(t, phoneMic(Notes.hz(midi)), locked = 0)
            assertTrue("$name none", r.size > 5)
            assertEquals(name, 0.0, r.last().cents, 3.0)
        }
    }

    @Test fun dropDShowsLowEStringAsTwoSemitonesSharp() {
        val t = tuning(Instrument.GUITAR_6, "Drop D")
        val r = settled(t, pluck(Notes.hz(40))).last() // The string is still at E2.
        assertEquals(0, r.stringIndex)
        assertEquals(200.0, r.cents, 2.0)
        assertTrue(!r.inTune)
    }

    @Test fun honoursReferencePitch() {
        val t = tuning(Instrument.GUITAR_6, "Standard")
        val r = settled(t, pluck(Notes.hz(45, 432.0)), a4 = 432.0).last()
        assertEquals(1, r.stringIndex)
        assertEquals(0.0, r.cents, 2.0)
    }

    @Test fun roomNoiseAloneShowsNothing() {
        val t = tuning(Instrument.BASS_4, "Standard")
        val random = Random(4)
        for (level in listOf(0.0, 0.0005, 0.005, 0.05)) {
            val noise = FloatArray(SR * 3) { (random.nextGaussian() * level).toFloat() }
            val r = settled(t, noise)
            assertTrue("noise $level gave $r", r.isEmpty())
        }
    }

    @Test fun marksStringTunedAndClearsItWhenItDrifts() {
        val t = tuning(Instrument.GUITAR_6, "Standard")
        val engine = TunerEngine(SR, HOP)
        engine.setTarget(TunerTarget(t, null, 440.0))
        val done = run(engine, pluck(Notes.hz(40), inharmonicity = 0.0))
        assertTrue(0 in done.tuned)
        val hz = Notes.hz(40) * 2.0.pow(30 / 1200.0)
        val drifted = run(engine, pluck(hz, inharmonicity = 0.0))
        assertTrue(0 !in drifted.tuned)
    }

    @Test fun holdsTheReadingBrieflyAfterTheNoteEnds() {
        val t = tuning(Instrument.GUITAR_6, "Standard")
        val engine = TunerEngine(SR, HOP)
        engine.setTarget(TunerTarget(t, null, 440.0))
        val played = run(engine, pluck(Notes.hz(45)))
        assertTrue(played.live)
        val held = run(engine, FloatArray(SR / 2))
        assertTrue(!held.live && held.hasPitch)
        val gone = run(engine, FloatArray(SR * 2))
        assertTrue(!gone.hasPitch)
    }

    /** Retuning a string from another tuning: an octave or twelfth below it can sit on a different string. */
    @Test fun aStringFarOffIsNotMistakenForALowerOne() {
        val names = Presets.all.filter { it.instrument == Instrument.GUITAR_6 && it.name != "Nashville" }
        val wrong = mutableListOf<String>()
        val seen = mutableSetOf<Any>()
        for (from in names) for (to in names) for (i in 0 until 6) {
            val gap = abs(from.notes[i] - to.notes[i])
            // Only strings whose own target is clearly the nearest have one right answer.
            if (gap == 0 || to.notes.withIndex().any { (j, n) -> j != i && abs(from.notes[i] - n) <= gap }) continue
            if (!seen.add(listOf(from.notes[i], to.id, i))) continue // Many tunings share a string.
            val r = settled(to, pluck(Notes.hz(from.notes[i]), seconds = 0.6)).lastOrNull()
            if (r?.stringIndex != i) wrong += "${from.name} -> ${to.name}, string ${6 - i}: ${r?.stringIndex?.let { 6 - it }} at ${r?.cents} in tune ${r?.inTune}"
        }
        assertTrue("${wrong.size} wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** The other side of the test above: a real low string that's mostly heard an octave up. */
    @Test fun aLowStringHeardMostlyThroughItsSecondHarmonicStillReads() {
        val t = tuning(Instrument.BASS_4, "Standard")
        val audio = pluck(Notes.hz(28), noise = 0.0008, level = 0.05, gains = { h -> if (h % 2 == 0) 1.0 / h else 0.06 })
        for (locked in listOf(null, 0)) {
            val r = settled(t, audio, locked = locked)
            assertTrue("locked $locked: none", r.size > 5)
            assertEquals("locked $locked", 0, r.last().stringIndex)
            assertEquals("locked $locked", 0.0, r.last().cents, 3.0)
        }
    }

    @Test fun aLockedStringIsNotInTuneWhenAHigherOneIsPlayed() {
        val t = tuning(Instrument.GUITAR_6, "Standard")
        for ((locked, played) in listOf(0 to 4, 0 to 5, 1 to 5)) { // B3 is three times E2, and so on.
            val r = settled(t, pluck(Notes.hz(t.notes[played])), locked = locked)
            assertTrue("locked $locked played $played: ${r.last()}", r.none { it.inTune } && r.last().tuned.isEmpty())
            assertEquals((t.notes[played] - t.notes[locked]) * 100.0, r.last().cents, 3.0)
        }
    }

    @Test fun onePluckMarksOnlyOneOfTwoMatchingStrings() {
        val t = Tuning("custom/x", "Twins", Instrument.GUITAR_6, listOf(38, 45, 50, 50, 59, 64), custom = true)
        val engine = TunerEngine(SR, HOP)
        engine.setTarget(TunerTarget(t, null, 440.0))
        assertEquals(setOf(2), run(engine, pluck(Notes.hz(50), seconds = 3.0)).tuned)
        run(engine, FloatArray(SR * 2))
        assertEquals(setOf(2, 3), run(engine, pluck(Notes.hz(50), seconds = 3.0)).tuned)
    }

    @Test fun referenceToneIsExactlyInTune() {
        for (midi in listOf(23, 28, 40, 64, 84)) {
            val hz = Notes.hz(midi)
            val pcm = StringSynth.render(hz, SR)
            val detector = PitchDetector(SR)
            val window = FloatArray(detector.windowSize) { pcm[it + SR / 4] / 32768f }
            detector.analyse(window)
            val found = detector.pitch()
            assertNotNull(found)
            assertEquals("midi $midi", 0.0, Notes.cents(found!!.hz, hz), 0.5)
        }
    }

    @Test fun silenceHasNoPitch() {
        val detector = PitchDetector(SR)
        detector.analyse(FloatArray(detector.windowSize))
        assertNull(detector.pitch())
    }
}

class TuningsTest {
    @Test fun parsesAndNamesNotes() {
        assertEquals(40, Notes.parse("E2"))
        assertEquals(69, Notes.parse("A4"))
        assertEquals(23, Notes.parse("B0"))
        assertEquals(22, Notes.parse("Bb0"))
        assertEquals(37, Notes.parse("C#2"))
        assertEquals("E♭2", Notes.name(39, flats = true))
        assertEquals("D♯2", Notes.name(39))
        assertEquals(82.41, Notes.hz(40), 0.01)
        assertEquals(30.87, Notes.hz(23), 0.01)
    }

    @Test fun presetsAreCorrectAndInRange() {
        assertEquals(listOf(38, 45, 50, 55, 59, 64), tuning(Instrument.GUITAR_6, "Drop D").notes)
        assertEquals(listOf(40, 45, 50, 55, 59, 64), tuning(Instrument.GUITAR_6, "Standard").notes)
        assertEquals(listOf(28, 33, 38, 43), tuning(Instrument.BASS_4, "Standard").notes)
        assertEquals(listOf(26, 33, 38, 43), tuning(Instrument.BASS_4, "Drop D").notes)
        assertEquals(listOf(23, 28, 33, 38, 43), tuning(Instrument.BASS_5, "Standard").notes)
        assertEquals(Presets.all.size, Presets.all.map { it.id }.toSet().size)
        for (t in Presets.all) {
            assertTrue(t.id, t.notes.all { it in Notes.MIN_MIDI..Notes.MAX_MIDI })
            if (t.name != "Nashville") assertEquals(t.id, t.notes.sorted(), t.notes)
        }
    }

    @Test fun customTuningsSurviveSaving() {
        val saved = listOf(
            Tuning("custom/1", "Mine | odd name", Instrument.GUITAR_6, listOf(38, 45, 50, 55, 59, 62), custom = true),
            Tuning("custom/2", "Low", Instrument.BASS_4, listOf(26, 31, 36, 41), custom = true),
            Tuning("custom/3", "Flat", Instrument.BASS_4, listOf(27, 32, 37, 42), flats = true, custom = true),
        )
        val text = uk.jimtec.tunewright.music.CustomTuningCodec.encode(saved)
        assertEquals(saved, uk.jimtec.tunewright.music.CustomTuningCodec.decode(text))
        // Saved by v0.1.0, which had no flats.
        val old = uk.jimtec.tunewright.music.CustomTuningCodec.decode("custom/1|BASS_4|26,31,36,41|Low").single()
        assertEquals(listOf(26, 31, 36, 41), old.notes)
        assertTrue(!old.flats)
        assertEquals(emptyList<Tuning>(), uk.jimtec.tunewright.music.CustomTuningCodec.decode("rubbish\nx|y|z|w"))
    }
}
