package fi.nikosavola.immichwear.data.api.dto

import kotlinx.serialization.Serializable

@Serializable
public data class ServerVersionResponse(val major: Int, val minor: Int, val patch: Int)
