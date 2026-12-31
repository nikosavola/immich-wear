package fi.nikosavola.immichwear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.datalayer.WatchStatus
import kotlinx.coroutines.launch

/**
 * [openStore] opens the Play Store on the watch, and returns whether that worked. It is null if
 * this app doesn't come from there, because then the one for the watch has to come from elsewhere
 * too.
 */
@Composable
fun WatchStatusCard(status: WatchStatus, openStore: (suspend (nodeId: String) -> Boolean)?) {
  when (status) {
    is WatchStatus.Checking -> {}
    is WatchStatus.Ready -> {
      Text(
        text = stringResource(R.string.watch_ready, status.name),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
      )
    }
    is WatchStatus.NotConnected -> {
      MessageCard { Text(text = stringResource(R.string.watch_not_connected)) }
    }
    is WatchStatus.AppMissing -> {
      MessageCard {
        if (openStore == null) {
          Text(text = stringResource(R.string.watch_app_missing_same_source, status.name))
        } else {
          Text(text = stringResource(R.string.watch_app_missing, status.name))
          InstallButton { openStore(status.nodeId) }
        }
      }
    }
  }
}

@Composable
private fun MessageCard(content: @Composable () -> Unit) {
  OutlinedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      content()
    }
  }
}

@Composable
private fun InstallButton(openStore: suspend () -> Boolean) {
  val scope = rememberCoroutineScope()
  var isAsking by remember { mutableStateOf(false) }
  var message by remember { mutableStateOf<Int?>(null) }

  FilledTonalButton(
    onClick = {
      scope.launch {
        isAsking = true
        message = if (openStore()) R.string.watch_store_opened else R.string.watch_store_failed
        isAsking = false
      }
    },
    enabled = !isAsking,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Text(text = stringResource(R.string.watch_install_button))
  }
  message?.let {
    Text(
      text = stringResource(it),
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
  }
}
