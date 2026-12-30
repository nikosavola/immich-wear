package fi.nikosavola.immichwear.datalayer

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.wear.remote.interactions.RemoteActivityHelper
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

private const val OPEN_TIMEOUT_S = 10L

/**
 * Opens the page of the phone app in the Play Store of the phone, where it can be installed or
 * opened. Returns false if the phone could not be asked.
 */
fun phoneAppOpener(context: Context): (suspend () -> Boolean)? = {
  val page =
    Intent(Intent.ACTION_VIEW)
      .addCategory(Intent.CATEGORY_BROWSABLE)
      .setData("market://details?id=${context.packageName}".toUri())
  val request = RemoteActivityHelper(context).startRemoteActivity(page)
  try {
    runInterruptible(Dispatchers.IO) { request.get(OPEN_TIMEOUT_S, TimeUnit.SECONDS) }
    true
  } catch (_: ExecutionException) {
    false
  } catch (_: TimeoutException) {
    false
  }
}
