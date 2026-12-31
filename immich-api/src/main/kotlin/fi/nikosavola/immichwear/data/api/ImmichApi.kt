package fi.nikosavola.immichwear.data.api

import fi.nikosavola.immichwear.data.api.dto.AlbumDto
import fi.nikosavola.immichwear.data.api.dto.ApiKeyRequest
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.data.api.dto.AssetStatsResponseDto
import fi.nikosavola.immichwear.data.api.dto.CreatedApiKey
import fi.nikosavola.immichwear.data.api.dto.MemoryDto
import fi.nikosavola.immichwear.data.api.dto.MetadataSearchRequest
import fi.nikosavola.immichwear.data.api.dto.PasswordLogin
import fi.nikosavola.immichwear.data.api.dto.SearchMetadataResponse
import fi.nikosavola.immichwear.data.api.dto.ServerPingResponse
import fi.nikosavola.immichwear.data.api.dto.ServerVersionResponse
import fi.nikosavola.immichwear.data.api.dto.SessionDto
import fi.nikosavola.immichwear.data.api.dto.SmartSearchRequest
import fi.nikosavola.immichwear.data.api.dto.UpdateAssetRequest
import fi.nikosavola.immichwear.data.api.dto.UserDto
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

private const val AUTHORIZATION = "Authorization"

// One function per endpoint is how Retrofit works.
@Suppress("ComplexInterface", "TooManyFunctions")
public interface ImmichApi {
  @GET("api/server/ping") public suspend fun ping(): ServerPingResponse

  @GET("api/server/version") public suspend fun getServerVersion(): ServerVersionResponse

  @GET("api/users/me") public suspend fun getCurrentUser(): UserDto

  @GET("api/assets/{id}") public suspend fun getAssetInfo(@Path("id") id: String): AssetDto

  @POST("api/search/metadata")
  public suspend fun searchMetadata(@Body request: MetadataSearchRequest): SearchMetadataResponse

  /** Answers 400 while the server's machine learning or its smart search is turned off. */
  @POST("api/search/smart")
  public suspend fun searchSmart(@Body request: SmartSearchRequest): SearchMetadataResponse

  /**
   * Servers before version 3 leave out the albums of others, unless [shared] is set, which gives
   * all shared albums and no others. Newer ones have no such parameter.
   */
  @GET("api/albums")
  public suspend fun getAlbums(@Query("shared") shared: Boolean? = null): List<AlbumDto>

  @GET("api/assets/statistics") public suspend fun getAssetStatistics(): AssetStatsResponseDto

  // `for` takes a plain yyyy-MM-dd date (server matches month/day across every past year), not a
  // full timestamp.
  @GET("api/memories")
  public suspend fun getMemories(@Query("for") forDate: String): List<MemoryDto>

  // Servers since version 3 don't return the assets here. They are found with searchMetadata.
  @GET("api/albums/{id}")
  public suspend fun getAlbum(
    @Path("id") id: String,
    @Query("withoutAssets") withoutAssets: Boolean? = null,
  ): AlbumDto

  @PUT("api/assets/{id}")
  public suspend fun updateAsset(@Path("id") id: String, @Body request: UpdateAssetRequest)

  /** Answers 401 to a wrong password, and also if the server has password login turned off. */
  @POST("api/auth/login") public suspend fun login(@Body request: PasswordLogin): SessionDto

  @POST("api/auth/logout") public suspend fun logout(@Header(AUTHORIZATION) authorization: String)

  /** Takes a [SessionDto.authorization], because a key can't make one with more permissions. */
  @POST("api/api-keys")
  public suspend fun createApiKey(
    @Header(AUTHORIZATION) authorization: String,
    @Body request: ApiKeyRequest,
  ): CreatedApiKey

  @DELETE("api/api-keys/{id}")
  public suspend fun deleteApiKey(
    @Header(AUTHORIZATION) authorization: String,
    @Path("id") id: String,
  )
}
