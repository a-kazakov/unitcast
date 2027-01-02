package net.akazakov.unitcast.device

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

/** The code in the [apk]. */
internal class AppCode(apk: InputStream) {
    private val texts: Set<String> = buildSet {
        ZipInputStream(apk).use { files ->
            generateSequence { files.nextEntry }.filter { it.name.endsWith(".dex") }.forEach { _ ->
                addTexts(ByteBuffer.wrap(files.readBytes()).order(ByteOrder.LITTLE_ENDIAN))
            }
        }
    }

    /** Whether this [text] is anywhere in it, such as the tag of a message in the log. */
    operator fun contains(text: String) = text in texts

    /** See "string_ids" in https://source.android.com/docs/core/runtime/dex-format. */
    private fun MutableSet<String>.addTexts(dex: ByteBuffer) {
        val table = dex.getInt(TABLE_AT)
        repeat(dex.getInt(COUNT_AT)) { index ->
            var start = dex.getInt(table + index * Int.SIZE_BYTES)
            // The length comes first. All of its bytes but the last one are negative.
            do {
                val byte = dex.get(start++)
            } while (byte < 0)
            var end = start
            while (dex.get(end) != 0.toByte()) end++
            add(String(dex.array(), start, end - start))
        }
    }

    private companion object {
        const val COUNT_AT = 0x38
        const val TABLE_AT = 0x3c
    }
}
