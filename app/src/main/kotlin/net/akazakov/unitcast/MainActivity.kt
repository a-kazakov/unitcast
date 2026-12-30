package net.akazakov.unitcast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import net.akazakov.unitcast.ui.UnitcastScreen
import net.akazakov.unitcast.ui.UnitcastViewModel
import net.akazakov.unitcast.ui.theme.UnitcastTheme

class MainActivity : ComponentActivity() {
    private val viewModel: UnitcastViewModel by viewModels { UnitcastViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            UnitcastTheme {
                UnitcastScreen(viewModel)
            }
        }
    }
}
