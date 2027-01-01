package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.bindings.ZoneData
import net.akazakov.unitcast.bindings.zoneDataVersion
import java.io.File
import java.nio.ByteBuffer

/** Android ships an index of TZif files, updated independently of the OS. */
internal class DeviceZones private constructor(
    private val version: String,
    private val bytes: ByteArray,
    private val entries: Map<String, IntRange>,
) : ZoneData {
    override fun tzif(name: String): ByteArray? = entries[name]?.let { bytes.sliceArray(it) }

    companion object {
        private const val HEADER = 24
        private const val ENTRY = 52
        private const val NAME = 40
        private const val MAX_SIZE = 8_388_608L

        /** Devices that do not expose the archive use the version included in the core. */
        fun latest(): DeviceZones? {
            val bundled = zoneDataVersion().orEmpty()
            return listOf(
                "/apex/com.android.tzdata/etc/tz/tzdata",
                "/data/misc/zoneinfo/current/tzdata",
                "/system/usr/share/zoneinfo/tzdata",
            ).mapNotNull { path ->
                runCatching {
                    val file = File(path)
                    if (file.length() in HEADER..MAX_SIZE) parse(file.readBytes()) else null
                }.getOrNull()
            }.filter { it.version > bundled }.maxByOrNull { it.version }
        }

        internal fun parse(bytes: ByteArray): DeviceZones {
            require(bytes.size >= HEADER && bytes.decodeToString(0, 6) == "tzdata")
            val version = bytes.decodeToString(6, 11)
            val buffer = ByteBuffer.wrap(bytes)
            val index = buffer.getInt(12)
            val data = buffer.getInt(16)
            require(index in HEADER..bytes.size && data in index..bytes.size && (data - index) % ENTRY == 0)
            val entries = (index..<data step ENTRY).associate { at ->
                val name = bytes.decodeToString(at, at + NAME).substringBefore('\u0000')
                val start = Math.addExact(data, buffer.getInt(at + NAME))
                val end = Math.addExact(start, buffer.getInt(at + NAME + Int.SIZE_BYTES))
                require(start in data..bytes.size && end in start..bytes.size)
                name to (start..<end)
            }
            return DeviceZones(version, bytes, entries)
        }
    }
}
