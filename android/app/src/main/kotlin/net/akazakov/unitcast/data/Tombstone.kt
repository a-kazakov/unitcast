package net.akazakov.unitcast.data

import java.nio.ByteBuffer

// The numbers of the fields in system/core/debuggerd/proto/tombstone.proto of Android.
private const val CRASHED_THREAD = 6
private const val SIGNAL = 10
private const val ABORT_MESSAGE = 14
private const val CAUSES = 15
private const val THREADS = 16
private const val MAP_VALUE = 2

private const val SIGNAL_CODE = 3
private const val SIGNAL_CODE_NAME = 4
private const val FAULT_ADDRESS = 9

private const val THREAD_FRAMES = 4

private const val FRAME_FUNCTION = 4
private const val FRAME_OFFSET = 5
private const val FRAME_FILE = 6
private const val FRAME_BUILD = 8

/** `ndk-stack` looks for this line. */
private val FirstLine = List(16) { "***" }.joinToString(" ")

/**
 * The [tombstone] of a native crash as text: the signal and the stacks, first the one of the thread that crashed. The
 * memory, the registers and the log stay out, because text of the user can be in them.
 */
internal fun tombstoneText(tombstone: ByteArray): String {
    val message = Message(tombstone)
    val signal = message.messages(SIGNAL).firstOrNull()
    val crashed = message.number(CRASHED_THREAD)
    val (first, others) = message.messages(THREADS).flatMap { it.messages(MAP_VALUE) }
        .partition { it.number(1) == crashed }
    return buildList {
        add(FirstLine)
        if (signal != null) {
            val code = "code ${signal.number(SIGNAL_CODE)} (${signal.text(SIGNAL_CODE_NAME)})"
            val address = "fault address 0x${signal.number(FAULT_ADDRESS).toULong().toString(HEX)}"
            add("signal ${signal.number(1)} (${signal.text(2)}), $code, $address")
        }
        message.text(ABORT_MESSAGE).takeIf { it.isNotEmpty() }?.let { add(ABORT_MESSAGE_START + it.replace('\n', ' ')) }
        message.messages(CAUSES).forEach { add("Cause: ${it.text(1)}") }
        (first + others).forEach { thread ->
            add("")
            add("Thread ${thread.number(1)} \"${thread.text(2)}\"" + if (thread in first) ", crashed" else "")
            thread.messages(THREAD_FRAMES).forEachIndexed { index, frame -> add(frameText(index, frame)) }
        }
    }.joinToString("\n")
}

private const val HEX = 16
private const val ADDRESS_DIGITS = 16

private fun frameText(index: Int, frame: Message): String {
    val place = frame.number(1).toULong().toString(HEX).padStart(ADDRESS_DIGITS, '0')
    val function = frame.text(FRAME_FUNCTION).takeIf { it.isNotEmpty() }?.let { " ($it+${frame.number(FRAME_OFFSET)})" }
    val build = frame.text(FRAME_BUILD).takeIf { it.isNotEmpty() }?.let { " (BuildId: $it)" }
    val number = "$index".padStart(2, '0')
    return "    #$number pc $place  ${frame.text(FRAME_FILE)}${function.orEmpty()}${build.orEmpty()}"
}

/** A message of protocol buffers without its description. */
private class Message(bytes: ByteArray) {
    private val fields = mutableMapOf<Int, MutableList<Any>>()

    init {
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) {
            val key = buffer.varint().toInt()
            val value: Any = when (val type = key and TYPE_MASK) {
                0 -> buffer.varint()
                1 -> ByteArray(Long.SIZE_BYTES).also(buffer::get)
                2 -> ByteArray(buffer.varint().toInt().also { require(it in 0..buffer.remaining()) }).also(buffer::get)
                FOUR_BYTES -> ByteArray(Int.SIZE_BYTES).also(buffer::get)
                else -> error("Unknown type $type")
            }
            fields.getOrPut(key ushr TYPE_BITS) { mutableListOf() } += value
        }
    }

    fun number(field: Int): Long = fields[field]?.last() as? Long ?: 0

    fun text(field: Int): String = (fields[field]?.last() as? ByteArray)?.decodeToString().orEmpty()

    fun messages(field: Int): List<Message> = fields[field].orEmpty().filterIsInstance<ByteArray>().map(::Message)

    private fun ByteBuffer.varint(): Long {
        var value = 0L
        for (shift in 0..<Long.SIZE_BITS step SEVEN_BITS) {
            val byte = get().toLong()
            value = value or (byte and LOW_BITS shl shift)
            if (byte >= 0) return value
        }
        error("A number is too long")
    }

    private companion object {
        const val TYPE_BITS = 3
        const val TYPE_MASK = 7
        const val FOUR_BYTES = 5
        const val SEVEN_BITS = 7
        const val LOW_BITS = 0x7fL
    }
}
