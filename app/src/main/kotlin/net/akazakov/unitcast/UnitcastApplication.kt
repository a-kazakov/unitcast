package net.akazakov.unitcast

import android.app.Application
import android.text.format.DateFormat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.work.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.calculation.EngineCalculator
import net.akazakov.unitcast.data.Languages
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.data.RatesWorker
import net.akazakov.unitcast.data.StoredRates
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.data.keyboardTags
import net.akazakov.unitcast.data.systemLocale
import net.akazakov.unitcast.data.systemTags
import net.akazakov.unitcast.engine.languageOf
import net.akazakov.unitcast.rates.RatesStore

/** Starts to build the engine before the first frame, in the background. */
class UnitcastApplication :
    Application(),
    Configuration.Provider {
    lateinit var services: Services
        private set

    /** For the first use of the work manager. It does not start with the app, which would slow the start down. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(RatesWorker.Factory(services.rates)).build()

    override fun onCreate() {
        super.onCreate()
        services = Services(this)
    }
}

/** The objects that live as long as the process. */
class Services(application: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val userData = UserData(
        PreferenceDataStoreFactory.create { application.preferencesDataStoreFile("user") },
        scope,
    )
    val rates: Rates = StoredRates(RatesStore(application.noBackupFilesDir.resolve("rates.json")))
    val languages = Languages(userData, ::languageOf, { keyboardTags(application) }, ::systemTags)

    val calculator: Calculator = EngineCalculator(
        scope,
        activeLanguages = languages.active,
        shownLanguage = { application.getString(R.string.language) },
        home = { systemLocale(application) },
        rates::current,
        is24Hour = { DateFormat.is24HourFormat(application) },
        favourites = { userData.favourites.first() },
        languageScores = { userData.languageScores.first() },
    )

    init {
        // The engine waits for the languages.
        languages.setUp()
    }
}
