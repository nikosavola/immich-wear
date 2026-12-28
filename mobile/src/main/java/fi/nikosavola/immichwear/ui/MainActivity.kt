package fi.nikosavola.immichwear.ui

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import fi.nikosavola.immichwear.datalayer.WatchLoginSender
import fi.nikosavola.immichwear.ui.theme.LoginTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    WindowCompat.enableEdgeToEdge(window)
    // They stay white otherwise, also on the light background.
    val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    val isDay = nightMode != Configuration.UI_MODE_NIGHT_YES
    WindowCompat.getInsetsController(window, window.decorView).apply {
      isAppearanceLightStatusBars = isDay
      isAppearanceLightNavigationBars = isDay
    }
    setContent {
      val viewModel = viewModel { LoginViewModel(WatchLoginSender(applicationContext)::send) }
      LoginTheme { LoginScreen(viewModel = viewModel) }
    }
  }
}
