package net.akazakov.unitcast.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.akazakov.unitcast.data.FakeRates
import net.akazakov.unitcast.data.FakeUsage
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.data.languagesFor
import net.akazakov.unitcast.model.FakeModel
import net.akazakov.unitcast.model.LocalModel
import net.akazakov.unitcast.model.LocalModel.Status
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
import java.time.Instant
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

    private fun TestScope.userData() = UserData(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("user.preferences_pb") },
        backgroundScope,
        FakeUsage,
    )

    private fun viewModel(
        data: UserData,
        rates: Rates = FakeRates(),
        crash: Flow<Instant?> = flowOf(null),
        model: LocalModel = FakeModel(),
    ) = SettingsViewModel(
        languagesFor(data).apply { setUp() },
        rates,
        data,
        model,
        MutableStateFlow(emptyList()),
        crash,
        "1.2.3",
    ) { listOf("en") }

    @Test
    fun `the system downloads its model once, when the user asks for it`() = runTest(dispatcher) {
        val phone = FakeModel(Status.Downloadable)
        val model = viewModel(userData(), model = phone)
        model.state.first { it?.model == Status.Downloadable }
        repeat(2) { model.onDownloadModel() }
        model.state.first { it?.model == Status.Downloading }
        phone.download.complete(Status.Available)
        model.state.first { it?.model == Status.Available }
    }

    @Test
    fun `the model is on until the user switches it off`() = runTest(dispatcher) {
        val data = userData()
        val model = viewModel(data, model = FakeModel(Status.Available))
        assertEquals(true, model.state.first { it?.model == Status.Available }?.usesModel)
        model.onUseModel(false)
        model.state.first { it?.usesModel == false }
        assertEquals(false, data.usesModel.first())
    }

    @Test
    fun `the user hears once what each update of the rates has done`() = runTest(dispatcher) {
        val rates = FakeRates()
        val data = userData()
        val crash = MutableStateFlow<Instant?>(null)
        val model = viewModel(data, rates, crash)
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

        assertNull(model.state.first { it != null }?.crashTime)
        crash.value = Instant.EPOCH
        assertEquals(Instant.EPOCH, model.state.first { it?.crashTime != null }?.crashTime)
    }
}
