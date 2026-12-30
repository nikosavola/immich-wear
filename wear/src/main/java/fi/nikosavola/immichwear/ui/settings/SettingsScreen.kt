package fi.nikosavola.immichwear.ui.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import fi.nikosavola.immichwear.BuildConfig
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.ui.ClockAtTop
import fi.nikosavola.immichwear.ui.LoadingIndicator
import fi.nikosavola.immichwear.ui.breakable
import fi.nikosavola.immichwear.ui.errorMessage
import kotlinx.coroutines.launch

// Wear OS Play Store quality guidelines direct against typing credentials on a watch; the
// "playstore" build flavor turns this off (see wear/build.gradle.kts), leaving the companion app
// as the only sign-in path, while "direct" (sideload/personal builds) keeps it available.
private const val SUPPORTS_DIRECT_WATCH_LOGIN = BuildConfig.SUPPORTS_DIRECT_WATCH_LOGIN

// False in the "fdroid" flavor, which has no Google Play Services to receive the phone's message.
private const val SUPPORTS_PHONE_LOGIN = BuildConfig.SUPPORTS_PHONE_LOGIN

private val MIN_TOUCH_TARGET = 48.dp

private val RESULT_ICON_SIZE = 48.dp

// Keeps the last button above where the round edge would cut its corners.
private val LAST_ROW_CLEARANCE = 24.dp

// Lifts the answer to where a round screen is wide enough for its lines.
private val ANSWER_CLEARANCE = 36.dp

private val FIELD_GROUP_SPACING = 16.dp
private val FIELD_HORIZONTAL_PADDING = 8.dp
private val FIELD_TEXT_PADDING = 12.dp

@Composable
fun SettingsScreen(
  viewModel: SettingsViewModel,
  onSignedIn: () -> Unit = {},
  supportsDirectLogin: Boolean = SUPPORTS_DIRECT_WATCH_LOGIN,
  supportsPhoneLogin: Boolean = SUPPORTS_PHONE_LOGIN,
  openPhoneApp: (suspend () -> Boolean)? = null,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val scrollState = rememberScrollState()

  // Hoisted above the `when` below, not remembered inside SignedOutContent: that composable is
  // torn down and rebuilt every time uiState cycles through Connecting, which would otherwise
  // wipe both fields - forcing a full retype - on every rejected connect attempt.
  val serverUrlInput = rememberTextFieldState()
  val apiKeyInput = rememberTextFieldState()

  // Otherwise a sign-out would leave the key in the field, one tap from signing back in.
  LaunchedEffect(uiState is SettingsUiState.SignedIn) {
    if (uiState is SettingsUiState.SignedIn) {
      apiKeyInput.clearText()
      apiKeyInput.undoState.clearHistory()
    }
  }

  AfterSigningIn(uiState, onSignedIn)

  // Signing in or out swaps the whole content, which starts at its top.
  LaunchedEffect(uiState::class) { scrollState.scrollTo(0) }

  ScreenScaffold(
    scrollState = scrollState,
    timeText = { ClockAtTop(scrollState) },
  ) { contentPadding ->
    Column(
      modifier =
        Modifier.fillMaxSize()
          .backClosesKeyboard()
          .verticalScroll(scrollState)
          .padding(contentPadding)
          .padding(bottom = LAST_ROW_CLEARANCE),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(FIELD_GROUP_SPACING, Alignment.CenterVertically),
    ) {
      ListHeader { Text(text = stringResource(R.string.settings_title)) }
      when (val state = uiState) {
        is SettingsUiState.Loading -> {
          LoadingIndicator()
        }
        is SettingsUiState.Connecting -> {
          LoadingIndicator()
          StatusText(R.string.settings_connecting)
        }
        is SettingsUiState.ConnectResult -> {
          ConnectResultContent(success = state.success)
        }
        is SettingsUiState.SignedIn -> {
          SignedInContent(state, onSignOut = viewModel::signOut)
        }
        is SettingsUiState.SignedOut -> {
          SignedOutContent(
            state = state,
            serverUrlInput = serverUrlInput,
            apiKeyInput = apiKeyInput,
            onConnect = viewModel::connect,
            supportsDirectLogin = supportsDirectLogin,
            supportsPhoneLogin = supportsPhoneLogin,
            openPhoneApp = openPhoneApp,
          )
        }
      }
    }
  }
}

// Not when the settings are opened by someone who is signed in.
@Composable
private fun AfterSigningIn(uiState: SettingsUiState, onSignedIn: () -> Unit) {
  var wasSignedOut by remember { mutableStateOf(false) }
  LaunchedEffect(uiState) {
    if (uiState is SettingsUiState.SignedOut) wasSignedOut = true
    if (uiState is SettingsUiState.SignedIn && wasSignedOut) onSignedIn()
  }
}

// Otherwise closing the keyboard also leaves the screen, and what was typed is gone.
@Composable
private fun Modifier.backClosesKeyboard(): Modifier {
  val focus = LocalFocusManager.current
  var typing by remember { mutableStateOf(false) }
  BackHandler(enabled = typing) { focus.clearFocus() }
  return onFocusChanged { typing = it.hasFocus }
}

@Composable
private fun SignedInContent(
  state: SettingsUiState.SignedIn,
  onSignOut: () -> Unit,
) {
  var confirmingSignOut by remember { mutableStateOf(false) }

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    val email = state.email
    if (email != null && email.isNotBlank()) {
      Text(
        text = stringResource(R.string.settings_signed_in),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        text = breakable(email),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 16.dp),
      )
    }
    Text(
      text = state.serverUrl,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      modifier = Modifier.padding(horizontal = 16.dp),
    )
  }
  FilledTonalButton(onClick = { confirmingSignOut = true }, modifier = Modifier.fillMaxWidth()) {
    Text(text = stringResource(R.string.settings_sign_out_button))
  }
  AlertDialog(
    visible = confirmingSignOut,
    onDismissRequest = { confirmingSignOut = false },
    title = { Text(text = stringResource(R.string.settings_sign_out_confirm_message)) },
    confirmButton = {
      val label = stringResource(R.string.settings_sign_out_button)
      AlertDialogDefaults.ConfirmButton(
        onClick = onSignOut,
        // Otherwise a double pinch signs out.
        gestureEnabled = false,
        colors =
          IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
          ),
      ) {
        Icon(painter = painterResource(R.drawable.ic_check), contentDescription = label)
      }
    },
  )
}

// A brief, wordless-ish confirmation after Connect resolves, before the screen moves on by itself
// (see SettingsViewModel.CONNECT_RESULT_DISPLAY_MS) - Wear OS's own system dialogs use the same
// glyph-in-a-circle pattern for a transient success/failure moment.
@Composable
private fun ConnectResultContent(success: Boolean) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Icon(
      painter = painterResource(if (success) R.drawable.ic_check else R.drawable.ic_close),
      contentDescription = null,
      tint = if (success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
      modifier = Modifier.size(RESULT_ICON_SIZE),
    )
    StatusText(if (success) R.string.settings_connect_success else R.string.settings_connect_failed)
  }
}

@Composable
private fun StatusText(@StringRes text: Int, modifier: Modifier = Modifier) {
  Text(
    text = stringResource(text),
    style = MaterialTheme.typography.titleMedium,
    textAlign = TextAlign.Center,
    modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
  )
}

@Composable
private fun SignedOutContent(
  state: SettingsUiState.SignedOut,
  serverUrlInput: TextFieldState,
  apiKeyInput: TextFieldState,
  onConnect: (serverUrl: String, apiKey: String) -> Unit,
  supportsDirectLogin: Boolean,
  supportsPhoneLogin: Boolean,
  openPhoneApp: (suspend () -> Boolean)?,
) {
  state.error?.let { error ->
    Text(
      text = errorMessage(error),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.error,
      textAlign = TextAlign.Center,
      modifier =
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics {
          liveRegion = LiveRegionMode.Polite
        },
    )
  }

  if (supportsPhoneLogin) {
    Text(
      text =
        stringResource(
          if (supportsDirectLogin) {
            R.string.settings_companion_app_hint
          } else {
            R.string.settings_companion_app_required
          },
        ),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
  }

  if (openPhoneApp != null) OpenPhoneAppButton(openPhoneApp)

  // The fields below only exist in the "direct" build flavor - see SUPPORTS_DIRECT_WATCH_LOGIN.
  if (supportsDirectLogin) {
    val isFilledIn = serverUrlInput.text.isNotBlank() && apiKeyInput.text.isNotBlank()
    val connect = { onConnect(serverUrlInput.text.toString(), apiKeyInput.text.toString()) }

    LabeledSettingsField(
      label = stringResource(R.string.settings_server_url_label),
      state = serverUrlInput,
    )

    LabeledSettingsField(
      label = stringResource(R.string.settings_api_key_label),
      state = apiKeyInput,
      isPassword = true,
      onDone = { closeKeyboard -> if (isFilledIn) connect() else closeKeyboard() },
    )

    Button(
      onClick = connect,
      modifier = Modifier.fillMaxWidth(),
      enabled = isFilledIn,
    ) {
      Text(text = stringResource(R.string.settings_connect_button))
    }
  }
}

@Composable
private fun OpenPhoneAppButton(openPhoneApp: suspend () -> Boolean) {
  val scope = rememberCoroutineScope()
  var isAsking by remember { mutableStateOf(false) }
  var hasOpened by remember { mutableStateOf<Boolean?>(null) }

  Button(
    onClick = {
      scope.launch {
        isAsking = true
        hasOpened = openPhoneApp()
        isAsking = false
      }
    },
    modifier = Modifier.fillMaxWidth(),
    enabled = !isAsking,
  ) {
    Text(
      text = stringResource(R.string.settings_open_phone_app),
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth(),
    )
  }
  hasOpened?.let {
    val requester = remember { BringIntoViewRequester() }
    // The button is at the bottom of a small screen, so the answer would be out of sight.
    LaunchedEffect(it) { requester.bringIntoView() }
    StatusText(
      if (it) R.string.settings_phone_app_opened else R.string.settings_phone_app_failed,
      Modifier.bringIntoViewRequester(requester).padding(bottom = ANSWER_CLEARANCE),
    )
  }
}

// A label above a bordered, tonal-filled BasicTextField - not a material3 text field: a watch
// gets the system IME, and Wear OS 3+ additionally offers phone remote input automatically.
// Unstyled BasicTextField draws no boundary and defaults to black text, invisible on the dark
// Wear theme, so both the fill/border and text color are supplied explicitly. The outline mirrors
// Material 3's outlined-text-field convention so this reads as an input, not a static label.
@Composable
private fun LabeledSettingsField(
  label: String,
  state: TextFieldState,
  isPassword: Boolean = false,
  onDone: KeyboardActionHandler? = null,
) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(horizontal = FIELD_HORIZONTAL_PADDING),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      // The field below says it too.
      modifier =
        Modifier.padding(horizontal = FIELD_TEXT_PADDING).semantics { hideFromAccessibility() },
    )
    // The outer Box (not the BasicTextField itself) owns the min-height: BasicTextField has no
    // decorationBox here, so it top-aligns its content rather than centering it in extra height.
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(min = MIN_TOUCH_TARGET)
          .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small)
          .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
      contentAlignment = Alignment.CenterStart,
    ) {
      val fieldModifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = FIELD_TEXT_PADDING, vertical = 10.dp)
          .semantics { contentDescription = label }
      val textStyle =
        MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
      val cursorBrush = SolidColor(MaterialTheme.colorScheme.primary)
      if (isPassword) {
        BasicSecureTextField(
          state = state,
          modifier = fieldModifier,
          textStyle = textStyle,
          keyboardOptions =
            KeyboardOptions(
              autoCorrectEnabled = false,
              keyboardType = KeyboardType.Password,
              imeAction = ImeAction.Done,
            ),
          onKeyboardAction = onDone,
          cursorBrush = cursorBrush,
        )
      } else {
        BasicTextField(
          state = state,
          modifier = fieldModifier,
          textStyle = textStyle,
          keyboardOptions =
            KeyboardOptions(
              autoCorrectEnabled = false,
              keyboardType = KeyboardType.Uri,
              // Not Next: Gboard for Wear OS carries the word it was at over into the next field.
              imeAction = ImeAction.Done,
            ),
          lineLimits = TextFieldLineLimits.SingleLine,
          cursorBrush = cursorBrush,
        )
      }
    }
  }
}
