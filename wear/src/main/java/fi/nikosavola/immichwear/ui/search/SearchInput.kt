package fi.nikosavola.immichwear.ui.search

import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.wear.input.RemoteInputIntentHelper
import fi.nikosavola.immichwear.R

internal const val DESCRIPTION_KEY = "description"

/**
 * Asks for a description with the watch's own voice and keyboard input. [onDescribed] isn't called
 * for one that was cancelled or left empty.
 */
@Composable
fun rememberSearchInput(onDescribed: (String) -> Unit): () -> Unit {
  val context = LocalContext.current
  val currentOnDescribed by rememberUpdatedState(onDescribed)
  val launcher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      describedPhoto(result.data)?.let(currentOnDescribed)
    }
  return remember(context, launcher) {
    {
      try {
        launcher.launch(searchInputIntent(context))
      } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.search_no_input, Toast.LENGTH_LONG).show()
      }
    }
  }
}

private fun searchInputIntent(context: Context): Intent {
  val prompt = context.getString(R.string.search_prompt)
  val input = RemoteInput.Builder(DESCRIPTION_KEY).setLabel(prompt).build()
  return RemoteInputIntentHelper.createActionRemoteInputIntent().also {
    RemoteInputIntentHelper.putRemoteInputsExtra(it, listOf(input))
    RemoteInputIntentHelper.putTitleExtra(it, prompt)
    RemoteInputIntentHelper.putCancelLabelExtra(it, context.getString(R.string.search_cancel))
  }
}

internal fun describedPhoto(answer: Intent?): String? =
  answer
    ?.let(RemoteInput::getResultsFromIntent)
    ?.getCharSequence(DESCRIPTION_KEY)
    ?.trim()
    ?.ifEmpty { null }
    ?.toString()
