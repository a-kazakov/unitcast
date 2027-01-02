package net.akazakov.unitcast.device

import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Uses every control of the app with every gesture. It has to live through all of it without an error in the log. */
class EveryControlTest {
    @Before
    fun fillTheClipboard() = Phone.copy("1 mi")

    @Test
    fun asItIsInstalled() = walk()

    @Test
    fun onItsSide() = Look.Landscape.use { walk() }

    @Test
    fun darkAndLargeFromRightToLeft() = Look.Dark.use {
        Look.LargeFont.use { Look.RightToLeft.use { walk() } }
    }

    private fun walk() = expectNone(Walk().run())
}

internal fun expectNone(problems: Collection<String>) {
    if (problems.isNotEmpty()) fail(problems.joinToString("\n\n", "${problems.size} problems\n\n"))
}
