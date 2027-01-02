package net.akazakov.unitcast.device

import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/** The words that the app brings itself, in all of its languages, and not those of its data or of the user. */
internal object AppWords {
    private val words: Set<String> by lazy {
        val app = InstrumentationRegistry.getInstrumentation().context.createPackageContext(APP, 0)
        val table = ZipFile(app.packageCodePath).use { apk ->
            apk.getInputStream(apk.getEntry("resources.arsc")).use { it.readBytes() }
        }
        ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN).texts()
    }

    operator fun contains(word: String) = word in words

    /**
     * All texts of the table of resources. To ask for each number of a resource instead would fill the log with
     * warnings. See "ResStringPool_header" in the header ResourceTypes.h of Android.
     */
    private fun ByteBuffer.texts(): Set<String> {
        val pool = getShort(HEADER_SIZE_AT).toInt()
        val places = pool + getShort(pool + HEADER_SIZE_AT)
        val start = pool + getInt(pool + START_AT)
        check(getInt(pool + FLAGS_AT) and UTF_8 != 0) { "The texts of the app are not in UTF-8" }
        return List(getInt(pool + COUNT_AT)) { index ->
            position(start + getInt(places + index * Int.SIZE_BYTES))
            // The number of characters comes first, then the one of bytes.
            length()
            ByteArray(length()).also { get(it) }.decodeToString()
        }.toSet()
    }

    /** One byte, or two if the first one is negative. */
    private fun ByteBuffer.length(): Int {
        val first = get().toInt()
        return if (first < 0) (first and Byte.MAX_VALUE.toInt() shl Byte.SIZE_BITS) + get().toUByte().toInt() else first
    }

    private const val HEADER_SIZE_AT = 2
    private const val COUNT_AT = 8
    private const val FLAGS_AT = 16
    private const val START_AT = 20
    private const val UTF_8 = 0x100
}
