package net.akazakov.unitcast.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.akazakov.unitcast.data.Languages
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.model.Attempt
import net.akazakov.unitcast.model.LocalModel
import net.akazakov.unitcast.model.LocalModel.Status
import net.akazakov.unitcast.rates.RefreshResult
import java.time.Instant
import java.time.LocalDate

/** What the settings show. */
@Immutable
data class SettingsState(
    /** The codes of the active languages, the most important one first. */
    val languages: List<String>,
    /** The codes of all languages that the app knows. */
    val supported: List<String>,
    /** The date of the exchange rates. */
    val ratesDate: LocalDate,
    /** The version of the app. */
    val version: String,
    /** The rates are being downloaded because the user has asked for it. */
    val isUpdatingRates: Boolean = false,
    /** The model of the device; `null` until the device has answered. */
    val model: Status? = null,
    /** Whether the model may interpret a query. */
    val usesModel: Boolean = true,
    /** What became of the phrases that the model has read, the latest first. */
    val attempts: List<Attempt> = emptyList(),
    /** The time of the last crash, for a day. */
    val crashTime: Instant? = null,
)

class SettingsViewModel(
    private val languages: Languages,
    private val rates: Rates,
    private val userData: UserData,
    private val model: LocalModel,
    attempts: StateFlow<List<Attempt>>,
    crashTime: Flow<Instant?>,
    version: String,
    supportedLanguages: () -> List<String>,
) : ViewModel() {
    private val isUpdatingRates = MutableStateFlow(false)
    private val status = MutableStateFlow<Status?>(null)

    /** What the last update of the rates did, until the user has been told. */
    val updated: StateFlow<RefreshResult?>
        field = MutableStateFlow(null)

    /** `null` until it is read from the disk. */
    val state: StateFlow<SettingsState?> =
        combine(
            combine(languages.active, rates.downloaded, isUpdatingRates, crashTime) { active, _, isUpdating, crash ->
                SettingsState(
                    active,
                    supportedLanguages(),
                    rates.current().date,
                    version,
                    isUpdating,
                    crashTime = crash,
                )
            },
            // The system may have got the model since the settings were last open.
            merge(status, flow { askModel() }),
            userData.usesModel,
            attempts,
        ) { state, status, usesModel, attempts ->
            state.copy(model = status, usesModel = usesModel, attempts = attempts)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    fun onLanguagesChange(new: List<String>) = languages.choose(new)

    /** Does nothing while an update is running. */
    fun onUpdateRates() {
        if (!isUpdatingRates.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            updated.value = rates.update()
            isUpdatingRates.value = false
        }
    }

    fun onUseModel(isOn: Boolean) = userData.useModel(isOn)

    /** The system downloads its model, also if the user leaves the app. */
    fun onDownloadModel() {
        if (!status.compareAndSet(Status.Downloadable, Status.Downloading)) return
        viewModelScope.launch {
            model.download()
            status.value = model.status()
        }
    }

    private suspend fun askModel() {
        val now = model.status()
        // The download that the user has just started may not show yet.
        status.update { if (it == Status.Downloading && now == Status.Downloadable) it else now }
    }

    fun onUpdateShown() {
        updated.value = null
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                with(application()) {
                    val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                    with(services) {
                        SettingsViewModel(
                            languages,
                            rates,
                            userData,
                            model,
                            interpreter.attempts,
                            crashes.recentTime,
                            version,
                            supported,
                        )
                    }
                }
            }
        }
    }
}
