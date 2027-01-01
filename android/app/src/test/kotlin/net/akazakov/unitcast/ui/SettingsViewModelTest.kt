package net.akazakov.unitcast.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.akazakov.unitcast.data.FakeRates
import net.akazakov.unitcast.data.FakeScores
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.data.languagesFor
import net.akazakov.unitcast.rates.ExchangeRates
import net.akazakov.unitcast.rates.RefreshResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the user hears once what each update of the rates has done`() = runTest(dispatcher) {
        val rates = FakeRates()
        val data = UserData(
            PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("user.preferences_pb") },
            backgroundScope,
            FakeScores,
        )
        val model = SettingsViewModel(languagesFor(data).apply { setUp() }, rates, "1.2.3") { listOf("en") }
        RefreshResult.entries.forEach { result ->
            model.onUpdateRates()
            // A tap during the update.
            model.onUpdateRates()
            val update = rates.updates.receive()
            assertTrue(rates.updates.isEmpty)
            assertEquals(true, model.state.first { it?.isUpdatingRates == true }?.isUpdatingRates)
            assertNull(model.updated.value)

            update.complete(result)
            assertEquals(result, model.updated.first { it != null })
            model.onUpdateShown()
            assertNull(model.updated.value)
            assertEquals(false, model.state.first { it?.isUpdatingRates == false }?.isUpdatingRates)
        }
        val tomorrow = LocalDate.of(2026, 12, 30)
        rates.downloaded.value = ExchangeRates(tomorrow, emptyMap())
        assertEquals(tomorrow, model.state.first { it?.ratesDate == tomorrow }?.ratesDate)
    }
}
