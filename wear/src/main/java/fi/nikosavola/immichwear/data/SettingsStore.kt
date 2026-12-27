package fi.nikosavola.immichwear.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * All persisted settings as one value. A single [Flow] of this data class is exposed instead of
 * separate flows per field: repository code almost always needs serverUrl and apiKey together, and
 * combining several independent flows at every call site would be more boilerplate than one read.
 */
data class Settings(
  val serverUrl: String? = null,
  val apiKey: String? = null,
  val email: String? = null,
)

/**
 * Wraps a Preferences [DataStore] supplied by the caller (never a `Context` directly) so tests can
 * point it at a temp file.
 *
 * The API key is encrypted at rest with [apiKeyCipher] before it reaches [dataStore]; see
 * [ApiKeyCipher] for why and how. The server URL is not a secret and is stored in plaintext, same
 * as the account email.
 */
class SettingsStore(
  private val dataStore: DataStore<Preferences>,
  private val apiKeyCipher: ApiKeyCipher = AndroidKeystoreApiKeyCipher(),
) {
  private val serverUrlKey = stringPreferencesKey("server_url")
  private val apiKeyKey = stringPreferencesKey("api_key")
  private val emailKey = stringPreferencesKey("email")

  // The interceptors of createImmichClients need the settings without suspending. Every read of
  // `settings` keeps this current, so read them once before the first request. One field, because a
  // key must never be paired with another server's address.
  @Volatile private var latest = Settings()

  // Last successful (ciphertext, plaintext) pair. Keystore decrypt is an IPC, and every request
  // re-reads settings. Failures are never stored, so a bad value is retried each time.
  @Volatile private var lastDecrypted: Pair<String, String>? = null

  val settings: Flow<Settings> =
    dataStore.data
      .map { prefs ->
        Settings(
            serverUrl = prefs[serverUrlKey],
            apiKey = prefs[apiKeyKey]?.let(::decryptMemoized),
            email = prefs[emailKey],
          )
          .also { latest = it }
      }
      // Screens collect this on the main thread.
      .flowOn(Dispatchers.IO)

  /** Synchronous bridge for `createImmichClients`'s `serverBaseUrl: () -> String?` parameter. */
  val serverUrlSupplier: () -> String? = { latest.serverUrl }

  /** Synchronous bridge for `createImmichClients`'s `apiKey: () -> String?` parameter. */
  val apiKeySupplier: () -> String? = { latest.apiKey }

  suspend fun currentSettings(): Settings = settings.first()

  suspend fun save(serverUrl: String, apiKey: String, email: String? = null) {
    val encryptedKey = withContext(Dispatchers.IO) { apiKeyCipher.encrypt(apiKey) }
    dataStore.edit { prefs ->
      prefs[serverUrlKey] = serverUrl
      prefs[apiKeyKey] = encryptedKey
      if (email == null) prefs.remove(emailKey) else prefs[emailKey] = email
    }
    latest = Settings(serverUrl, apiKey, email)
  }

  /** Clears all persisted settings, e.g. on sign-out. */
  suspend fun clear() {
    dataStore.edit { it.clear() }
    latest = Settings()
    lastDecrypted = null
  }

  private fun decryptMemoized(ciphertext: String): String? {
    val last = lastDecrypted
    if (last != null && last.first == ciphertext) return last.second
    return apiKeyCipher.decrypt(ciphertext)?.also { lastDecrypted = ciphertext to it }
  }
}
