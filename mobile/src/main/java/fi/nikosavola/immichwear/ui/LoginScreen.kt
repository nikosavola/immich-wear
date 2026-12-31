package fi.nikosavola.immichwear.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.datalayer.LoginOutcome
import fi.nikosavola.immichwear.datalayer.SignInProblem

@Composable
fun LoginScreen(
  viewModel: LoginViewModel,
  openStoreOnWatch: (suspend (nodeId: String) -> Boolean)? = null,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val watch by viewModel.watch.collectAsStateWithLifecycle()

  Scaffold { contentPadding ->
    Column(
      modifier =
        Modifier.fillMaxSize()
          .consumeWindowInsets(contentPadding)
          .imePadding()
          .verticalScroll(rememberScrollState())
          .padding(contentPadding)
          .padding(horizontal = 24.dp, vertical = 32.dp)
          .wrapContentWidth()
          .widthIn(max = 480.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      LoginHeader()
      WatchStatusCard(watch, openStoreOnWatch)

      Spacer(modifier = Modifier.height(8.dp))

      SignInForm(viewModel, isSending = uiState == LoginUiState.Sending)

      LoginResultCard(uiState)
    }
  }
}

@Composable
private fun LoginHeader() {
  Text(
    text = stringResource(R.string.login_title),
    style = MaterialTheme.typography.headlineMedium,
    textAlign = TextAlign.Center,
  )
  Text(
    text = stringResource(R.string.login_subtitle),
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
  )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoginResultCard(uiState: LoginUiState) {
  when (uiState) {
    is LoginUiState.Idle -> {}
    is LoginUiState.Sending -> {
      Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        LoadingIndicator()
        Text(
          text = stringResource(R.string.login_sending),
          style = MaterialTheme.typography.bodyMedium,
        )
      }
    }
    is LoginUiState.Result -> {
      OutlinedCard(
        shape = MaterialTheme.shapes.large,
        colors =
          CardDefaults.outlinedCardColors(
            containerColor =
              if (uiState.outcome is LoginOutcome.Success) {
                MaterialTheme.colorScheme.primaryContainer
              } else {
                MaterialTheme.colorScheme.errorContainer
              },
          ),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = resultMessage(uiState.outcome),
          style = MaterialTheme.typography.bodyLarge,
          color =
            if (uiState.outcome is LoginOutcome.Success) {
              MaterialTheme.colorScheme.onPrimaryContainer
            } else {
              MaterialTheme.colorScheme.onErrorContainer
            },
          modifier =
            Modifier.fillMaxWidth().padding(20.dp).semantics {
              liveRegion = LiveRegionMode.Polite
            },
        )
      }
      val stats = (uiState.outcome as? LoginOutcome.Success)?.stats
      if (stats != null) {
        Text(
          text = stringResource(R.string.login_stats, stats.total, stats.images, stats.videos),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
          modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
      }
    }
  }
}

@Composable
private fun resultMessage(outcome: LoginOutcome): String =
  when (outcome) {
    is LoginOutcome.Success -> stringResource(R.string.login_success)
    is LoginOutcome.Failure -> stringResource(R.string.login_failure, outcome.message)
    is LoginOutcome.SignInFailed -> stringResource(problemMessage(outcome.problem))
    is LoginOutcome.NoWatchFound -> stringResource(R.string.login_no_watch_found)
    is LoginOutcome.SendFailed -> stringResource(R.string.login_send_failed)
    is LoginOutcome.NoReply -> stringResource(R.string.login_no_reply)
  }

@StringRes
private fun problemMessage(problem: SignInProblem): Int =
  when (problem) {
    SignInProblem.REFUSED -> R.string.login_refused
    SignInProblem.INVALID_ADDRESS -> R.string.login_invalid_address
    SignInProblem.UNREACHABLE -> R.string.login_unreachable
    SignInProblem.NO_HTTPS -> R.string.login_no_https
    SignInProblem.BAD_CERTIFICATE -> R.string.login_bad_certificate
    SignInProblem.UNEXPECTED_ANSWER -> R.string.login_unexpected_answer
  }
