package fi.nikosavola.immichwear.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.autofill.contentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import fi.nikosavola.immichwear.R
import fi.nikosavola.immichwear.datalayer.Credentials
import fi.nikosavola.immichwear.datalayer.LoginOutcome
import kotlinx.coroutines.flow.drop

private class SignInFields(
  val serverUrl: TextFieldState,
  val email: TextFieldState,
  val password: TextFieldState,
  val apiKey: TextFieldState,
) {
  fun areFilledIn(usesApiKey: Boolean): Boolean {
    val shown = if (usesApiKey) listOf(serverUrl, apiKey) else listOf(serverUrl, email, password)
    return shown.all { it.text.isNotBlank() }
  }

  fun credentials(usesApiKey: Boolean): Credentials =
    if (usesApiKey) {
      Credentials.ApiKey(apiKey.text.toString())
    } else {
      Credentials.Password(email.text.toString(), password.text.toString())
    }
}

@Composable
fun SignInForm(viewModel: LoginViewModel, isSending: Boolean) {
  val fields =
    SignInFields(
      serverUrl = rememberTextFieldState(),
      email = rememberTextFieldState(),
      password = viewModel.password,
      apiKey = viewModel.apiKey,
    )
  var usesApiKey by rememberSaveable { mutableStateOf(false) }

  // The first state is dropped, because after a rotation it is the result of an earlier send.
  LaunchedEffect(viewModel) {
    viewModel.uiState.drop(1).collect { state ->
      if (state is LoginUiState.Result && state.outcome is LoginOutcome.Success) {
        fields.serverUrl.clearText()
        fields.email.clearText()
      }
    }
  }

  val canSend = !isSending && fields.areFilledIn(usesApiKey)
  val send = {
    val _ = viewModel.send(fields.serverUrl.text.toString(), fields.credentials(usesApiKey))
  }
  val onDone = KeyboardActionHandler { closeKeyboard ->
    closeKeyboard()
    if (canSend) send()
  }

  OutlinedTextField(
    state = fields.serverUrl,
    label = { Text(text = stringResource(R.string.login_server_url_label)) },
    supportingText = { Text(text = stringResource(R.string.login_server_url_help)) },
    lineLimits = TextFieldLineLimits.SingleLine,
    keyboardOptions = keyboard(KeyboardType.Uri, ImeAction.Next),
    modifier = Modifier.fillMaxWidth(),
  )
  if (usesApiKey) {
    ApiKeyField(fields.apiKey, onDone)
  } else {
    PasswordFields(fields.email, fields.password, onDone)
  }

  Button(
    onClick = send,
    enabled = canSend,
    shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight),
    modifier = Modifier.fillMaxWidth().height(ButtonDefaults.MediumContainerHeight),
  ) {
    Text(
      text = stringResource(if (usesApiKey) R.string.login_send_button else R.string.login_button),
    )
  }
  TextButton(onClick = { usesApiKey = !usesApiKey }, enabled = !isSending) {
    Text(
      text =
        stringResource(if (usesApiKey) R.string.login_use_password else R.string.login_use_api_key),
    )
  }
}

@Composable
private fun PasswordFields(
  email: TextFieldState,
  password: TextFieldState,
  onDone: KeyboardActionHandler,
) {
  OutlinedTextField(
    state = email,
    label = { Text(text = stringResource(R.string.login_email_label)) },
    lineLimits = TextFieldLineLimits.SingleLine,
    keyboardOptions = keyboard(KeyboardType.Email, ImeAction.Next),
    modifier = Modifier.fillMaxWidth().contentType(ContentType.Username + ContentType.EmailAddress),
  )
  OutlinedSecureTextField(
    state = password,
    label = { Text(text = stringResource(R.string.login_password_label)) },
    supportingText = { Text(text = stringResource(R.string.login_password_help)) },
    keyboardOptions = keyboard(KeyboardType.Password, ImeAction.Done),
    onKeyboardAction = onDone,
    modifier = Modifier.fillMaxWidth().contentType(ContentType.Password),
  )
}

@Composable
private fun ApiKeyField(apiKey: TextFieldState, onDone: KeyboardActionHandler) {
  OutlinedSecureTextField(
    state = apiKey,
    label = { Text(text = stringResource(R.string.login_api_key_label)) },
    supportingText = { Text(text = stringResource(R.string.login_api_key_help)) },
    keyboardOptions = keyboard(KeyboardType.Password, ImeAction.Done),
    onKeyboardAction = onDone,
    modifier = Modifier.fillMaxWidth(),
  )
}

private fun keyboard(type: KeyboardType, action: ImeAction) =
  KeyboardOptions(keyboardType = type, autoCorrectEnabled = false, imeAction = action)
