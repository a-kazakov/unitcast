package net.akazakov.unitcast.parser.core.token

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class TextFormTest {
    @Test
    fun `a plain phrase is its own key`() {
        listOf("blorp", "Blorp per zink", "zk^2", "a", "~").forEach { assertSame(it, phraseKey(it)) }
    }

    @Test
    fun `spaces and signs have one form`() {
        mapOf(
            " blorp" to "blorp",
            "blorp " to "blorp",
            "blorp  zink" to "blorp zink",
            "blorp\tzink" to "blorp zink",
            "blorp\u00a0zink" to "blorp zink",
            "blorp\u2212zink" to "blorp-zink",
            "zk\u00b2" to "zk2",
            " " to "",
            "" to "",
        ).forEach { (phrase, key) -> assertEquals(key, phraseKey(phrase)) }
    }
}
