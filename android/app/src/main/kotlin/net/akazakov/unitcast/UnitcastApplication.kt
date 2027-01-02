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
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.bindings.languageFor
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.calculation.EngineCalculator
import net.akazakov.unitcast.data.CoreUsage
import net.akazakov.unitcast.data.CrashReports
import net.akazakov.unitcast.data.ExampleFiles
import net.akazakov.unitcast.data.ExampleSource
import net.akazakov.unitcast.data.Languages
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.data.RatesWorker
import net.akazakov.unitcast.data.StoredRates
import net.akazakov.unitcast.data.StoredUsage
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.data.keyboardTags
import net.akazakov.unitcast.data.systemLocale
import net.akazakov.unitcast.data.systemTags
import net.akazakov.unitcast.model.GeminiNano
import net.akazakov.unitcast.model.LocalModel
import net.akazakov.unitcast.model.ModelInterpreter
import net.akazakov.unitcast.rates.RatesStore

/** Starts to build the engine before the first frame, in the background. */
open class UnitcastApplication :
    Application(),
    Configuration.Provider {
    lateinit var services: Services
        private set

    /** For the first use of the work manager. It does not start with the app, which would slow the start down. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(RatesWorker.Factory(services.rates)).build()

    override fun onCreate() {
        super.onCreate()
        services = createServices()
    }

    protected open fun createServices(): Services =
        Services(this, crashes = CrashReports(this).also(CrashReports::install))
}

/** The objects that live as long as the process. */
class Services(
    application: Application,
    val rates: Rates = StoredRates(RatesStore(application.noBackupFilesDir.resolve("rates.json"))),
    languageOf: (String) -> String? = ::languageFor,
    val supported: () -> List<String> = { net.akazakov.unitcast.bindings.languages() },
    usage: StoredUsage = CoreUsage,
    examples: ExampleSource? = null,
    val crashes: CrashReports = CrashReports(application),
    val model: LocalModel = GeminiNano(application),
    calculatorFor: ((Languages, UserData) -> Calculator)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val userData = UserData(
        PreferenceDataStoreFactory.create { application.preferencesDataStoreFile("user") },
        scope,
        usage,
    )
    private val shownLanguage = { application.getString(R.string.language) }

    val languages = Languages(userData, languageOf, shownLanguage, { keyboardTags(application) }, ::systemTags)

    private val engine by lazy {
        EngineCalculator(
            scope,
            activeLanguages = languages.active,
            shownLanguage,
            home = { systemLocale(application) },
            rates::current,
            is24Hour = { DateFormat.is24HourFormat(application) },
            favourites = { userData.favourites.first() },
            languageScores = { userData.languageScores.first() },
        )
    }

    private val answers: Calculator = calculatorFor?.invoke(languages, userData) ?: engine

    /** They wait for the engine, as the unit buttons do. */
    val examples: ExampleSource =
        examples ?: ExampleFiles(application, { active, queries -> engine.inOwnSymbols(active, queries) })

    val calculator: Calculator = Calculator { text, picks ->
        crashes.remember(text)
        answers.calculate(text, picks)
    }

    private val instruction by lazy {
        application.resources.openRawResource(R.raw.instruction).bufferedReader().use { it.readText() }
    }

    val interpreter = ModelInterpreter(
        model,
        reader = { engine },
        calculator,
        isOn = { userData.usesModel.first() },
        template = { withContext(Dispatchers.IO) { instruction } },
    )

    init {
        crashes.find()
        // The engine waits for the languages.
        languages.setUp()
    }
}
