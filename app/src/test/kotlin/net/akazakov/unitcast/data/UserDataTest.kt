package net.akazakov.unitcast.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.akazakov.unitcast.calculation.PickedReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class UserDataTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Runs [block] on the same file as before, like a new process. */
    private suspend fun TestScope.process(block: suspend (UserData) -> Unit) {
        val job = Job()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + job)
        val file = folder.root.resolve("user.preferences_pb")
        block(UserData(PreferenceDataStoreFactory.create(scope = scope) { file }, scope, clock))
        job.cancelAndJoin()
    }

    @Test
    fun `history survives a restart, latest first and without repetitions`() = runTest {
        val picked = HistoryEntry("8 oz", "0.24 L", listOf(PickedReading(2, 4, "1*fluid-ounce^1")))
        process { data ->
            data.remember(HistoryEntry("1 mile", "1.61 km"))
            data.remember(picked)
            data.remember(HistoryEntry("1 mile", "1.61 km"))
            data.history.first { it.size == 2 && it[0].text == "1 mile" }
        }
        process { data ->
            val expected = listOf(HistoryEntry("1 mile", "1.61 km"), picked)
            assertEquals(expected, data.history.first { it.isNotEmpty() })
        }
    }

    @Test
    fun `the units with the most uses come first, even after a restart`() = runTest {
        process { data ->
            listOf("gram", "euro", "euro", "pound", "euro", "pound").forEach { data.count(setOf(it)) }
            data.count(setOf("mile"), removed = setOf("gram"))
            assertEquals(listOf("euro", "pound", "mile"), data.favourites.first().keys.toList())
        }
        process { data -> assertEquals(listOf("euro", "pound", "mile"), data.favourites.first().keys.toList()) }
    }

    @Test
    fun `the units of a new country take over within days`() = runTest {
        process { data ->
            // Two months in one country, with three uses a day.
            repeat(60) {
                repeat(3) { data.count(setOf("yen")) }
                pass(days = 1)
            }
            val days = generateSequence(1) { it + 1 }.first {
                repeat(3) { data.count(setOf("won")) }
                pass(days = 1)
                data.favourites.first().keys.first() == "won"
            }
            assertTrue("$days days", days in 5..8)
            assertEquals(listOf("won", "yen"), data.favourites.first().keys.toList())
        }
    }

    @Test
    fun `a use a week ago is worth half a use`() = runTest {
        process { data ->
            repeat(3) { data.count(setOf("old")) }
            pass(days = 7)
            data.count(setOf("new"))
            assertEquals("1.5 against 1", listOf("old", "new"), data.favourites.first().keys.toList())
            data.count(setOf("new"))
            assertEquals("1.5 against 2", listOf("new", "old"), data.favourites.first().keys.toList())
        }
    }

    private var now = Instant.parse("2026-12-30T05:36:00Z")

    private fun pass(days: Long) {
        now += Duration.ofDays(days)
    }

    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC

        override fun withZone(zone: ZoneId) = this

        override fun instant() = now
    }
}
