package net.akazakov.unitcast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import net.akazakov.unitcast.ui.StartScreen
import net.akazakov.unitcast.ui.theme.UnitcastTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            UnitcastTheme {
                StartScreen()
            }
        }
    }
}
