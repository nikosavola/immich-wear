package fi.nikosavola.immichwear.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fi.nikosavola.immichwear.datalayer.WatchLoginSender
import fi.nikosavola.immichwear.ui.theme.LoginTheme

@Composable
private inline fun <reified VM : ViewModel> immichViewModel(crossinline create: () -> VM): VM =
  viewModel(factory = viewModelFactory { initializer { create() } })

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    WindowCompat.enableEdgeToEdge(window)
    setContent {
      val viewModel = immichViewModel { LoginViewModel(WatchLoginSender(applicationContext)::send) }
      LoginTheme { LoginScreen(viewModel = viewModel) }
    }
  }
}
