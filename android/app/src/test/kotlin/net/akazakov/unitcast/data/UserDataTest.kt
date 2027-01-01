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
        block(UserData(PreferenceDataStoreFactory.create(scope = scope) { file }, scope, FakeUsage, clock))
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
    fun `the 1,001st entry drops the oldest one`() = runTest {
        process { data ->
            data.restoreHistory((HISTORY_SIZE - 1 downTo 1).map { HistoryEntry("$it", "$it") })
            (HISTORY_SIZE..HISTORY_SIZE + 1).forEach { data.remember(HistoryEntry("$it", "$it")) }
            assertEquals((1_001 downTo 2).map { "$it" }, data.history.value.map { it.text })
        }
    }

    @Test
    fun `a cleared history comes back whole and in its order, and the units stay as they are`() = runTest {
        val entries = (HISTORY_SIZE downTo 2).map { HistoryEntry("$it km", "$it,000 m") } +
            HistoryEntry("8 oz", "0.24 L", listOf(PickedReading(2, 4, "1*fluid-ounce^1", isDefault = true)))
        process { data ->
            data.count(setOf("mile"))
            data.restoreHistory(entries.drop(1))
            data.remember(entries.first())
            data.clearHistory()
            assertEquals(emptyList<HistoryEntry>(), data.history.value)
            assertEquals(setOf("mile"), data.favourites.first().keys)
            data.restoreHistory(entries)
        }
        process { data ->
            assertEquals(entries, data.history.first { it.isNotEmpty() })
            assertEquals(mapOf("mile" to 1.0), data.favourites.first())
        }
    }

    @Test
    fun `the units with the most uses go first, also after a restart`() = runTest {
        process { data ->
            listOf("gram", "euro", "euro", "pound", "euro", "pound").forEach { data.count(setOf(it)) }
            data.count(setOf("mile"), removed = setOf("gram"))
            assertEquals(listOf("euro", "pound", "mile"), data.favourites.first().keys.toList())
        }
        process { data -> assertEquals(listOf("euro", "pound", "mile"), data.favourites.first().keys.toList()) }
    }

    @Test
    fun `the languages have scores of their own, which fade like those of the units`() = runTest {
        process { data ->
            repeat(3) { data.countLanguages(setOf("ko")) }
            pass(days = 14)
            data.countLanguages(setOf("es", "en"), removed = setOf("ko"))
            data.count(setOf("mile"))
            assertEquals(mapOf("es" to 1.0, "en" to 1.0), data.languageScores.first())
        }
        process { data ->
            assertEquals(setOf("es", "en"), data.languageScores.first().keys)
            assertEquals(setOf("mile"), data.favourites.first().keys)
        }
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

    @Test
    fun `the scores fade also without another use`() = runTest {
        process { data ->
            data.count(setOf("mile"))
            pass(days = 28)
            assertEquals(mapOf("mile" to 0.0625), data.favourites.first())
        }
    }

    private var now = Instant.parse("2026-12-30T05:00:00Z")

    private fun pass(days: Long) {
        now += Duration.ofDays(days)
    }

    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC

        override fun withZone(zone: ZoneId) = this

        override fun instant() = now
    }
}
