package net.akazakov.unitcast.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import net.akazakov.unitcast.data.Languages
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.engine.supportedLanguages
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
)

class SettingsViewModel(private val languages: Languages, rates: Rates, version: String) : ViewModel() {
    /** `null` until it is read from the disk. */
    val state: StateFlow<SettingsState?> =
        combine(languages.active, rates.downloaded) { active, _ ->
            SettingsState(active, supportedLanguages(), rates.current().date, version)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    fun onLanguagesChange(new: List<String>) = languages.choose(new)

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                with(application()) {
                    val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                    SettingsViewModel(services.languages, services.rates, version)
                }
            }
        }
    }
}
