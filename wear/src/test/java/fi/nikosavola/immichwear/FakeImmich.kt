package fi.nikosavola.immichwear

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import fi.nikosavola.immichwear.data.AssetCache
import fi.nikosavola.immichwear.data.FakeApiKeyCipher
import fi.nikosavola.immichwear.data.FileAssetCache
import fi.nikosavola.immichwear.data.ImmichRepository
import fi.nikosavola.immichwear.data.SettingsStore
import fi.nikosavola.immichwear.data.api.createImmichClients
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder

internal const val API_KEY = "test-api-key"

/** An Immich server on this computer, and the app's settings, cache and repository for it. */
internal class FakeImmich : ExternalResource() {
  private val folder = TemporaryFolder()
  lateinit var server: MockWebServer
    private set

  lateinit var settingsStore: SettingsStore
    private set

  lateinit var assetCache: AssetCache
    private set

  lateinit var repository: ImmichRepository
    private set

  val url: String
    get() = server.url("/").toString()

  override fun before() {
    folder.create()
    server = MockWebServer()
    server.start()
    settingsStore =
      SettingsStore(
        PreferenceDataStoreFactory.create(
          produceFile = { folder.newFile("settings.preferences_pb") },
        ),
        FakeApiKeyCipher(),
      )
    assetCache = FileAssetCache(folder.newFolder())
    repository = repositoryWith(assetCache)
  }

  override fun after() {
    server.shutdown()
    folder.delete()
  }

  fun repositoryWith(
    cache: AssetCache,
    onAccountGone: suspend () -> Unit = {},
  ): ImmichRepository {
    val clients = createImmichClients(settingsStore.accessSupplier)
    return ImmichRepository(clients.api, settingsStore, cache, onAccountGone = onAccountGone)
  }

  /**
   * The next request that was sent. Fails when none comes, where the server's own waits forever.
   */
  fun takeRequest(): RecordedRequest =
    checkNotNull(server.takeRequest(WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) { "No request came" }

  /** Answers each of these paths with its body from now on, and the others with "not found". */
  fun serve(vararg bodies: Pair<String, String>) {
    val bodyOf = bodies.toMap()
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          bodyOf[request.path]?.let { MockResponse().setBody(it) }
            ?: MockResponse().setResponseCode(404)
      }
  }

  /** Signs in without asking the server. */
  fun connect(apiKey: String = API_KEY) = runBlocking { settingsStore.save(url, apiKey) }
}
