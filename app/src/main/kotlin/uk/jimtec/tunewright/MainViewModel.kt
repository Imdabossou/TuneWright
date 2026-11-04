package uk.jimtec.tunewright

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.jimtec.tunewright.audio.MicListener
import uk.jimtec.tunewright.audio.TonePlayer
import uk.jimtec.tunewright.audio.TunerReading
import uk.jimtec.tunewright.audio.TunerTarget
import uk.jimtec.tunewright.music.CustomTuningCodec
import uk.jimtec.tunewright.music.Instrument
import uk.jimtec.tunewright.music.Notes
import uk.jimtec.tunewright.music.Presets
import uk.jimtec.tunewright.music.Tuning
import java.util.UUID

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

data class TunerSettings(
    val tuning: Tuning,
    val lockedString: Int? = null,
    val toneMode: Boolean = false,
    val a4: Int = DEFAULT_A4,
    val custom: List<Tuning> = emptyList(),
) {
    fun tuningsFor(instrument: Instrument): List<Tuning> =
        Presets.forInstrument(instrument) + custom.filter { it.instrument == instrument }
}

const val DEFAULT_A4 = 440
const val MIN_A4 = 415
const val MAX_A4 = 466
private const val TONE_SECONDS = 3.0
private const val TONE_TAIL_MS = 350L // Long enough for the tone to clear the analysis window.

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("tunewright", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<TunerSettings> = _settings.asStateFlow()

    private val _theme = MutableStateFlow(
        ThemeChoice.entries.firstOrNull { it.name == prefs.getString(KEY_THEME, null) } ?: ThemeChoice.SYSTEM,
    )
    val theme: StateFlow<ThemeChoice> = _theme.asStateFlow()

    private val _reading = MutableStateFlow(TunerReading())
    val reading: StateFlow<TunerReading> = _reading.asStateFlow()

    private val _micFailed = MutableStateFlow(false)
    val micFailed: StateFlow<Boolean> = _micFailed.asStateFlow()

    private val _toneString = MutableStateFlow<Int?>(null)
    val toneString: StateFlow<Int?> = _toneString.asStateFlow()

    @Volatile private var target = _settings.value.toTarget()
    @Volatile private var muteUntil = 0L
    private var toneEnd: Job? = null
    private val tones = TonePlayer()
    private val mic = MicListener(
        context = app,
        currentTarget = { target },
        isMuted = { SystemClock.elapsedRealtime() < muteUntil },
        onReading = { _reading.value = it },
        onError = { _micFailed.value = true },
    )

    fun startListening() {
        _micFailed.value = false
        mic.start()
    }

    fun stopListening() {
        mic.stop()
        cancelTone()
        _reading.value = TunerReading(tuned = _reading.value.tuned)
    }

    fun retryMic() {
        mic.stop()
        startListening()
    }

    fun selectTuning(tuning: Tuning) {
        cancelTone()
        update { it.copy(tuning = tuning, lockedString = null) }
    }

    /** Selects a string. Tapping it again goes back to Auto, unless we're playing tones. */
    fun tapString(index: Int) {
        val now = _settings.value
        if (now.toneMode) {
            update { it.copy(lockedString = index) }
            playTone(index)
        } else {
            update { it.copy(lockedString = if (it.lockedString == index) null else index) }
        }
    }

    fun setAuto() = update { it.copy(lockedString = null) }

    fun setToneMode(on: Boolean) {
        if (!on) cancelTone()
        update { it.copy(toneMode = on) }
    }

    fun setA4(hz: Int) {
        cancelTone()
        update { it.copy(a4 = hz.coerceIn(MIN_A4, MAX_A4)) }
    }

    fun setTheme(choice: ThemeChoice) {
        _theme.value = choice
        prefs.edit { putString(KEY_THEME, choice.name) }
    }

    fun newCustomId(): String = "custom/${UUID.randomUUID()}"

    fun saveCustom(tuning: Tuning) {
        cancelTone()
        update { s ->
            val exists = s.custom.any { it.id == tuning.id }
            val list = if (exists) s.custom.map { if (it.id == tuning.id) tuning else it } else s.custom + tuning
            s.copy(
                custom = list,
                tuning = tuning,
                lockedString = if (s.tuning.id == tuning.id) s.lockedString else null,
            )
        }
    }

    fun deleteCustom(tuning: Tuning) {
        cancelTone()
        update { s ->
            val selected = s.tuning.id == tuning.id
            s.copy(
                custom = s.custom.filterNot { it.id == tuning.id },
                tuning = if (selected) Presets.forInstrument(tuning.instrument).first() else s.tuning,
                lockedString = if (selected) null else s.lockedString,
            )
        }
    }

    private fun playTone(index: Int) {
        val s = _settings.value
        val hz = Notes.hz(s.tuning.notes[index], s.a4.toDouble())
        toneEnd?.cancel()
        _toneString.value = index
        // Mute at once: otherwise the tail of a previous tone could register while this one renders.
        muteUntil = Long.MAX_VALUE
        tones.play(hz, TONE_SECONDS) { millis ->
            muteUntil = SystemClock.elapsedRealtime() + millis + TONE_TAIL_MS
        }
        toneEnd = viewModelScope.launch {
            delay((TONE_SECONDS * 1000).toLong() + 100)
            _toneString.value = null
        }
    }

    private fun cancelTone() {
        toneEnd?.cancel()
        _toneString.value = null
        tones.stop()
        if (muteUntil > SystemClock.elapsedRealtime()) muteUntil = SystemClock.elapsedRealtime() + TONE_TAIL_MS
    }

    private inline fun update(change: (TunerSettings) -> TunerSettings) {
        _settings.update(change)
        val s = _settings.value
        target = s.toTarget()
        prefs.edit {
            putString(KEY_TUNING, s.tuning.id)
            putInt(KEY_A4, s.a4)
            putString(KEY_CUSTOM, CustomTuningCodec.encode(s.custom))
        }
    }

    private fun TunerSettings.toTarget() = TunerTarget(tuning, lockedString, a4.toDouble())

    private fun loadSettings(): TunerSettings {
        val custom = CustomTuningCodec.decode(prefs.getString(KEY_CUSTOM, "").orEmpty())
        val id = prefs.getString(KEY_TUNING, null)
        val tuning = (Presets.all + custom).firstOrNull { it.id == id } ?: Presets.default
        return TunerSettings(
            tuning = tuning,
            a4 = prefs.getInt(KEY_A4, DEFAULT_A4).coerceIn(MIN_A4, MAX_A4),
            custom = custom,
        )
    }

    override fun onCleared() {
        mic.stop()
        tones.shutdown()
    }

    private companion object {
        const val KEY_THEME = "theme"
        const val KEY_TUNING = "tuning"
        const val KEY_A4 = "a4"
        const val KEY_CUSTOM = "custom"
    }
}
