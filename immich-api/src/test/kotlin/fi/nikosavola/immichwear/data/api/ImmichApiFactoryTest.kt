package fi.nikosavola.immichwear.data.api

import fi.nikosavola.immichwear.data.api.dto.ApiKeyRequest
import fi.nikosavola.immichwear.data.api.dto.MetadataSearchRequest
import fi.nikosavola.immichwear.data.api.dto.PasswordLogin
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

private const val API_KEY = "test-api-key"

class ImmichApiFactoryTest {
  private lateinit var server: MockWebServer

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  @Test
  fun `ping hits the server root with the api key header`() {
    runTest {
      val clients = createImmichClients { ServerAccess(server.url("/").toString(), API_KEY) }
      server.enqueue(MockResponse().setBody("""{"res": "pong"}"""))

      val response = clients.api.ping()

      assertEquals("pong", response.res)
      val recorded = server.takeRequest()
      assertEquals("GET", recorded.method)
      assertEquals("/api/server/ping", recorded.path)
      assertEquals(API_KEY, recorded.getHeader("x-api-key"))
    }
  }

  @Test
  fun `a request reads the settings once, so its key and address belong together`() {
    runTest {
      var reads = 0
      val clients = createImmichClients {
        reads++
        ServerAccess(server.url("/").toString(), "key-$reads")
      }
      server.enqueue(MockResponse().setBody("""{"res": "pong"}"""))

      clients.api.ping()

      assertEquals(1, reads)
      assertEquals("key-1", server.takeRequest().getHeader("x-api-key"))
    }
  }

  @Test
  fun `null api key omits the header`() {
    runTest {
      val clients = createImmichClients { ServerAccess(server.url("/").toString(), null) }
      server.enqueue(MockResponse().setBody("""{"res": "pong"}"""))

      clients.api.ping()

      assertNull(server.takeRequest().getHeader("x-api-key"))
    }
  }

  @Test
  fun `a reverse-proxy path prefix on the server url is preserved`() {
    runTest {
      val clients = createImmichClients { ServerAccess(server.url("/immich/").toString(), API_KEY) }
      server.enqueue(MockResponse().setBody("""{"res": "pong"}"""))

      clients.api.ping()

      assertEquals("/immich/api/server/ping", server.takeRequest().path)
    }
  }

  @Test
  fun `an unconfigured server url leaves the request pointed at the unreachable placeholder host`() {
    runTest {
      val clients = createImmichClients { ServerAccess(null, API_KEY) }

      try {
        clients.api.ping()
        error("expected a failure resolving the placeholder host")
      } catch (e: IOException) {
        // Expected: PLACEHOLDER_BASE_URL's host is not a real address.
      }
    }
  }

  @Test
  fun `searchMetadata posts the request body to search-metadata`() {
    runTest {
      val clients = createImmichClients { ServerAccess(server.url("/").toString(), API_KEY) }
      server.enqueue(MockResponse().setBody("""{"assets": {"items": [], "nextPage": null}}"""))

      val request = MetadataSearchRequest(size = 30)
      val response = clients.api.searchMetadata(request)

      assertEquals(0, response.assets.items.size)
      val recorded = server.takeRequest()
      assertEquals("POST", recorded.method)
      assertEquals("/api/search/metadata", recorded.path)
      assertEquals("""{"size":30,"order":"desc"}""", recorded.body.readUtf8())
    }
  }

  @Test
  fun `a redirect is surfaced as an http error instead of followed`() {
    runTest {
      val clients = createImmichClients { ServerAccess(server.url("/").toString(), API_KEY) }
      server.enqueue(
        MockResponse()
          .setResponseCode(302)
          .setHeader("Location", server.url("/redirected").toString()),
      )
      // Would be served next if the client incorrectly followed the redirect above.
      server.enqueue(MockResponse().setBody("""{"res": "pong"}"""))

      try {
        clients.api.ping()
        error("expected the 302 to surface as an HttpException")
      } catch (e: HttpException) {
        assertEquals(302, e.code())
      }
      // Only the first request (the redirect response itself) should have gone out; following it
      // would carry the x-api-key header to whatever host Location names.
      assertEquals(1, server.requestCount)
    }
  }

  @Test
  fun `a session makes a key, deletes it and ends, without an api key header`() {
    runTest {
      val api = createImmichClients { ServerAccess(server.url("/").toString(), null) }.api
      server.enqueue(MockResponse().setResponseCode(201).setBody("""{"accessToken": "token"}"""))
      server.enqueue(MockResponse().setBody("""{"secret": "key", "apiKey": {"id": "key-1"}}"""))
      server.enqueue(MockResponse().setResponseCode(204))
      server.enqueue(MockResponse().setBody("""{"successful": true, "redirectUri": "/"}"""))

      val session = api.login(PasswordLogin("demo@example.com", "secret"))
      val key =
        api.createApiKey(session.authorization, ApiKeyRequest("Immich Wear", listOf("user.read")))
      api.deleteApiKey(session.authorization, requireNotNull(key.keyId))
      api.logout(session.authorization)

      assertEquals("key", key.secret)
      val login = server.takeRequest()
      assertEquals("POST /api/auth/login HTTP/1.1", login.requestLine)
      assertEquals(
        """{"email":"demo@example.com","password":"secret"}""",
        login.body.readUtf8(),
      )
      val create = server.takeRequest()
      assertEquals("POST /api/api-keys HTTP/1.1", create.requestLine)
      assertEquals(
        """{"name":"Immich Wear","permissions":["user.read"]}""",
        create.body.readUtf8(),
      )
      val delete = server.takeRequest()
      assertEquals("DELETE /api/api-keys/key-1 HTTP/1.1", delete.requestLine)
      val logout = server.takeRequest()
      assertEquals("POST /api/auth/logout HTTP/1.1", logout.requestLine)
      for (request in listOf(create, delete, logout)) {
        assertEquals("Bearer token", request.getHeader("Authorization"))
        assertNull(request.getHeader("x-api-key"))
      }
    }
  }
}
