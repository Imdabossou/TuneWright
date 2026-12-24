package uk.jimtec.tunewright.music

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Notes are MIDI numbers: E2 (a guitar's low E) is 40, A4 is 69. */
object Notes {
    private val SHARP = listOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
    private val FLAT = listOf("C", "D♭", "D", "E♭", "E", "F", "G♭", "G", "A♭", "A", "B♭", "B")
    private val LETTER = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)

    /** The lowest and highest notes a custom tuning can use, which the detector covers. */
    const val MIN_MIDI = 21 // A0
    const val MAX_MIDI = 84 // C6

    fun hz(midi: Int, a4: Double = 440.0): Double = a4 * 2.0.pow((midi - 69) / 12.0)

    /** Signed distance in cents, positive when [hz] is above [reference]. */
    fun cents(hz: Double, reference: Double): Double = 1200.0 * ln(hz / reference) / ln(2.0)

    /** The nearest note to [hz], as a MIDI number. */
    fun nearest(hz: Double, a4: Double = 440.0): Int = 69 + (cents(hz, a4) / 100.0).roundToInt()

    fun pitchClass(midi: Int, flats: Boolean = false): String =
        (if (flats) FLAT else SHARP)[midi.mod(12)]

    fun octave(midi: Int): Int = midi.floorDiv(12) - 1

    fun name(midi: Int, flats: Boolean = false): String = pitchClass(midi, flats) + octave(midi)

    /** Parses names such as "E2", "C#2" or "Bb0". */
    fun parse(text: String): Int {
        val base = LETTER[text[0]] ?: error("Bad note: $text")
        val accidental = when (text[1]) { '#' -> 1; 'b' -> -1; else -> 0 }
        val octave = text.substring(if (accidental == 0) 1 else 2).toInt()
        return (octave + 1) * 12 + base + accidental
    }
}

enum class Instrument(val label: String, val strings: Int, val isBass: Boolean) {
    GUITAR_6("Guitar", 6, false),
    GUITAR_7("7-string", 7, false),
    GUITAR_8("8-string", 8, false),
    BASS_4("Bass", 4, true),
    BASS_5("5-string bass", 5, true),
    BASS_6("6-string bass", 6, true),
}

/** [notes] run from the lowest string to the highest, except in re-entrant tunings such as Nashville. */
data class Tuning(
    val id: String,
    val name: String,
    val instrument: Instrument,
    val notes: List<Int>,
    val flats: Boolean = false,
    val custom: Boolean = false,
) {
    fun label(midi: Int): String = Notes.name(midi, flats)
    val summary: String get() = notes.joinToString(" ") { Notes.pitchClass(it, flats) }
}

object Presets {
    private fun t(instrument: Instrument, name: String, notes: String): Tuning {
        val names = notes.split(" ")
        require(names.size == instrument.strings) { "$name has ${names.size} strings" }
        return Tuning(
            id = "${instrument.name}/$name",
            name = name,
            instrument = instrument,
            notes = names.map(Notes::parse),
            flats = names.any { it.length > 2 && it[1] == 'b' },
        )
    }

    val all: List<Tuning> = listOf(
        t(Instrument.GUITAR_6, "Standard", "E2 A2 D3 G3 B3 E4"),
        t(Instrument.GUITAR_6, "Drop D", "D2 A2 D3 G3 B3 E4"),
        t(Instrument.GUITAR_6, "Half step down", "Eb2 Ab2 Db3 Gb3 Bb3 Eb4"),
        t(Instrument.GUITAR_6, "Drop C♯", "C#2 G#2 C#3 F#3 A#3 D#4"),
        t(Instrument.GUITAR_6, "Whole step down", "D2 G2 C3 F3 A3 D4"),
        t(Instrument.GUITAR_6, "Drop C", "C2 G2 C3 F3 A3 D4"),
        t(Instrument.GUITAR_6, "C♯ standard", "C#2 F#2 B2 E3 G#3 C#4"),
        t(Instrument.GUITAR_6, "Drop B", "B1 F#2 B2 E3 G#3 C#4"),
        t(Instrument.GUITAR_6, "C standard", "C2 F2 Bb2 Eb3 G3 C4"),
        t(Instrument.GUITAR_6, "Drop A♯", "A#1 F2 A#2 D#3 G3 C4"),
        t(Instrument.GUITAR_6, "B standard", "B1 E2 A2 D3 F#3 B3"),
        t(Instrument.GUITAR_6, "Drop A", "A1 E2 A2 D3 F#3 B3"),
        t(Instrument.GUITAR_6, "Double drop D", "D2 A2 D3 G3 B3 D4"),
        t(Instrument.GUITAR_6, "DADGAD", "D2 A2 D3 G3 A3 D4"),
        t(Instrument.GUITAR_6, "Open D", "D2 A2 D3 F#3 A3 D4"),
        t(Instrument.GUITAR_6, "Open D minor", "D2 A2 D3 F3 A3 D4"),
        t(Instrument.GUITAR_6, "Open E", "E2 B2 E3 G#3 B3 E4"),
        t(Instrument.GUITAR_6, "Open G", "D2 G2 D3 G3 B3 D4"),
        t(Instrument.GUITAR_6, "Open A", "E2 A2 E3 A3 C#4 E4"),
        t(Instrument.GUITAR_6, "Open C", "C2 G2 C3 G3 C4 E4"),
        t(Instrument.GUITAR_6, "All fourths", "E2 A2 D3 G3 C4 F4"),
        t(Instrument.GUITAR_6, "Nashville", "E3 A3 D4 G4 B3 E4"),

        t(Instrument.GUITAR_7, "Standard", "B1 E2 A2 D3 G3 B3 E4"),
        t(Instrument.GUITAR_7, "Drop A", "A1 E2 A2 D3 G3 B3 E4"),
        t(Instrument.GUITAR_7, "Half step down", "Bb1 Eb2 Ab2 Db3 Gb3 Bb3 Eb4"),
        t(Instrument.GUITAR_7, "Drop G♯", "G#1 D#2 G#2 C#3 F#3 A#3 D#4"),
        t(Instrument.GUITAR_7, "A standard", "A1 D2 G2 C3 F3 A3 D4"),
        t(Instrument.GUITAR_7, "Drop G", "G1 D2 G2 C3 F3 A3 D4"),

        t(Instrument.GUITAR_8, "Standard", "F#1 B1 E2 A2 D3 G3 B3 E4"),
        t(Instrument.GUITAR_8, "Drop E", "E1 B1 E2 A2 D3 G3 B3 E4"),
        t(Instrument.GUITAR_8, "Half step down", "F1 Bb1 Eb2 Ab2 Db3 Gb3 Bb3 Eb4"),
        t(Instrument.GUITAR_8, "E standard", "E1 A1 D2 G2 C3 F3 A3 D4"),

        t(Instrument.BASS_4, "Standard", "E1 A1 D2 G2"),
        t(Instrument.BASS_4, "Drop D", "D1 A1 D2 G2"),
        t(Instrument.BASS_4, "Half step down", "Eb1 Ab1 Db2 Gb2"),
        t(Instrument.BASS_4, "Drop C♯", "C#1 G#1 C#2 F#2"),
        t(Instrument.BASS_4, "Whole step down", "D1 G1 C2 F2"),
        t(Instrument.BASS_4, "Drop C", "C1 G1 C2 F2"),
        t(Instrument.BASS_4, "C standard", "C1 F1 Bb1 Eb2"),
        t(Instrument.BASS_4, "Drop B", "B0 F#1 B1 E2"),
        t(Instrument.BASS_4, "BEAD", "B0 E1 A1 D2"),
        t(Instrument.BASS_4, "Tenor", "A1 D2 G2 C3"),

        t(Instrument.BASS_5, "Standard", "B0 E1 A1 D2 G2"),
        t(Instrument.BASS_5, "Drop A", "A0 E1 A1 D2 G2"),
        t(Instrument.BASS_5, "Half step down", "Bb0 Eb1 Ab1 Db2 Gb2"),
        t(Instrument.BASS_5, "High C", "E1 A1 D2 G2 C3"),

        t(Instrument.BASS_6, "Standard", "B0 E1 A1 D2 G2 C3"),
        t(Instrument.BASS_6, "Drop A", "A0 E1 A1 D2 G2 C3"),
        t(Instrument.BASS_6, "Half step down", "Bb0 Eb1 Ab1 Db2 Gb2 B2"),
    )

    val default: Tuning get() = all.first()

    fun forInstrument(instrument: Instrument): List<Tuning> = all.filter { it.instrument == instrument }
}

/**
 * Custom tunings are saved one per line. The name comes last, so it can contain anything but a newline.
 * A "b" before the notes means they're written with flats.
 */
object CustomTuningCodec {
    fun encode(tunings: List<Tuning>): String = tunings.joinToString("\n") { t ->
        listOf(t.id, t.instrument.name, (if (t.flats) FLATS else "") + t.notes.joinToString(","), t.name.replace('\n', ' ')).joinToString("|")
    }

    fun decode(text: String): List<Tuning> = text.lineSequence().mapNotNull { line ->
        val parts = line.split("|", limit = 4)
        if (parts.size != 4) return@mapNotNull null
        val instrument = Instrument.entries.firstOrNull { it.name == parts[1] } ?: return@mapNotNull null
        val notes = parts[2].removePrefix(FLATS).split(",").map { it.toIntOrNull() ?: return@mapNotNull null }
        if (notes.size != instrument.strings) return@mapNotNull null
        Tuning(parts[0], parts[3], instrument, notes, flats = parts[2].startsWith(FLATS), custom = true)
    }.toList()

    private const val FLATS = "b"
}
