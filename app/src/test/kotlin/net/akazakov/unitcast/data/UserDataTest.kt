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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UserDataTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Runs [block] on the same file as before, like a new process. */
    private suspend fun TestScope.process(block: suspend (UserData) -> Unit) {
        val job = Job()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + job)
        val file = folder.root.resolve("user.preferences_pb")
        block(UserData(PreferenceDataStoreFactory.create(scope = scope) { file }, scope))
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
    fun `units that are copied often become favourites`() = runTest {
        process { data ->
            listOf("gram", "euro", "euro", "pound", "euro", "pound").forEach(data::countPick)
            data.favourites.first { it.size == 2 }
        }
        process { data -> assertEquals(listOf("euro", "pound"), data.favourites.first { it.isNotEmpty() }) }
    }
}
