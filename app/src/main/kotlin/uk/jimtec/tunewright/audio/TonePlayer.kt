package uk.jimtec.tunewright.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors

/** Plays a plucked reference tone. Starting a new one cuts off the last. */
class TonePlayer {
    private val worker = Executors.newSingleThreadExecutor()
    private var track: AudioTrack? = null

    /** [onStart] is called with the tone's length in milliseconds, just before it begins. */
    fun play(hz: Double, seconds: Double, onStart: (Long) -> Unit) {
        worker.execute {
            try {
                release()
                val pcm = StringSynth.render(hz, RATE, seconds)
                val new = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track = new
                new.write(pcm, 0, pcm.size)
                onStart((seconds * 1000).toLong())
                new.play()
            } catch (_: RuntimeException) {
                // No tone is better than a crash. Reporting zero length also unmutes the tuner.
                release()
                onStart(0)
            }
        }
    }

    fun stop() {
        worker.execute { release() }
    }

    fun shutdown() {
        worker.execute { release() }
        worker.shutdown()
    }

    private fun release() {
        track?.let {
            runCatching { it.stop() }
            it.release()
        }
        track = null
    }

    private companion object {
        const val RATE = 48000
    }
}
