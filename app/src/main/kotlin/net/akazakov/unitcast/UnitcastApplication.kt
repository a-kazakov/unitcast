package net.akazakov.unitcast

import android.app.Application
import android.text.format.DateFormat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.calculation.EngineCalculator
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.data.StoredRates
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.rates.RatesStore

/** Starts to build the engine before the first frame, in the background. */
class UnitcastApplication : Application() {
    lateinit var services: Services
        private set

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
    val calculator: Calculator = EngineCalculator(
        scope,
        rates::current,
        is24Hour = { DateFormat.is24HourFormat(application) },
        favourites = { userData.favourites.first() },
    )
}
