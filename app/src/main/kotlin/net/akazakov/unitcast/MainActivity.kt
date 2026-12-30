package net.akazakov.unitcast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.data.RatesWorker
import net.akazakov.unitcast.ui.SettingsViewModel
import net.akazakov.unitcast.ui.UnitcastScreen
import net.akazakov.unitcast.ui.UnitcastViewModel
import net.akazakov.unitcast.ui.theme.UnitcastTheme

class MainActivity : ComponentActivity() {
    private val viewModel: UnitcastViewModel by viewModels { UnitcastViewModel.Factory }
    private val settingsViewModel: SettingsViewModel by viewModels { SettingsViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            UnitcastTheme {
                UnitcastScreen(viewModel, settingsViewModel)
            }
        }
        lifecycleScope.launch {
            // The first units need the whole engine, so this takes no time from the start of the app.
            viewModel.state.first { it.units != null }
            withContext(Dispatchers.Default) { RatesWorker.schedule(applicationContext) }
        }
    }
}
