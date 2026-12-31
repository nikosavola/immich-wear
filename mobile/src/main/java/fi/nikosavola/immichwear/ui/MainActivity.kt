package fi.nikosavola.immichwear.ui

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import fi.nikosavola.immichwear.datalayer.WatchLoginSender
import fi.nikosavola.immichwear.datalayer.WatchSignIn
import fi.nikosavola.immichwear.datalayer.WatchStore
import fi.nikosavola.immichwear.datalayer.Watches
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
      val viewModel = viewModel {
        val watches = Watches(applicationContext)
        val signIn = WatchSignIn(watches::find, WatchLoginSender(applicationContext)::send)
        LoginViewModel(signIn::signIn, watches.status)
      }
      val openStore = remember {
        val store = WatchStore(applicationContext)
        if (store.matchesThisApp) store::open else null
      }
      LoginTheme { LoginScreen(viewModel, openStore) }
    }
  }
}
