package hu.ulpifex.rovidzar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import hu.ulpifex.rovidzar.settings.AppSettings
import hu.ulpifex.rovidzar.ui.MainScreen
import hu.ulpifex.rovidzar.ui.RovidzarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = AppSettings(this)
        setContent {
            RovidzarTheme {
                MainScreen(settings)
            }
        }
    }
}
