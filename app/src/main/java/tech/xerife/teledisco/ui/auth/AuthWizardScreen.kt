package tech.xerife.teledisco.ui.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import tech.xerife.teledisco.R
import tech.xerife.teledisco.tdlib.AuthState
import tech.xerife.teledisco.ui.components.ConfirmDialog
import tech.xerife.teledisco.ui.theme.HeroGradientEnd
import tech.xerife.teledisco.ui.theme.HeroGradientMiddle
import tech.xerife.teledisco.ui.theme.HeroGradientStart
import kotlin.math.abs

private enum class WizardStep { CREDENTIALS, CODE, PASSWORD }

/**
 * The polished multi-step auth wizard:
 * 1) API credentials + phone  2) segmented OTP  3) conditional 2FA password.
 * `WaitTdlibParameters` → credentials are consumed automatically, so the wizard
 * only reacts to the four observable states.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthWizardScreen(
    onAuthenticated: () -> Unit,
    viewModel: AuthViewModel = viewModel(),
) {
    val authState by viewModel.authState.collectAsState()
    val errorMessageRes by viewModel.errorMessage.collectAsState()

    LaunchedEffect(authState) {
        if (authState is AuthState.Ready) onAuthenticated()
    }

    val currentStep = when (val state = authState) {
        is AuthState.WaitCode -> WizardStep.CODE
        is AuthState.WaitPassword -> WizardStep.PASSWORD
        is AuthState.Ready -> WizardStep.CREDENTIALS
        else -> WizardStep.CREDENTIALS
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        AuthHeroHeader(authState = authState)

        AnimatedContent(
            targetState = currentStep,
            transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                (slideInHorizontally { it / 2 * direction } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 2 * direction } + fadeOut())
            },
            label = "wizard-steps",
            modifier = Modifier.padding(20.dp),
        ) { step ->
            when (step) {
                WizardStep.CREDENTIALS -> CredentialsStep(
                    authState = authState,
                    viewModel = viewModel,
                )
                WizardStep.CODE -> CodeStep(viewModel = viewModel)
                WizardStep.PASSWORD -> PasswordStep(
                    passwordHint = (authState as? AuthState.WaitPassword)?.passwordHint,
                    viewModel = viewModel,
                )
            }
        }

        errorMessageRes?.let { resId ->
            ErrorBanner(
                text = stringResource(resId),
                onDismiss = viewModel::clearError,
            )
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun AuthHeroHeader(authState: AuthState) {
    val preparing = authState is AuthState.PreparingDatabase
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(HeroGradientStart, HeroGradientMiddle, HeroGradientEnd),
                ),
            )
            .padding(vertical = 36.dp, horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.auth_wizard_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                textAlign = TextAlign.Center,
            )
            if (preparing) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.auth_connecting),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            if (authState is AuthState.Ready) {
                Spacer(modifier = Modifier.height(16.dp))
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}

@Composable
private fun CredentialsStep(
    authState: AuthState,
    viewModel: AuthViewModel,
) {
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var localPhone by remember { mutableStateOf("") }
    var selectedCountry by remember { mutableStateOf(CountryCodes.all.first()) }
    var showCountryPicker by remember { mutableStateOf(false) }
    var helperExpanded by remember { mutableStateOf(false) }

    Column {
        Text(
            text = stringResource(R.string.auth_step_credentials),
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = apiId,
            onValueChange = { value -> apiId = value.filter { it.isDigit() }.take(12) },
            label = { Text(stringResource(R.string.auth_api_id_label)) },
            placeholder = { Text(stringResource(R.string.auth_api_id_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = MaterialTheme.shapes.medium,
            colors = OutlinedTextFieldDefaults.colors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = apiHash,
            onValueChange = { value -> apiHash = value.filter { !it.isWhitespace() }.take(32) },
            label = { Text(stringResource(R.string.auth_api_hash_label)) },
            placeholder = { Text(stringResource(R.string.auth_api_hash_hint)) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { showCountryPicker = true },
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(text = selectedCountry.dialCode)
            }
            Spacer(modifier = Modifier.width(10.dp))
            OutlinedTextField(
                value = localPhone,
                onValueChange = { value -> localPhone = value.filter { it.isDigit() }.take(15) },
                label = { Text(stringResource(R.string.auth_phone_label)) },
                placeholder = { Text(stringResource(R.string.auth_phone_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { helperExpanded = !helperExpanded },
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.auth_helper_title),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    val rotation by animateFloatAsState(
                        targetValue = if (helperExpanded) 90f else 0f,
                        label = "helper-chevron",
                    )
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.graphicsLayer { rotationZ = rotation },
                    )
                }
                AnimatedVisibility(visible = helperExpanded) {
                    Column(modifier = Modifier.padding(top = 8.dp)) {
                        HelperStepText(1, stringResource(R.string.auth_helper_step1))
                        HelperStepText(2, stringResource(R.string.auth_helper_step2))
                        HelperStepText(3, stringResource(R.string.auth_helper_step3))
                        HelperStepText(4, stringResource(R.string.auth_helper_step4))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.auth_credentials_encrypted_notice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(18.dp))

        val waiting = authState is AuthState.PreparingDatabase || authState is AuthState.Idle
        Button(
            onClick = {
                viewModel.submitCredentials(apiId, apiHash, selectedCountry.dialCode, localPhone)
            },
            enabled = !waiting,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (waiting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(stringResource(R.string.auth_preparing))
            } else {
                Text(stringResource(R.string.auth_send_code))
            }
        }

        if (authState is AuthState.WaitPhoneNumber) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    viewModel.submitPhone(selectedCountry.dialCode, localPhone)
                },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.auth_login))
            }
        }

        if (showCountryPicker) {
            CountryPickerDialog(
                selected = selectedCountry,
                onSelect = { country ->
                    selectedCountry = country
                    showCountryPicker = false
                },
                onDismiss = { showCountryPicker = false },
            )
        }
    }
}

@Composable
private fun HelperStepText(index: Int, text: String) {
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) {
            Text(
                text = "$index",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CountryPickerDialog(
    selected: CountryEntry,
    onSelect: (CountryEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        if (query.isBlank()) {
            CountryCodes.all
        } else {
            CountryCodes.all.filter { country ->
                country.nameAr.contains(query) ||
                    country.dialCode.contains(query) ||
                    country.iso.contains(query, ignoreCase = true)
            }
        }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.auth_select_country)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.auth_search_country)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(modifier = Modifier.height(320.dp)) {
                    items(filtered) { country ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(country) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                        ) {
                            Text(
                                text = country.nameAr,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${country.dialCode} (${country.iso})",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun CodeStep(viewModel: AuthViewModel) {
    var code by remember { mutableStateOf("") }
    var resendSeconds by remember { mutableStateOf(60) }

    LaunchedEffect(Unit) {
        while (resendSeconds > 0) {
            delay(1000)
            resendSeconds -= 1
        }
    }

    Column {
        Text(
            text = stringResource(R.string.auth_code_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.auth_code_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(24.dp))

        OtpInputField(
            code = code,
            onCodeChange = { value -> code = value },
        )

        Spacer(modifier = Modifier.height(18.dp))
        OutlinedButton(
            onClick = {
                resendSeconds = 60
                viewModel.resendCode()
            },
            enabled = resendSeconds == 0,
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(
                text = if (resendSeconds > 0) {
                    stringResource(R.string.auth_resend_in, formatCountdown(resendSeconds))
                } else {
                    stringResource(R.string.auth_resend_now)
                },
            )
        }
        Spacer(modifier = Modifier.height(18.dp))

        Button(
            onClick = { viewModel.submitCode(code) },
            enabled = code.length >= AuthViewModel.MIN_CODE_LENGTH,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text(stringResource(R.string.auth_verify))
        }
    }
}

/** Six-segment OTP field with paste support (Telegram codes are 5 digits). */
@Composable
private fun OtpInputField(
    code: String,
    onCodeChange: (String) -> Unit,
) {
    BasicTextField(
        value = code,
        onValueChange = { value ->
            onCodeChange(value.filter { it.isDigit() }.take(OTP_SEGMENTS))
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(OTP_SEGMENTS) { index ->
                    val digit = code.getOrNull(index)
                    val isCursor = index == code.length
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .background(
                                color = if (digit != null) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = MaterialTheme.shapes.medium,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (digit != null) {
                            Text(
                                text = digit.toString(),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        } else if (isCursor) {
                            Box(
                                modifier = Modifier
                                    .size(2.dp, 22.dp)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            }
        },
    )
}

private const val OTP_SEGMENTS = 6

@Composable
private fun PasswordStep(
    passwordHint: String?,
    viewModel: AuthViewModel,
) {
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    Column {
        Text(
            text = stringResource(R.string.auth_password_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.auth_password_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(20.dp))

        if (passwordHint != null) {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.auth_password_hint_label, passwordHint),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            Text(
                text = stringResource(R.string.auth_password_hint_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.auth_password_title)) },
            singleLine = true,
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) {
                            Icons.Filled.VisibilityOff
                        } else {
                            Icons.Filled.Visibility
                        },
                        contentDescription = stringResource(
                            if (passwordVisible) R.string.auth_password_hide else R.string.auth_password_show,
                        ),
                    )
                }
            },
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(18.dp))

        Button(
            onClick = { viewModel.submitPassword(password) },
            enabled = password.isNotBlank(),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text(stringResource(R.string.auth_login))
        }
    }
}

@Composable
private fun ErrorBanner(text: String, onDismiss: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clickable(onClick = onDismiss),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(14.dp),
        )
    }
}

private fun formatCountdown(seconds: Int): String {
    val safe = abs(seconds)
    val minutes = safe / 60
    val rest = safe % 60
    return String.format(java.util.Locale.US, "%02d:%02d", minutes, rest)
}
