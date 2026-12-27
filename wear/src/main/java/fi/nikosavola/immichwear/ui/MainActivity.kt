package fi.nikosavola.immichwear.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import fi.nikosavola.immichwear.ImmichApp
import fi.nikosavola.immichwear.ui.navigation.ImmichNavHost
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import fi.nikosavola.immichwear.ui.theme.ImmichTheme

class MainActivity : ComponentActivity() {
  // Where a tap on the tile leads, until the app is there.
  private var requestedRoute by mutableStateOf<String?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    installSplashScreen()
    super.onCreate(savedInstanceState)
    val appContainer = (application as ImmichApp).appContainer
    val route = routeFrom(intent)
    val opensSettings = route == ImmichRoutes.SETTINGS
    if (savedInstanceState == null && !opensSettings) requestedRoute = route
    setContent {
      ImmichTheme {
        ImmichNavHost(
          appContainer,
          startDestination = if (opensSettings) ImmichRoutes.SETTINGS else ImmichRoutes.HOME,
          requestedRoute = requestedRoute,
          onRequestDone = { requestedRoute = null },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    requestedRoute = routeFrom(intent)
  }

  private fun routeFrom(intent: Intent): String? =
    ImmichRoutes.fromTile(intent.getStringExtra(ImmichRoutes.EXTRA_START_DESTINATION))
}
