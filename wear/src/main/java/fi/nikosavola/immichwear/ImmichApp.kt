package fi.nikosavola.immichwear

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import fi.nikosavola.immichwear.di.AppContainer

open class ImmichApp : Application(), SingletonImageLoader.Factory {
  // Open for a test's Application, which has no Android Keystore. Lazy, because that one has to
  // override it before it is made.
  open val appContainer: AppContainer by lazy { AppContainer(this) }

  override fun newImageLoader(context: PlatformContext): ImageLoader = appContainer.imageLoader
}
