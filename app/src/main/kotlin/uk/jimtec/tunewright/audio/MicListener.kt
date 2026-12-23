package uk.jimtec.tunewright.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import kotlin.math.PI
import kotlin.math.exp

enum class MicStatus {
    OK,

    /** Android is giving us silence: another app has the microphone, or its privacy switch is off. */
    SILENCED,

    /** The microphone couldn't be opened, or it stopped working. */
    FAILED,
}

/**
 * Reads the microphone on its own thread and feeds [TunerEngine]. Audio stays in memory, a few
 * hundred milliseconds at a time: nothing is stored or sent anywhere.
 *
 * [onReading] and [onStatus] are called on that thread, but never after [stop] has returned.
 */
class MicListener(
    private val context: Context,
    private val currentTarget: () -> TunerTarget,
    private val isMuted: () -> Boolean,
    private val onReading: (TunerTarget, TunerReading) -> Unit,
    private val onStatus: (MicStatus) -> Unit,
) {
    /** One run of the capture thread, so that a thread still closing down can't be revived by the next start. */
    private class Session {
        var active = true // Guarded by the listener's lock.
    }

    private var session: Session? = null
    private var lastThread: Thread? = null
    private var engine: TunerEngine? = null
    private var engineRate = 0
    private val tap = AudioTap(context)

    @Synchronized fun start() {
        if (session != null) return
        val previous = lastThread
        val new = Session()
        session = new
        lastThread = Thread({
            previous?.join() // The engine is shared, so wait until the last run has let go of it.
            loop(new)
        }, "TunerMic").also { it.start() }
    }

    @Synchronized fun stop() {
        session?.active = false
        session = null
    }

    @Synchronized private fun isActive(run: Session) = run.active

    @Synchronized private fun publish(run: Session, target: TunerTarget, reading: TunerReading) {
        if (run.active) onReading(target, reading)
    }

    @Synchronized private fun report(run: Session, status: MicStatus) {
        if (!run.active) return
        if (status == MicStatus.FAILED) stop() // Nothing is left running, so start() can try again.
        onStatus(status)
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

    private fun loop(run: Session) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        // A recorder can die under us, for example when the audio service restarts. If it had been
        // working, a fresh one usually works too.
        while (isActive(run)) {
            val record = open()
            val worked = record != null && try {
                capture(run, record)
            } catch (_: IllegalStateException) {
                false
            } finally {
                runCatching { record.stop() }
                record.release()
            }
            if (!worked) report(run, MicStatus.FAILED)
        }
    }

    /** Listens until stopped or the recorder dies. Returns false if it never delivered any sound. */
    private fun capture(run: Session, record: AudioRecord): Boolean {
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return false
        val rate = record.sampleRate
        val tuner = engine?.takeIf { engineRate == rate } ?: TunerEngine(rate, HOP).also {
            engine = it
            engineRate = rate
        }
        tuner.resetSignal()
        val window = FloatArray(tuner.windowSize)
        val incoming = ShortArray(HOP)
        // A gentle high-pass removes rumble and DC without touching the lowest string.
        val pole = exp(-2 * PI * 18.0 / rate).toFloat()
        var previousIn = 0f
        var previousOut = 0f
        var wasMuted = false
        var status: MicStatus? = null
        var blocks = 0
        while (isActive(run)) {
            val count = record.read(incoming, 0, HOP, AudioRecord.READ_BLOCKING)
            if (count <= 0) return blocks > 0
            if (blocks++ % STATUS_BLOCKS == 0) {
                val now = if (isSilenced(record)) MicStatus.SILENCED else MicStatus.OK
                if (now != status) report(run, now)
                status = now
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
            val target = currentTarget()
            tuner.setTarget(target)
            if (isMuted()) {
                // Don't let the app's own reference tone count as the string being played.
                if (!wasMuted) {
                    tuner.resetSignal()
                    publish(run, target, tuner.reading)
                }
                wasMuted = true
                continue
            }
            wasMuted = false
            publish(run, target, tuner.process(window))
        }
        return true
    }

    private fun isSilenced(record: AudioRecord): Boolean =
        Build.VERSION.SDK_INT >= 29 && record.activeRecordingConfiguration?.isClientSilenced == true

    private companion object {
        const val HOP = 2048
        const val STATUS_BLOCKS = 12 // About twice a second.
    }
}
