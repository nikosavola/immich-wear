package fi.nikosavola.immichwear.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsStoreTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private lateinit var dataStore: DataStore<Preferences>
  private lateinit var store: SettingsStore

  @Before
  fun setUp() {
    dataStore =
      PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("settings.preferences_pb") },
      )
    store = SettingsStore(dataStore, FakeApiKeyCipher())
  }

  @Test
  fun `all fields round-trip through settings`() = runTest {
    store.save("https://immich.example.com/", "key-1", "user@example.com")

    val settings = store.currentSettings()

    assertEquals("https://immich.example.com/", settings.serverUrl)
    assertEquals("key-1", settings.apiKey)
    assertEquals("user@example.com", settings.email)
  }

  @Test
  fun `unset fields default to null`() = runTest {
    val settings = store.currentSettings()

    assertNull(settings.serverUrl)
    assertNull(settings.apiKey)
    assertNull(settings.email)
  }

  @Test
  fun `clear resets every field`() = runTest {
    store.save("https://immich.example.com/", "key-1", "user@example.com")

    store.clear()

    val settings = store.currentSettings()
    assertNull(settings.serverUrl)
    assertNull(settings.apiKey)
    assertNull(settings.email)
  }

  @Test
  fun `accessSupplier reflects the latest values synchronously`() = runTest {
    assertNull(store.accessSupplier().apiKey)
    assertNull(store.accessSupplier().baseUrl)

    store.save("https://immich.example.com/", "key-1")

    // No `.first()`/collection on `settings` happened here: the write alone must keep the
    // synchronous suppliers current, since that is the whole point of the cache bridge.
    assertEquals("key-1", store.accessSupplier().apiKey)
    assertEquals("https://immich.example.com/", store.accessSupplier().baseUrl)
  }

  @Test
  fun `api key is passed through apiKeyCipher before it reaches the DataStore`() = runTest {
    store.save("https://immich.example.com/", "secret-key")

    val raw = dataStore.data.first()[stringPreferencesKey("api_key")]

    assertNotEquals("secret-key", raw)
    assertEquals("secret-key", FakeApiKeyCipher().decrypt(raw!!))
  }

  @Test
  fun `server url is stored in plaintext, not through apiKeyCipher`() = runTest {
    store.save("https://immich.example.com/", "key-1")

    val raw = dataStore.data.first()[stringPreferencesKey("server_url")]

    assertEquals("https://immich.example.com/", raw)
  }

  @Test
  fun `suppliers are primed by reading settings after a cold start`() = runTest {
    // DataStore allows only one live instance per file, so this reuses the same DataStore to
    // simulate the scenario without opening the file a second time: a fresh SettingsStore
    // wrapping already-populated data starts with un-primed in-memory caches until something
    // reads `settings`, exactly as it would after a real process restart.
    val dataStore =
      PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("restart.preferences_pb") },
      )
    SettingsStore(dataStore, FakeApiKeyCipher()).apply {
      save("https://immich.example.com/", "saved-key")
    }

    val restarted = SettingsStore(dataStore, FakeApiKeyCipher())
    assertNull(restarted.accessSupplier().apiKey)
    assertNull(restarted.accessSupplier().baseUrl)

    assertEquals("saved-key", restarted.currentSettings().apiKey)
    assertEquals("saved-key", restarted.accessSupplier().apiKey)
    assertEquals("https://immich.example.com/", restarted.accessSupplier().baseUrl)
  }

  @Test
  fun `the Keystore is never used on the thread that asks, which can be the main one`() =
    runBlocking {
      val usedOn = mutableSetOf<Thread>()
      val cipher =
        object : ApiKeyCipher {
          override fun encrypt(plaintext: String): String {
            usedOn += Thread.currentThread()
            return plaintext
          }

          override fun decrypt(ciphertext: String): String {
            usedOn += Thread.currentThread()
            return ciphertext
          }
        }

      SettingsStore(dataStore, cipher).save("https://immich.example.com/", "key-1")
      assertEquals("key-1", SettingsStore(dataStore, cipher).currentSettings().apiKey)

      assertFalse(Thread.currentThread() in usedOn)
    }

  @Test
  fun `unchanged api key is decrypted once across repeated reads`() = runTest {
    val cipher = FakeApiKeyCipher()
    val store = SettingsStore(dataStore, cipher)
    store.save("https://immich.example.com/", "key-1")

    repeat(5) { assertEquals("key-1", store.currentSettings().apiKey) }

    assertEquals(1, cipher.decryptCalls)
  }

  @Test
  fun `changing the api key decrypts the new value`() = runTest {
    val cipher = FakeApiKeyCipher()
    val store = SettingsStore(dataStore, cipher)
    store.save("https://immich.example.com/", "key-1")
    assertEquals("key-1", store.currentSettings().apiKey)

    store.save("https://immich.example.com/", "key-2")

    assertEquals("key-2", store.currentSettings().apiKey)
    assertEquals("key-2", store.currentSettings().apiKey)
    assertEquals(2, cipher.decryptCalls)
  }

  @Test
  fun `clear drops the memoized key and a later key is decrypted`() = runTest {
    val cipher = FakeApiKeyCipher()
    val store = SettingsStore(dataStore, cipher)
    store.save("https://immich.example.com/", "key-1")
    assertEquals("key-1", store.currentSettings().apiKey)

    store.clear()
    assertNull(store.currentSettings().apiKey)
    store.save("https://immich.example.com/", "key-1")

    assertEquals("key-1", store.currentSettings().apiKey)
    assertEquals(2, cipher.decryptCalls)
  }

  @Test
  fun `failed decrypt is not memoized and is retried`() = runTest {
    val cipher = FakeApiKeyCipher()
    val store = SettingsStore(dataStore, cipher)
    dataStore.edit { it[stringPreferencesKey("api_key")] = "garbage" }

    repeat(3) { assertNull(store.currentSettings().apiKey) }

    assertEquals(3, cipher.decryptCalls)
  }
}
