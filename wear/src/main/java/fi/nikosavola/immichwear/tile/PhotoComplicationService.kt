package fi.nikosavola.immichwear.tile

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.core.content.edit
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import fi.nikosavola.immichwear.ImmichApp
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.data.ImmichError
import fi.nikosavola.immichwear.data.ImmichResult
import fi.nikosavola.immichwear.data.api.AssetThumbnailSize
import fi.nikosavola.immichwear.data.api.dto.AssetDto
import fi.nikosavola.immichwear.di.AppContainer
import fi.nikosavola.immichwear.ui.MainActivity
import fi.nikosavola.immichwear.ui.detail.photoName
import fi.nikosavola.immichwear.ui.errorMessage
import fi.nikosavola.immichwear.ui.navigation.ImmichRoutes
import fi.nikosavola.immichwear.ui.requiresReconnect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// A whole face on the largest watches.
private const val FACE_PHOTO_PX = 480
private const val SMALL_PHOTO_PX = 200

/** Puts a photo on the watch face, chosen like the one on the tile. */
class PhotoComplicationService : SuspendingComplicationDataSourceService() {
  // Whose photo each place on the watch face has.
  private val owners by lazy { getSharedPreferences("face_photo_owners", MODE_PRIVATE) }

  override fun getPreviewData(type: ComplicationType): ComplicationData? =
    data(
      type,
      Icon.createWithResource(this, R.drawable.tile_preview),
      getString(R.string.complication_label),
    )

  override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
    withContext(Dispatchers.IO) {
      photoData(
        (applicationContext as ImmichApp).appContainer,
        request.complicationType,
        request.complicationInstanceId,
      )
    }

  override fun onComplicationDeactivated(complicationInstanceId: Int) = owners.edit {
    remove("$complicationInstanceId")
  }

  // Null keeps the photo that is there, which must not be one of the last account.
  internal suspend fun photoData(
    appContainer: AppContainer,
    type: ComplicationType,
    instanceId: Int,
  ): ComplicationData? {
    val settings = appContainer.settingsStore.currentSettings()
    if (settings.serverUrl == null || settings.apiKey == null) {
      val message = getString(R.string.home_not_connected)
      return messageData(type, instanceId, message, opensSettings = true)
    }
    val picked = appContainer.repository.randomPhoto()
    val photo =
      (picked as? ImmichResult.Success)?.let {
        pictureData(appContainer, type, instanceId, it.value)
      }
    val account = "${settings.serverUrl} ${settings.email}".hashCode()
    return when {
      // Signed out while the photo loaded. That asks for another update, which has the answer.
      appContainer.settingsStore.currentSettings() != settings -> null
      photo != null -> photo.also { owners.edit { putInt("$instanceId", account) } }
      else -> errorData(type, instanceId, picked, owners.getInt("$instanceId", 0) == account)
    }
  }

  private fun errorData(
    type: ComplicationType,
    instanceId: Int,
    picked: ImmichResult<AssetDto?>,
    hasPhoto: Boolean,
  ): ComplicationData? {
    val error = (picked as? ImmichResult.Failure)?.error ?: ImmichError.Offline
    return if (hasPhoto && !requiresReconnect(error)) {
      null
    } else {
      messageData(type, instanceId, errorMessage(this, error), requiresReconnect(error))
    }
  }

  private suspend fun pictureData(
    appContainer: AppContainer,
    type: ComplicationType,
    instanceId: Int,
    photo: AssetDto?,
  ): ComplicationData? {
    if (photo == null) return messageData(type, instanceId, getString(R.string.timeline_empty))
    val picture =
      if (type == ComplicationType.PHOTO_IMAGE) {
        appContainer.loadSquare(this, photo.id, AssetThumbnailSize.PREVIEW, FACE_PHOTO_PX)
      } else {
        appContainer.loadSquare(this, photo.id, AssetThumbnailSize.THUMBNAIL, SMALL_PHOTO_PX)
      }
    return picture?.let {
      val tap = opens(instanceId, routeOf(photo))
      data(type, Icon.createWithBitmap(it), photoName(this, photo), tap)
    }
  }

  // There is only room for a picture, so the message is for screen readers and the tap explains.
  private fun messageData(
    type: ComplicationType,
    instanceId: Int,
    message: String,
    opensSettings: Boolean = false,
  ): ComplicationData? =
    data(
      type,
      Icon.createWithResource(this, R.mipmap.ic_launcher_round),
      message,
      opens(instanceId, ImmichRoutes.SETTINGS.takeIf { opensSettings }),
    )

  private fun data(
    type: ComplicationType,
    picture: Icon,
    description: String,
    tap: PendingIntent? = null,
  ): ComplicationData? {
    val text = PlainComplicationText.Builder(description).build()
    return when (type) {
      ComplicationType.PHOTO_IMAGE ->
        PhotoImageComplicationData.Builder(picture, text).setTapAction(tap).build()
      ComplicationType.SMALL_IMAGE ->
        SmallImageComplicationData.Builder(
            SmallImage.Builder(picture, SmallImageType.PHOTO).build(),
            text,
          )
          .setTapAction(tap)
          .build()
      else -> null
    }
  }

  // Extras don't tell two pending intents apart, the request code does.
  private fun opens(instanceId: Int, route: String?): PendingIntent =
    PendingIntent.getActivity(
      this,
      instanceId,
      Intent(this, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra(ImmichRoutes.EXTRA_START_DESTINATION, route),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

  companion object {
    fun requestUpdate(context: Context) {
      ComplicationDataSourceUpdateRequester.create(
          context,
          ComponentName(context, PhotoComplicationService::class.java),
        )
        .requestUpdateAll()
    }
  }
}
