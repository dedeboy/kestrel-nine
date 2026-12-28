package ai.kestrel.desk

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import ai.kestrel.desk.ui.KestrelRoot
import ai.kestrel.desk.ui.theme.KestrelTheme

class MainActivity : ComponentActivity() {
    private val viewModel: DeskViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color(0xFF070A0F).toArgb()),
        )
        super.onCreate(savedInstanceState)
        setContent {
            KestrelTheme {
                KestrelRoot(viewModel)
            }
        }
    }
}
