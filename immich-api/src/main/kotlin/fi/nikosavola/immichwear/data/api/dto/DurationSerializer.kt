package fi.nikosavola.immichwear.data.api.dto

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

private val CLOCK_TIME = Regex("""(\d+):(\d+):(\d+(?:\.\d+)?)""")

/**
 * Immich 3 and later send milliseconds. Earlier servers send a text like "0:01:02.345" with every
 * asset, which is zero for a photo.
 */
internal object DurationSerializer : KSerializer<Int?> {
  private val millis = Int.serializer().nullable

  override val descriptor: SerialDescriptor = millis.descriptor

  override fun deserialize(decoder: Decoder): Int? {
    val value = (decoder as JsonDecoder).decodeJsonElement().jsonPrimitive
    return value.intOrNull ?: clockTimeMillis(value.content)
  }

  override fun serialize(encoder: Encoder, value: Int?): Unit = millis.serialize(encoder, value)
}

private fun clockTimeMillis(text: String): Int? {
  val (hours, minutes, seconds) = CLOCK_TIME.matchEntire(text)?.destructured ?: return null
  val duration = hours.toInt().hours + minutes.toInt().minutes + seconds.toDouble().seconds
  return duration.inWholeMilliseconds.toInt().takeIf { it > 0 }
}
