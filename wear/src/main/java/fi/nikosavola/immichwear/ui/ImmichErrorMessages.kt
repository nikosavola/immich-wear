package fi.nikosavola.immichwear.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.ImmichError

private const val HTTP_FORBIDDEN = 403

// What a reverse proxy answers while the Immich server behind it is down.
private val GATEWAY_ERRORS = 502..504

/** Maps a repository failure to the string resource shown in an error state. */
@StringRes
fun errorMessageRes(error: ImmichError): Int =
  when (error) {
    is ImmichError.Unauthorized -> R.string.error_unauthorized
    is ImmichError.Offline -> R.string.error_offline
    is ImmichError.NoHttps -> R.string.error_no_https
    is ImmichError.Http ->
      when (error.code) {
        HTTP_FORBIDDEN -> R.string.error_forbidden
        in GATEWAY_ERRORS -> R.string.error_server_down
        else -> R.string.error_http
      }
    is ImmichError.SearchTurnedOff -> R.string.error_search_turned_off
    is ImmichError.ParseError -> R.string.error_parse
    is ImmichError.InvalidServerUrl -> R.string.error_invalid_server_url
    is ImmichError.NotConfigured -> R.string.error_not_configured
  }

/**
 * True when [error] means the stored server/API key is missing or rejected, so the only useful
 * action is routing to Settings rather than offering a retry of the same request.
 */
fun requiresReconnect(error: ImmichError): Boolean =
  error is ImmichError.Unauthorized || error is ImmichError.NotConfigured

/** [ImmichError.Http] is the one variant whose message carries a format argument. */
@Composable
fun errorMessage(error: ImmichError): String =
  if (error is ImmichError.Http) {
    stringResource(errorMessageRes(error), error.code)
  } else {
    stringResource(errorMessageRes(error))
  }

/**
 * Non-Composable twin of [errorMessage], for callers with a plain [Context] instead of a
 * composition - e.g. [fi.nikosavola.immichwear.datalayer.PhoneLoginHandler], which runs from a
 * background service replying to the phone companion app.
 */
fun errorMessage(context: Context, error: ImmichError): String =
  if (error is ImmichError.Http) {
    context.getString(errorMessageRes(error), error.code)
  } else {
    context.getString(errorMessageRes(error))
  }
