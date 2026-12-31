package fi.nikosavola.immichwear.datalayer

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import androidx.wear.remote.interactions.RemoteActivityHelper
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

private const val PLAY_STORE = "com.android.vending"

// Without the app of the watch maker on the phone nobody answers at all.
private const val OPEN_TIMEOUT_S = 10L

/** Opens the page of this app in the Play Store of the watch. */
class WatchStore(private val context: Context) {
  /**
   * False for the files from GitHub. Play signs its apps with another key, and the two apps only
   * hear each other with the same one.
   */
  val matchesThisApp: Boolean
    get() = installer() == PLAY_STORE

  /** Returns false if the watch could not be asked. */
  suspend fun open(nodeId: String): Boolean {
    val page =
      Intent(Intent.ACTION_VIEW)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setData("market://details?id=${context.packageName}".toUri())
    val request = RemoteActivityHelper(context).startRemoteActivity(page, nodeId)
    return try {
      runInterruptible(Dispatchers.IO) { request.get(OPEN_TIMEOUT_S, TimeUnit.SECONDS) }
      true
    } catch (_: ExecutionException) {
      false
    } catch (_: TimeoutException) {
      false
    }
  }

  private fun installer(): String? {
    val packages = context.packageManager
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      packages.getInstallSourceInfo(context.packageName).installingPackageName
    } else {
      @Suppress("DEPRECATION") packages.getInstallerPackageName(context.packageName)
    }
  }
}
