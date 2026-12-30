package fi.nikosavola.immichwear.data.api

import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

private const val API_KEY_HEADER = "x-api-key"
private const val CONNECT_TIMEOUT_SECONDS = 10L
private const val READ_WRITE_TIMEOUT_SECONDS = 30L

private val jsonMediaType = "application/json".toMediaType()

/**
 * Bundles the Retrofit client with the OkHttpClient it runs on, so Coil (see AppContainer) can
 * share the exact same authenticated, base-URL-aware pipeline for image requests instead of
 * duplicating the header/host logic.
 */
public class ImmichClients(public val api: ImmichApi, public val okHttpClient: OkHttpClient)

/**
 * Where and as whom the requests go. [baseUrl] is a normalized address (scheme, host, optional path
 * prefix and a trailing slash) as SettingsStore keeps it.
 */
public class ServerAccess(public val baseUrl: String?, public val apiKey: String?)

/**
 * @param access read once for every request, because the settings can change while the client
 *   lives. One value, so that a key is never sent to another server than its own.
 */
public fun createImmichClients(access: () -> ServerAccess): ImmichClients {
  val okHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .readTimeout(READ_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .writeTimeout(READ_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      // OkHttp forwards custom headers (including x-api-key) across a followed redirect even to a
      // different host; a misconfigured reverse proxy or a captive-portal redirect on the
      // explicitly-supported cleartext http:// path could otherwise leak the key. A self-hosted
      // Immich instance has no legitimate reason to redirect its own API, so surface a redirect as
      // an HTTP error instead of following it.
      .followRedirects(false)
      .followSslRedirects(false)
      .addInterceptor(ServerAccessInterceptor(access))
      .build()

  val retrofit =
    Retrofit.Builder()
      .baseUrl(PLACEHOLDER_BASE_URL)
      .client(okHttpClient)
      .addConverterFactory(immichJson.asConverterFactory(jsonMediaType))
      .build()

  return ImmichClients(retrofit.create(ImmichApi::class.java), okHttpClient)
}

/**
 * Adds the key to every request built against [PLACEHOLDER_BASE_URL], and rewrites it to target the
 * real, user-configured server. The resolved target's path (if any, e.g. a reverse-proxy subpath
 * like `/immich/`) is prepended to the request's own path rather than replacing it, since
 * Retrofit's `@GET("api/...")` paths are already relative to the server root.
 *
 * If [ServerAccess.baseUrl] is null (not configured yet) or unparseable, the request proceeds
 * against the placeholder host, which fails as a plain [java.io.IOException] (DNS resolution
 * failure) - the same failure shape as being offline. Callers are expected to check settings before
 * issuing a request (see the watch app's ImmichRepository), so this is a defensive fallback, not
 * the primary guard.
 */
private class ServerAccessInterceptor(private val access: () -> ServerAccess) : Interceptor {
  override fun intercept(chain: Interceptor.Chain): Response {
    val current = access()
    val request =
      chain
        .request()
        .newBuilder()
        .apply { current.apiKey?.let { addHeader(API_KEY_HEADER, it) } }
        .build()
    val target = current.baseUrl?.toHttpUrlOrNull() ?: return chain.proceed(request)

    val pathPrefix = target.encodedPath.removeSuffix("/")
    val rewrittenUrl =
      request.url
        .newBuilder()
        .scheme(target.scheme)
        .host(target.host)
        .port(target.port)
        .encodedPath(pathPrefix + request.url.encodedPath)
        .build()
    return chain.proceed(request.newBuilder().url(rewrittenUrl).build())
  }
}
