package uk.jimtec.tunewright.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import kotlin.math.PI
import kotlin.math.exp

/**
 * Reads the microphone on its own thread and feeds [TunerEngine]. Audio stays in memory, a few
 * hundred milliseconds at a time: nothing is stored or sent anywhere.
 */
class MicListener(
    private val context: Context,
    private val currentTarget: () -> TunerTarget,
    private val isMuted: () -> Boolean,
    private val onReading: (TunerReading) -> Unit,
    private val onError: () -> Unit,
) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private var engine: TunerEngine? = null
    private val tap = AudioTap(context)

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "TunerMic").also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    @SuppressLint("MissingPermission") // The screen only starts this once the permission is granted.
    private fun open(): AudioRecord? {
        val manager = context.getSystemService(AudioManager::class.java)
        val unprocessed = manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        // Voice processing filters out low notes and fights steady tones, so ask for the rawest audio.
        val sources = if (unprocessed) {
            listOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION)
        } else {
            listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        }
        for (source in sources) for (rate in listOf(48000, 44100)) {
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) continue
            val record = try {
                AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, HOP * 8))
            } catch (_: Exception) {
                continue
            }
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
        }
        return null
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val record = open()
        if (record == null) {
            running = false
            onError()
            return
        }
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                running = false
                onError()
                return
            }
            val rate = record.sampleRate
            val tuner = engine?.takeIf { lastRate == rate } ?: TunerEngine(rate, HOP).also {
                engine = it
                lastRate = rate
            }
            tuner.resetSignal()
            val window = FloatArray(tuner.windowSize)
            val incoming = ShortArray(HOP)
            // A gentle high-pass removes rumble and DC without touching the lowest string.
            val pole = exp(-2 * PI * 18.0 / rate).toFloat()
            var previousIn = 0f
            var previousOut = 0f
            var wasMuted = false
            while (running) {
                val count = record.read(incoming, 0, HOP, AudioRecord.READ_BLOCKING)
                if (count <= 0) {
                    running = false
                    onError()
                    return
                }
                tap.apply(incoming, count)
                System.arraycopy(window, count, window, 0, window.size - count)
                val start = window.size - count
                for (i in 0 until count) {
                    val x = incoming[i] / 32768f
                    previousOut = pole * (previousOut + x - previousIn)
                    previousIn = x
                    window[start + i] = previousOut
                }
                tuner.setTarget(currentTarget())
                if (isMuted()) {
                    // Don't let the app's own reference tone count as the string being played.
                    if (!wasMuted) onReading(tuner.resetSignal().let { tuner.reading })
                    wasMuted = true
                    continue
                }
                wasMuted = false
                onReading(tuner.process(window))
            }
        } catch (_: IllegalStateException) {
            running = false
            onError()
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    private var lastRate = 0

    private companion object {
        const val HOP = 2048
    }
}
