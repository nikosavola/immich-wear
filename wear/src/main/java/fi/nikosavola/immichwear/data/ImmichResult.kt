package fi.nikosavola.immichwear.data

/** Result of a repository operation: never thrown for the expected API/network failure modes. */
sealed interface ImmichResult<out T> {
  /**
   * [fromCache] is true only for the offline-cache fallback in [ImmichRepository] - never set by a
   * real network response.
   */
  data class Success<out T>(val value: T, val fromCache: Boolean = false) : ImmichResult<T>

  data class Failure(val error: ImmichError) : ImmichResult<Nothing>
}

/** Failure reasons a repository call can return, mapped from the underlying HTTP/IO exception. */
sealed interface ImmichError {
  /** HTTP 401: the stored API key is invalid or was revoked. The UI should route to Settings. */
  data object Unauthorized : ImmichError

  /**
   * No network reachable, the server address doesn't resolve, or the request otherwise failed at
   * the transport layer.
   */
  data object Offline : ImmichError

  /** Like [Offline], for an address typed without a scheme, which only https was tried for. */
  data object NoHttps : ImmichError

  /** Any other non-2xx response, carrying the status code for diagnostics. */
  data class Http(val code: Int) : ImmichError

  /** The server's machine learning, which finds photos by a description, is turned off. */
  data object SearchTurnedOff : ImmichError

  /** The response body could not be decoded as the expected DTO shape. */
  data object ParseError : ImmichError

  /** The server URL typed in Settings doesn't parse as an http(s) address. */
  data object InvalidServerUrl : ImmichError

  /** The operation needs a configured server + API key but none is persisted yet. */
  data object NotConfigured : ImmichError
}
