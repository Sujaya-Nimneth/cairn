package com.cairn.notes.ui.vault

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.notes.R
import com.cairn.notes.core.session.VaultError
import com.cairn.notes.ui.design.astryx.component.AstryxButton
import com.cairn.notes.ui.design.astryx.component.AstryxButtonVariant
import com.cairn.notes.ui.design.astryx.component.AstryxStatusDot
import com.cairn.notes.ui.design.astryx.component.AstryxTextInput
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxControlSize
import com.cairn.notes.ui.design.astryx.token.AstryxStatus
import com.cairn.notes.ui.util.findFragmentActivity

@Composable
fun VaultLockScreen(
    viewModel: VaultViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val activity = context.findFragmentActivity()

    val validationText = when (state.validationError) {
        VaultViewModel.ValidationError.TOO_SHORT -> stringResource(R.string.vault_error_too_short)
        VaultViewModel.ValidationError.MISMATCH -> stringResource(R.string.vault_error_mismatch)
        null -> null
    }
    val sessionText = when (state.error) {
        VaultError.INCORRECT_PASSPHRASE -> stringResource(R.string.vault_error_incorrect)
        VaultError.INVALID_VAULT -> stringResource(R.string.vault_error_invalid)
        VaultError.WEAK_PASSPHRASE -> stringResource(R.string.vault_error_too_short)
        VaultError.BIOMETRIC_UNAVAILABLE -> stringResource(R.string.vault_biometric_unavailable)
        VaultError.BIOMETRIC_FAILED -> stringResource(R.string.vault_error_biometric)
        VaultError.STORAGE -> stringResource(R.string.vault_error_storage)
        VaultError.LOCKED -> null
        null -> null
    }
    val errorText = validationText ?: sessionText

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.backgroundBody)
            .systemBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .widthIn(max = sizing.authMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = spacing.space6, vertical = spacing.space8),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.space4),
        ) {
            Box(
                modifier = Modifier
                    .size(sizing.fab)
                    .background(colors.accentMuted, AstryxTheme.shapes.full),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(sizing.iconLg),
                )
            }

            Text(
                text = stringResource(
                    if (state.isCreating) R.string.vault_create_title else R.string.vault_unlock_title,
                ),
                style = typography.heading1,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(
                    if (state.isCreating) R.string.vault_create_subtitle else R.string.vault_unlock_subtitle,
                ),
                style = typography.body,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )

            AstryxStatusDot(
                status = AstryxStatus.SUCCESS,
                label = stringResource(R.string.vault_status),
                modifier = Modifier.padding(top = spacing.space1),
            )

            AstryxTextInput(
                value = state.passphrase,
                onValueChange = viewModel::onPassphraseChange,
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.vault_passphrase),
                placeholder = if (state.isCreating) {
                    stringResource(R.string.vault_passphrase_hint)
                } else {
                    null
                },
                supportingText = errorText,
                isError = errorText != null,
                enabled = !state.loading,
                visualTransformation = if (state.showPassphrase) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = if (state.isCreating) ImeAction.Next else ImeAction.Done,
                ),
                trailingIcon = {
                    IconButton(onClick = viewModel::togglePassphraseVisibility) {
                        Icon(
                            imageVector = if (state.showPassphrase) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = stringResource(
                                if (state.showPassphrase) {
                                    R.string.vault_hide_passphrase
                                } else {
                                    R.string.vault_show_passphrase
                                },
                            ),
                            tint = colors.iconSecondary,
                        )
                    }
                },
            )

            if (state.isCreating) {
                AstryxTextInput(
                    value = state.confirmation,
                    onValueChange = viewModel::onConfirmationChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.vault_confirm_passphrase),
                    enabled = !state.loading,
                    visualTransformation = if (state.showPassphrase) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                )
            }

            AstryxButton(
                label = stringResource(
                    if (state.isCreating) R.string.vault_create_action else R.string.vault_unlock_action,
                ),
                onClick = {
                    keyboard?.hide()
                    viewModel.submit()
                },
                modifier = Modifier.fillMaxWidth(),
                variant = AstryxButtonVariant.PRIMARY,
                size = AstryxControlSize.LARGE,
                loading = state.loading,
                enabled = !state.loading,
            )

            if (!state.isCreating && state.biometricEnrolled && state.biometricSupported) {
                AstryxButton(
                    label = stringResource(R.string.vault_biometric_action),
                    onClick = {
                        keyboard?.hide()
                        launchBiometric(activity, context, viewModel)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    variant = AstryxButtonVariant.SECONDARY,
                    size = AstryxControlSize.LARGE,
                    enabled = !state.loading,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = null,
                            tint = colors.iconPrimary,
                            modifier = Modifier.size(sizing.iconMd),
                        )
                    },
                )
            }

            Text(
                text = stringResource(R.string.vault_no_recovery),
                style = typography.supporting,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = spacing.space2),
            )
        }
    }
}

private fun launchBiometric(
    activity: FragmentActivity?,
    context: Context,
    viewModel: VaultViewModel,
) {
    if (activity == null) {
        viewModel.onBiometricUnavailable()
        return
    }
    val cipher = viewModel.prepareBiometricCipher()
    if (cipher == null) {
        viewModel.onBiometricUnavailable()
        return
    }

    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(context),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(
                result: BiometricPrompt.AuthenticationResult,
            ) {
                val authorized = result.cryptoObject?.cipher
                if (authorized != null) {
                    viewModel.onBiometricSuccess(authorized)
                } else {
                    viewModel.onBiometricFailed()
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                ) {
                    viewModel.onBiometricFailed()
                }
            }

            override fun onAuthenticationFailed() {
                // The prompt stays open; the user can retry.
            }
        },
    )

    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(context.getString(R.string.vault_biometric_title))
        .setSubtitle(context.getString(R.string.vault_biometric_subtitle))
        .setNegativeButtonText(context.getString(R.string.common_cancel))
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .build()

    prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
}
