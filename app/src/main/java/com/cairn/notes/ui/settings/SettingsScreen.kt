package com.cairn.notes.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.notes.R
import com.cairn.notes.core.crypto.VaultCrypto
import com.cairn.notes.domain.model.AutoLockInterval
import com.cairn.notes.domain.model.DarkMode
import com.cairn.notes.domain.model.ThemePreset
import com.cairn.notes.domain.repository.BackupImportMode
import com.cairn.notes.ui.components.CairnConfirmDialog
import com.cairn.notes.ui.design.astryx.component.AstryxButton
import com.cairn.notes.ui.design.astryx.component.AstryxButtonVariant
import com.cairn.notes.ui.design.astryx.component.AstryxChip
import com.cairn.notes.ui.design.astryx.component.AstryxDivider
import com.cairn.notes.ui.design.astryx.component.AstryxIconButton
import com.cairn.notes.ui.design.astryx.component.AstryxSectionHeader
import com.cairn.notes.ui.design.astryx.component.AstryxStatusDot
import com.cairn.notes.ui.design.astryx.component.AstryxSwitch
import com.cairn.notes.ui.design.astryx.component.AstryxTextInput
import com.cairn.notes.ui.design.astryx.component.AstryxTopBar
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.theme.AstryxThemes
import com.cairn.notes.ui.design.astryx.token.AstryxStatus
import com.cairn.notes.ui.util.findFragmentActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val context = LocalContext.current
    val activity = context.findFragmentActivity()
    val isDark = AstryxTheme.isDark
    val dateStamp = remember {
        SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    }

    var pendingEncryptedExport by remember { mutableStateOf<Uri?>(null) }
    var pendingPlaintextExport by remember { mutableStateOf<PendingPlaintextExport?>(null) }
    var pendingEncryptedImport by remember { mutableStateOf<Uri?>(null) }
    var showExportPassphrase by remember { mutableStateOf(false) }
    var showImportPassphrase by remember { mutableStateOf(false) }
    var showRecoveryPassphrase by remember { mutableStateOf(false) }
    var showChangePassphrase by remember { mutableStateOf(false) }
    var wipeConfirmation by remember { mutableStateOf("") }

    val encryptedExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        viewModel.endExternalFlow()
        if (uri != null) {
            pendingEncryptedExport = uri
            showExportPassphrase = true
        }
    }
    val jsonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        viewModel.endExternalFlow()
        if (uri != null) viewModel.exportJson(uri)
    }
    val markdownExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        viewModel.endExternalFlow()
        if (uri != null) viewModel.exportMarkdown(uri)
    }
    val encryptedImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        viewModel.endExternalFlow()
        if (uri != null) {
            pendingEncryptedImport = uri
            showImportPassphrase = true
        }
    }
    val plaintextImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        viewModel.endExternalFlow()
        if (uri != null) viewModel.importPlaintext(uri)
    }

    val launchFilePicker: (() -> Unit) -> Unit = { action ->
        try {
            viewModel.beginExternalFlow()
            action()
        } catch (error: ActivityNotFoundException) {
            viewModel.onFilePickerUnavailable()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.backgroundBody),
    ) {
        AstryxTopBar(
            title = stringResource(R.string.settings_title),
            navigationIcon = {
                AstryxIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onBack,
                )
            },
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = sizing.editorMaxWidth)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = spacing.space10),
            ) {
                Column(
                    modifier = Modifier.padding(
                        horizontal = spacing.gutter,
                        vertical = spacing.space2,
                    ),
                    verticalArrangement = Arrangement.spacedBy(spacing.space1),
                ) {
                    AstryxStatusDot(
                        status = AstryxStatus.SUCCESS,
                        label = stringResource(R.string.settings_status_encrypted),
                    )
                    AstryxStatusDot(
                        status = AstryxStatus.NEUTRAL,
                        label = stringResource(R.string.settings_status_no_network),
                    )
                }

                AstryxSectionHeader(title = stringResource(R.string.settings_appearance))

                Text(
                    text = stringResource(R.string.settings_theme),
                    style = typography.label,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(
                        start = spacing.space4,
                        end = spacing.space4,
                        top = spacing.space2,
                    ),
                )
                Text(
                    text = stringResource(R.string.settings_theme_supporting),
                    style = typography.supporting,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(
                        start = spacing.space4,
                        end = spacing.space4,
                        bottom = spacing.space1,
                    ),
                )
                ThemePresetSelector(
                    selected = state.settings.themePreset,
                    isDark = isDark,
                    onSelect = viewModel::setThemePreset,
                )

                AstryxDivider(
                    modifier = Modifier.padding(
                        horizontal = spacing.space4,
                        vertical = spacing.space2,
                    ),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.space4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.space3),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DarkMode,
                        contentDescription = null,
                        tint = colors.iconSecondary,
                        modifier = Modifier.size(sizing.iconMd),
                    )
                    Text(
                        text = stringResource(R.string.settings_dark_mode),
                        style = typography.label,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = spacing.space4, vertical = spacing.space2),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    DarkMode.entries.forEach { mode ->
                        AstryxChip(
                            label = stringResource(mode.labelRes()),
                            selected = state.settings.darkMode == mode,
                            onClick = { viewModel.setDarkMode(mode) },
                            enabled = state.settings.themePreset.supportsLight,
                        )
                    }
                }
                if (!state.settings.themePreset.supportsLight) {
                    Text(
                        text = stringResource(R.string.settings_gothic_dark_only),
                        style = typography.supporting,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(
                            start = spacing.space4,
                            end = spacing.space4,
                            bottom = spacing.space2,
                        ),
                    )
                }

                AstryxSectionHeader(title = stringResource(R.string.settings_privacy))

                SettingsSwitchRow(
                    icon = Icons.Outlined.Security,
                    title = stringResource(R.string.settings_secure_window),
                    supporting = stringResource(R.string.settings_secure_window_supporting),
                    checked = state.settings.secureWindow,
                    onCheckedChange = viewModel::setSecureWindow,
                )

                SettingsLabel(
                    icon = Icons.Outlined.Timer,
                    title = stringResource(R.string.settings_auto_lock),
                    supporting = stringResource(R.string.settings_auto_lock_supporting),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = spacing.space4, vertical = spacing.space2),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    AutoLockInterval.entries.forEach { interval ->
                        AstryxChip(
                            label = stringResource(interval.labelRes()),
                            selected = state.settings.autoLock == interval,
                            onClick = { viewModel.setAutoLock(interval) },
                        )
                    }
                }

                SettingsSwitchRow(
                    icon = Icons.Outlined.Fingerprint,
                    title = stringResource(R.string.settings_biometric),
                    supporting = if (state.biometricSupported) {
                        stringResource(R.string.settings_biometric_supporting)
                    } else {
                        stringResource(R.string.settings_biometric_unavailable)
                    },
                    checked = state.biometricEnrolled,
                    enabled = state.biometricSupported && !state.working,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val cipher = viewModel.prepareBiometricEnrollmentCipher()
                            if (cipher == null) {
                                viewModel.onBiometricUnavailable()
                            } else {
                                launchBiometricEnrollment(
                                    activity = activity,
                                    context = context,
                                    cipher = cipher,
                                    viewModel = viewModel,
                                )
                            }
                        } else {
                            viewModel.disableBiometric()
                        }
                    },
                )

                SettingsActionRow(
                    icon = Icons.Outlined.Key,
                    title = stringResource(R.string.settings_change_passphrase),
                    supporting = stringResource(R.string.settings_change_passphrase_supporting),
                    onClick = {
                        viewModel.clearMessage()
                        showChangePassphrase = true
                    },
                )

                SettingsActionRow(
                    icon = Icons.Outlined.Lock,
                    title = stringResource(R.string.settings_lock_now),
                    supporting = stringResource(R.string.settings_lock_now_supporting),
                    onClick = viewModel::lockNow,
                )

                AstryxSectionHeader(title = stringResource(R.string.settings_backup))

                if (state.working) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.space4, vertical = spacing.space2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.space3),
                    ) {
                        CircularProgressIndicator(
                            color = colors.accent,
                            strokeWidth = sizing.border * 2,
                            modifier = Modifier.size(sizing.iconMd),
                        )
                        Text(
                            text = stringResource(R.string.common_working),
                            style = typography.supporting,
                            color = colors.textSecondary,
                        )
                    }
                }

                state.message?.let { message ->
                    val text = message.text()
                    val isSuccess = message.isSuccess()
                    AstryxStatusDot(
                        status = if (isSuccess) AstryxStatus.SUCCESS else AstryxStatus.ERROR,
                        label = text,
                        labelColor = if (isSuccess) colors.textSuccess else colors.textError,
                        modifier = Modifier.padding(
                            horizontal = spacing.space4,
                            vertical = spacing.space2,
                        ),
                    )
                }

                SettingsActionRow(
                    icon = Icons.Outlined.FileDownload,
                    title = stringResource(R.string.settings_export_encrypted),
                    supporting = stringResource(R.string.settings_export_encrypted_supporting),
                    onClick = {
                        viewModel.clearMessage()
                        launchFilePicker {
                            encryptedExportLauncher.launch("cairn-backup-$dateStamp.enc.json")
                        }
                    },
                )
                SettingsActionRow(
                    icon = Icons.Outlined.Description,
                    title = stringResource(R.string.settings_export_json),
                    supporting = stringResource(R.string.settings_export_json_supporting),
                    onClick = {
                        viewModel.clearMessage()
                        pendingPlaintextExport = PendingPlaintextExport.JSON
                    },
                )
                SettingsActionRow(
                    icon = Icons.Outlined.Archive,
                    title = stringResource(R.string.settings_export_markdown),
                    supporting = stringResource(R.string.settings_export_markdown_supporting),
                    onClick = {
                        viewModel.clearMessage()
                        pendingPlaintextExport = PendingPlaintextExport.MARKDOWN_ZIP
                    },
                )
                SettingsActionRow(
                    icon = Icons.Outlined.FileUpload,
                    title = stringResource(R.string.settings_import_encrypted),
                    supporting = stringResource(R.string.settings_export_encrypted_supporting),
                    onClick = {
                        viewModel.clearMessage()
                        launchFilePicker {
                            encryptedImportLauncher.launch(
                                arrayOf("application/json", "application/octet-stream"),
                            )
                        }
                    },
                )
                SettingsActionRow(
                    icon = Icons.Outlined.FileUpload,
                    title = stringResource(R.string.settings_import_plaintext),
                    supporting = stringResource(R.string.settings_export_json_supporting),
                    onClick = {
                        viewModel.clearMessage()
                        launchFilePicker {
                            plaintextImportLauncher.launch(
                                arrayOf(
                                    "application/json",
                                    "application/zip",
                                    "application/octet-stream",
                                    "text/plain",
                                ),
                            )
                        }
                    },
                )

                AstryxSectionHeader(title = stringResource(R.string.settings_danger))

                SettingsActionRow(
                    icon = Icons.Outlined.DeleteForever,
                    title = stringResource(R.string.settings_wipe),
                    supporting = stringResource(R.string.settings_wipe_supporting),
                    onClick = viewModel::requestWipe,
                    destructive = true,
                )

                AstryxSectionHeader(title = stringResource(R.string.settings_about))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.space4, vertical = spacing.space2),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space3),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = colors.iconSecondary,
                        modifier = Modifier.size(sizing.iconMd),
                    )
                    Text(
                        text = stringResource(R.string.settings_about_text),
                        style = typography.supporting,
                        color = colors.textSecondary,
                    )
                }

                Spacer(Modifier.height(spacing.space4))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.space4),
                    horizontalArrangement = Arrangement.spacedBy(spacing.space2),
                ) {
                    AstryxButton(
                        label = stringResource(R.string.settings_lock_now),
                        onClick = viewModel::lockNow,
                        variant = AstryxButtonVariant.SECONDARY,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = colors.iconPrimary,
                                modifier = Modifier.size(sizing.iconMd),
                            )
                        },
                    )
                }
            }
        }
    }

    if (showExportPassphrase) {
        BackupPassphraseDialog(
            title = stringResource(R.string.settings_backup_passphrase_title),
            confirmLabel = stringResource(R.string.settings_export_action),
            requireConfirmation = true,
            onDismiss = {
                showExportPassphrase = false
                pendingEncryptedExport = null
            },
            onConfirm = { passphrase ->
                pendingEncryptedExport?.let { uri ->
                    viewModel.exportEncrypted(uri, passphrase)
                }
                showExportPassphrase = false
                pendingEncryptedExport = null
            },
        )
    }

    if (showChangePassphrase) {
        ChangePassphraseDialog(
            onDismiss = { showChangePassphrase = false },
            onConfirm = { current, newPassphrase ->
                viewModel.changePassphrase(current, newPassphrase)
                showChangePassphrase = false
            },
        )
    }

    if (showImportPassphrase) {
        BackupPassphraseDialog(
            title = stringResource(R.string.settings_import_passphrase_title),
            confirmLabel = stringResource(R.string.settings_import_action),
            requireConfirmation = false,
            onDismiss = {
                showImportPassphrase = false
                pendingEncryptedImport = null
            },
            onConfirm = { passphrase ->
                pendingEncryptedImport?.let { uri ->
                    viewModel.importEncrypted(uri, passphrase)
                }
                showImportPassphrase = false
                pendingEncryptedImport = null
            },
        )
    }

    pendingPlaintextExport?.let { target ->
        val messageRes = when (target) {
            PendingPlaintextExport.JSON -> R.string.settings_plaintext_warning_message
            PendingPlaintextExport.MARKDOWN_ZIP -> R.string.settings_plaintext_markdown_warning_message
        }
        CairnConfirmDialog(
            title = stringResource(R.string.settings_plaintext_warning_title),
            message = stringResource(messageRes),
            confirmLabel = stringResource(R.string.settings_plaintext_export_action),
            onConfirm = {
                pendingPlaintextExport = null
                launchFilePicker {
                    when (target) {
                        PendingPlaintextExport.JSON ->
                            jsonExportLauncher.launch("cairn-backup-$dateStamp.json")
                        PendingPlaintextExport.MARKDOWN_ZIP ->
                            markdownExportLauncher.launch("cairn-notes-$dateStamp.zip")
                    }
                }
            },
            onDismiss = {
                pendingPlaintextExport = null
            },
            destructive = true,
        )
    }

    state.pendingOversizedImport?.let { pending ->
        if (!showRecoveryPassphrase) {
            CairnConfirmDialog(
                title = stringResource(R.string.settings_import_recovery_title),
                message = stringResource(R.string.settings_import_recovery_message),
                confirmLabel = stringResource(R.string.settings_import_recovery_action),
                onConfirm = {
                    if (pending.mode == BackupImportMode.ENCRYPTED) {
                        showRecoveryPassphrase = true
                    } else {
                        viewModel.confirmOversizedRecovery(passphrase = null)
                    }
                },
                onDismiss = viewModel::dismissOversizedRecovery,
            )
        }
    }

    if (showRecoveryPassphrase) {
        BackupPassphraseDialog(
            title = stringResource(R.string.settings_import_passphrase_title),
            confirmLabel = stringResource(R.string.settings_import_recovery_action),
            requireConfirmation = false,
            onDismiss = {
                showRecoveryPassphrase = false
                viewModel.dismissOversizedRecovery()
            },
            onConfirm = { passphrase ->
                showRecoveryPassphrase = false
                viewModel.confirmOversizedRecovery(passphrase)
            },
        )
    }

    if (state.showWipeDialog) {
        CairnConfirmDialog(
            title = stringResource(R.string.settings_wipe_title),
            message = stringResource(R.string.settings_wipe_message),
            confirmLabel = stringResource(R.string.settings_wipe_action),
            onConfirm = {
                viewModel.wipe(wipeConfirmation)
                wipeConfirmation = ""
            },
            onDismiss = {
                viewModel.cancelWipe()
                wipeConfirmation = ""
            },
            destructive = true,
            confirmEnabled = wipeConfirmation == "WIPE",
            extraContent = {
                AstryxTextInput(
                    value = wipeConfirmation,
                    onValueChange = { wipeConfirmation = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = stringResource(R.string.settings_wipe_confirm_hint),
                    singleLine = true,
                )
            },
        )
    }
}

@Composable
private fun ThemePresetSelector(
    selected: ThemePreset,
    isDark: Boolean,
    onSelect: (ThemePreset) -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography

    Column {
        ThemePreset.entries.forEach { preset ->
            val preview = AstryxThemes.colors(
                preset = preset,
                dark = isDark || !preset.supportsLight,
            )
            val interaction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.space2)
                    .clip(shapes.control)
                    .selectable(
                        selected = selected == preset,
                        interactionSource = interaction,
                        indication = ripple(color = colors.accent),
                        role = androidx.compose.ui.semantics.Role.RadioButton,
                        onClick = { onSelect(preset) },
                    )
                    .heightIn(min = sizing.touchTarget)
                    .padding(horizontal = spacing.space2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.space3),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.space1)) {
                    listOf(
                        preview.backgroundBody,
                        preview.accent,
                        preview.textPrimary,
                    ).forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .size(sizing.iconSm)
                                .clip(CircleShape)
                                .background(swatch, CircleShape)
                                .border(
                                    AstryxTheme.sizing.border,
                                    preview.borderEmphasized,
                                    CircleShape,
                                ),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preset.displayName,
                        style = typography.label,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!preset.supportsLight) {
                        Text(
                            text = stringResource(R.string.settings_gothic_dark_only),
                            style = typography.supporting,
                            color = colors.textSecondary,
                        )
                    }
                }
                if (selected == preset) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(sizing.iconMd),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsLabel(
    icon: ImageVector,
    title: String,
    supporting: String,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.space4, vertical = spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(spacing.space3),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.iconSecondary,
            modifier = Modifier.size(sizing.iconMd),
        )
        Column {
            Text(text = title, style = typography.label, color = colors.textPrimary)
            Text(text = supporting, style = typography.supporting, color = colors.textSecondary)
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    supporting: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = sizing.touchTarget)
            .padding(horizontal = spacing.space4, vertical = spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.iconSecondary else colors.iconDisabled,
            modifier = Modifier.size(sizing.iconMd),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = typography.label,
                color = if (enabled) colors.textPrimary else colors.textDisabled,
            )
            Text(
                text = supporting,
                style = typography.supporting,
                color = colors.textSecondary,
            )
        }
        AstryxSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    supporting: String,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val shapes = AstryxTheme.shapes
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography
    val interaction = remember { MutableInteractionSource() }
    val tint = if (destructive) colors.error else colors.iconSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.space2)
            .clip(shapes.control)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = if (destructive) colors.error else colors.accent),
                role = androidx.compose.ui.semantics.Role.Button,
                onClick = onClick,
            )
            .heightIn(min = sizing.touchTarget)
            .padding(horizontal = spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(sizing.iconMd),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = typography.label,
                color = if (destructive) colors.error else colors.textPrimary,
            )
            Text(
                text = supporting,
                style = typography.supporting,
                color = colors.textSecondary,
            )
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = colors.iconSecondary,
            modifier = Modifier.size(sizing.iconMd),
        )
    }
}

@Composable
private fun ChangePassphraseDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var current by remember { mutableStateOf("") }
    var newPassphrase by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val tooShort = stringResource(R.string.vault_error_too_short)
    val mismatch = stringResource(R.string.vault_error_mismatch)

    val clearAndDismiss = {
        current = ""
        newPassphrase = ""
        confirmation = ""
        error = null
        onDismiss()
    }

    CairnConfirmDialog(
        title = stringResource(R.string.settings_change_passphrase_title),
        message = stringResource(R.string.settings_change_passphrase_supporting),
        confirmLabel = stringResource(R.string.settings_change_passphrase_action),
        onConfirm = {
            when {
                newPassphrase.length < VaultCrypto.MIN_PASSPHRASE_LENGTH -> error = tooShort
                newPassphrase != confirmation -> error = mismatch
                else -> {
                    val submittedCurrent = current
                    val submittedNew = newPassphrase
                    current = ""
                    newPassphrase = ""
                    confirmation = ""
                    error = null
                    onConfirm(submittedCurrent, submittedNew)
                }
            }
        },
        onDismiss = clearAndDismiss,
        confirmEnabled = current.isNotBlank() &&
            newPassphrase.isNotBlank() &&
            confirmation.isNotBlank(),
        extraContent = {
            Column(verticalArrangement = Arrangement.spacedBy(AstryxTheme.spacing.space2)) {
                AstryxTextInput(
                    value = current,
                    onValueChange = {
                        current = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.settings_change_passphrase_current),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                AstryxTextInput(
                    value = newPassphrase,
                    onValueChange = {
                        newPassphrase = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.settings_change_passphrase_new),
                    supportingText = error,
                    isError = error != null,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                AstryxTextInput(
                    value = confirmation,
                    onValueChange = {
                        confirmation = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.settings_change_passphrase_confirm),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
    )
}

@Composable
private fun BackupPassphraseDialog(
    title: String,
    confirmLabel: String,
    requireConfirmation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val tooShort = stringResource(R.string.vault_error_too_short)
    val mismatch = stringResource(R.string.vault_error_mismatch)

    CairnConfirmDialog(
        title = title,
        message = stringResource(R.string.settings_backup_passphrase_supporting),
        confirmLabel = confirmLabel,
        onConfirm = {
            when {
                passphrase.length < 8 -> error = tooShort
                requireConfirmation && passphrase != confirmation -> error = mismatch
                else -> {
                    onConfirm(passphrase)
                    passphrase = ""
                    confirmation = ""
                }
            }
        },
        onDismiss = {
            passphrase = ""
            confirmation = ""
            onDismiss()
        },
        confirmEnabled = passphrase.isNotBlank() &&
            (!requireConfirmation || confirmation.isNotBlank()),
        extraContent = {
            Column(verticalArrangement = Arrangement.spacedBy(AstryxTheme.spacing.space2)) {
                AstryxTextInput(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.vault_passphrase),
                    supportingText = error,
                    isError = error != null,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (requireConfirmation) {
                    AstryxTextInput(
                        value = confirmation,
                        onValueChange = {
                            confirmation = it
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.vault_confirm_passphrase),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
            }
        },
    )
}

@Composable
private fun SettingsViewModel.Message.text(): String = when (this) {
    SettingsViewModel.Message.ExportSuccess -> stringResource(R.string.settings_export_success)
    SettingsViewModel.Message.ExportTooLarge -> stringResource(R.string.settings_export_too_large)
    SettingsViewModel.Message.ExportFailed -> stringResource(R.string.settings_export_failed)
    is SettingsViewModel.Message.ImportSuccess -> stringResource(
        R.string.settings_import_summary,
        inserted,
        updated,
        skipped,
        pluralStringResource(R.plurals.settings_import_labels, labels, labels),
    )
    SettingsViewModel.Message.DecryptFailed -> stringResource(R.string.settings_import_decrypt_failed)
    SettingsViewModel.Message.FormatMismatch -> stringResource(R.string.settings_import_format_mismatch)
    SettingsViewModel.Message.InvalidBackup -> stringResource(R.string.settings_import_invalid)
    SettingsViewModel.Message.UnsupportedVersion -> stringResource(R.string.settings_import_unsupported)
    SettingsViewModel.Message.ImportTooLarge -> stringResource(R.string.settings_import_too_large)
    SettingsViewModel.Message.ImportIo -> stringResource(R.string.settings_import_io)
    SettingsViewModel.Message.ImportFailed -> stringResource(R.string.settings_import_failed)
    SettingsViewModel.Message.FilePickerUnavailable -> stringResource(R.string.settings_file_picker_unavailable)
    SettingsViewModel.Message.BiometricFailed -> stringResource(R.string.vault_error_biometric)
    SettingsViewModel.Message.PassphraseChanged ->
        stringResource(R.string.settings_change_passphrase_success)
    SettingsViewModel.Message.PassphraseTooShort -> stringResource(R.string.vault_error_too_short)
    SettingsViewModel.Message.CurrentPassphraseIncorrect ->
        stringResource(R.string.settings_change_passphrase_incorrect)
    SettingsViewModel.Message.PassphraseChangeFailed ->
        stringResource(R.string.settings_change_passphrase_failed)
}

private fun SettingsViewModel.Message.isSuccess(): Boolean = when (this) {
    SettingsViewModel.Message.ExportSuccess,
    is SettingsViewModel.Message.ImportSuccess,
    SettingsViewModel.Message.PassphraseChanged,
    -> true
    else -> false
}

private fun DarkMode.labelRes(): Int = when (this) {
    DarkMode.SYSTEM -> R.string.settings_system
    DarkMode.LIGHT -> R.string.settings_light
    DarkMode.DARK -> R.string.settings_dark
}

private fun AutoLockInterval.labelRes(): Int = when (this) {
    AutoLockInterval.IMMEDIATELY -> R.string.settings_immediately
    AutoLockInterval.ONE_MINUTE -> R.string.settings_one_minute
    AutoLockInterval.FIVE_MINUTES -> R.string.settings_five_minutes
    AutoLockInterval.FIFTEEN_MINUTES -> R.string.settings_fifteen_minutes
}

private enum class PendingPlaintextExport {
    JSON,
    MARKDOWN_ZIP,
}

private fun launchBiometricEnrollment(
    activity: FragmentActivity?,
    context: Context,
    cipher: Cipher,
    viewModel: SettingsViewModel,
) {
    viewModel.beginExternalFlow()
    if (activity == null) {
        viewModel.endExternalFlow()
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
                viewModel.endExternalFlow()
                val authorized = result.cryptoObject?.cipher
                if (authorized != null) {
                    viewModel.onBiometricEnrollmentSuccess(authorized)
                } else {
                    viewModel.onBiometricEnrollmentFailed()
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                viewModel.endExternalFlow()
                viewModel.onBiometricEnrollmentFailed()
            }

            override fun onAuthenticationFailed() {
                // Keep the prompt open for another attempt.
            }
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(context.getString(R.string.settings_biometric))
        .setSubtitle(context.getString(R.string.settings_biometric_supporting))
        .setNegativeButtonText(context.getString(R.string.common_cancel))
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .build()
    prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
}
