package fi.nikosavola.immichwear.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.CircularProgressIndicator
import fi.nikosavola.immichwear.R

private val INDICATOR_SIZE = 32.dp

@Composable
fun LoadingIndicator(modifier: Modifier = Modifier) {
  val label = stringResource(R.string.loading)
  CircularProgressIndicator(
    modifier = modifier.size(INDICATOR_SIZE).semantics { contentDescription = label },
  )
}

/** The [LoadingIndicator] as a row of a list. */
@Composable
fun LoadingRow() {
  Box(
    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    contentAlignment = Alignment.Center,
  ) {
    LoadingIndicator()
  }
}
