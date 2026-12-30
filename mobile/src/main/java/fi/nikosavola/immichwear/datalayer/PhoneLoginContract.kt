package fi.nikosavola.immichwear.datalayer

import kotlinx.serialization.Serializable

// Wire contract for the phone (:mobile) -> watch (:wear) login handoff over the Wear OS Data
// Layer. :wear has a copy of this file, which is less than a module for these few lines.
// kotlinx.serialization matches fields by name, so keep both copies in sync by hand.
const val LOGIN_REQUEST_PATH = "/immich/login/request"
const val LOGIN_RESULT_PATH = "/immich/login/result"
const val LOGIN_CAPABILITY = "immich_wear_login"

/** The [LoginResult] repeats the [id]. Null comes from an older phone app. */
@Serializable
data class LoginRequest(val serverUrl: String, val apiKey: String, val id: String? = null)

@Serializable
data class LoginResult(
  val success: Boolean,
  val errorMessage: String? = null,
  val stats: LoginStats? = null,
  val requestId: String? = null,
)

/**
 * Best-effort library counts included with a successful [LoginResult] - null if the watch's
 * follow-up stats fetch failed, which never fails the login itself.
 */
@Serializable data class LoginStats(val total: Int, val images: Int, val videos: Int)
