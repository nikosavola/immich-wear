package fi.nikosavola.immichwear.data.api.dto

import kotlinx.serialization.Serializable

/** Asks for the photos that look like [query], the closest first. */
@Serializable
public data class SmartSearchRequest(
  val query: String,
  val size: Int,
  val page: Int? = null,
  // An IETF language tag of the query, for the models that know several languages.
  val language: String? = null,
)
