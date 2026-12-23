package uk.jimtec.tunewright.audio

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Debug builds only: lets an emulator test feed known audio through the real capture loop. Push
 * 16-bit little-endian mono PCM at the capture rate to `files/tap.pcm` in the app's external
 * storage. It replaces the microphone's samples as they're read, then the file is deleted.
 */
internal class AudioTap(context: Context) {
    private val path = File(context.getExternalFilesDir(null), "tap.pcm")
    private var file: RandomAccessFile? = null

    fun apply(buffer: ShortArray, count: Int) {
        if (file == null) {
            if (path.length() == 0L) return // Missing, or adb has created it but not filled it yet.
            file = RandomAccessFile(path, "r")
        }
        val bytes = ByteArray(count * 2)
        val read = file!!.read(bytes)
        if (read <= 0) {
            file!!.close()
            file = null
            path.delete()
            buffer.fill(0, 0, count)
            return
        }
        val shorts = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        for (i in 0 until count) buffer[i] = if (i < read / 2) shorts.get(i) else 0
    }
}
