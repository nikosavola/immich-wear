package fi.nikosavola.immichwear.data.api

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val SCHEME_PREFIX = Regex("^[a-zA-Z][a-zA-Z0-9+.\\-]*://")

/** Without one, [normalizeServerUrl] guesses https. */
public fun hasScheme(serverUrl: String): Boolean = SCHEME_PREFIX.containsMatchIn(serverUrl.trim())

/**
 * Turns whatever a user types as the server address into the exact form [ServerAccess] expects:
 * `scheme://host[:port][/reverseProxyPrefix]/`, with any trailing `/api` suffix stripped.
 *
 * Handles the two mistakes real input reliably makes:
 * - No scheme (`myserver.local:2283`) - defaults to `https://`. A user who genuinely runs a
 *   cleartext LAN server (common for self-hosted Immich) must type `http://` explicitly; that
 *   scheme is still accepted rather than rejected, since blocking it outright would break the
 *   single most common self-hosting setup.
 * - A trailing `/api` (`https://myserver.local/api`) - Immich's own mobile app instructs users to
 *   enter the URL *including* `/api`, so this is the highest-frequency first-run failure if left
 *   unhandled. [ImmichApi] paths already start with `api/`, so a stored `/api` prefix would double
 *   up to `/api/api/...`.
 *
 * Returns null for blank input or anything that doesn't parse as an http(s) URL.
 */
public fun normalizeServerUrl(rawInput: String): String? {
  val trimmed = rawInput.trim()
  if (trimmed.isEmpty()) return null

  val withScheme = if (hasScheme(trimmed)) trimmed else "https://$trimmed"
  return withScheme
    .toHttpUrlOrNull()
    ?.takeIf { it.scheme == "http" || it.scheme == "https" }
    ?.let { url ->
      val prefixPath = url.encodedPath.removeSuffix("/").removeSuffix("/api")
      url.newBuilder().encodedPath("$prefixPath/").query(null).fragment(null).build().toString()
    }
}
