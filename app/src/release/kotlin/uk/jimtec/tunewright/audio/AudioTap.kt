package uk.jimtec.tunewright.audio

import android.content.Context

/** Release builds only ever use the microphone. See the debug version of this class. */
@Suppress("UNUSED_PARAMETER", "NOTHING_TO_INLINE")
internal class AudioTap(context: Context) {
    inline fun apply(buffer: ShortArray, count: Int) = Unit
}
