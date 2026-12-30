package fi.nikosavola.immichwear.data.api.dto

import kotlinx.serialization.Serializable

// None of these is a data class, whose toString would put a password or a key in a log.

@Serializable public class PasswordLogin(public val email: String, public val password: String)

@Serializable
public class SessionDto(private val accessToken: String) {
  /** The value of the Authorization header for requests of this session. */
  public val authorization: String
    get() = "Bearer $accessToken"
}

@Serializable
public class ApiKeyRequest(public val name: String, public val permissions: List<String>)

/** The [secret] is the key itself, which the server never shows again. */
@Serializable
public class CreatedApiKey(
  public val secret: String,
  private val id: String? = null,
  private val apiKey: ApiKeyDto? = null,
) {
  /** Servers before version 3.2 only have it in the nested object. */
  public val keyId: String?
    get() = id ?: apiKey?.id
}

@Serializable public class ApiKeyDto(public val id: String)
