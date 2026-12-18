package com.cairn.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.cairn.notes.R
import com.cairn.notes.core.session.LockState
import com.cairn.notes.core.session.VaultStorageError
import com.cairn.notes.core.session.WipeTarget
import com.cairn.notes.ui.design.astryx.component.AstryxButton
import com.cairn.notes.ui.design.astryx.component.AstryxButtonVariant
import com.cairn.notes.ui.design.astryx.component.AstryxStatusDot
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxControlSize
import com.cairn.notes.ui.design.astryx.token.AstryxStatus
import com.cairn.notes.ui.navigation.CairnNavHost
import com.cairn.notes.ui.vault.VaultLockScreen

@Composable
fun CairnRoot(
    lockState: LockState,
    onRetryInit: () -> Unit = {},
    onRetryWipe: () -> Unit = {},
) {
    when (lockState) {
        LockState.Initializing -> StatusProgressScreen(stringResource(R.string.vault_initializing))
        LockState.Wiping -> StatusProgressScreen(stringResource(R.string.vault_wiping))
        is LockState.WipeIncomplete -> WipeIncompleteScreen(
            failedTargets = lockState.failedTargets,
            onRetry = onRetryWipe,
        )
        is LockState.StorageError -> VaultStorageErrorScreen(
            reason = lockState.reason,
            onRetry = onRetryInit,
        )
        LockState.NoVault, LockState.Locked -> VaultLockScreen()
        LockState.Unlocked -> CairnNavHost()
    }
}

@Composable
private fun WipeIncompleteScreen(
    failedTargets: Set<WipeTarget>,
    onRetry: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography

    val targetNames = failedTargets
        .sortedBy { it.ordinal }
        .map { target ->
            when (target) {
                WipeTarget.PREFERENCES -> stringResource(R.string.wipe_target_preferences)
                WipeTarget.BIOMETRIC_KEYS -> stringResource(R.string.wipe_target_biometric)
                WipeTarget.DATABASE -> stringResource(R.string.wipe_target_database)
                WipeTarget.CACHE -> stringResource(R.string.wipe_target_cache)
                WipeTarget.MARKER -> stringResource(R.string.wipe_target_marker)
            }
        }
        .joinToString(", ")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.backgroundBody)
            .systemBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = sizing.authMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = spacing.space6, vertical = spacing.space8),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.space4),
        ) {
            Box(
                modifier = Modifier
                    .size(sizing.fab)
                    .background(colors.errorMuted, AstryxTheme.shapes.full),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = colors.error,
                    modifier = Modifier.size(sizing.iconLg),
                )
            }
            Text(
                text = stringResource(R.string.vault_wipe_incomplete_title),
                style = typography.heading2,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.vault_wipe_incomplete_message, targetNames),
                style = typography.body,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
            AstryxButton(
                label = stringResource(R.string.common_retry),
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
                variant = AstryxButtonVariant.DESTRUCTIVE,
                size = AstryxControlSize.LARGE,
            )
        }
    }
}

@Composable
private fun VaultStorageErrorScreen(
    reason: VaultStorageError,
    onRetry: () -> Unit,
) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val sizing = AstryxTheme.sizing
    val typography = AstryxTheme.typography

    val titleRes = when (reason) {
        VaultStorageError.UNREADABLE_STORAGE -> R.string.vault_storage_unreadable_title
        VaultStorageError.CORRUPTED_METADATA -> R.string.vault_storage_corrupted_title
        VaultStorageError.DATABASE_WITHOUT_METADATA -> R.string.vault_storage_orphaned_db_title
    }
    val messageRes = when (reason) {
        VaultStorageError.UNREADABLE_STORAGE -> R.string.vault_storage_unreadable_message
        VaultStorageError.CORRUPTED_METADATA -> R.string.vault_storage_corrupted_message
        VaultStorageError.DATABASE_WITHOUT_METADATA -> R.string.vault_storage_orphaned_db_message
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.backgroundBody)
            .systemBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = sizing.authMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = spacing.space6, vertical = spacing.space8),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.space4),
        ) {
            Box(
                modifier = Modifier
                    .size(sizing.fab)
                    .background(colors.errorMuted, AstryxTheme.shapes.full),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = colors.error,
                    modifier = Modifier.size(sizing.iconLg),
                )
            }
            Text(
                text = stringResource(titleRes),
                style = typography.heading2,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(messageRes),
                style = typography.body,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
            AstryxButton(
                label = stringResource(R.string.common_retry),
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
                variant = AstryxButtonVariant.PRIMARY,
                size = AstryxControlSize.LARGE,
            )
        }
    }
}

@Composable
private fun StatusProgressScreen(message: String) {
    val colors = AstryxTheme.colors
    val spacing = AstryxTheme.spacing
    val typography = AstryxTheme.typography
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.backgroundBody),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.space4),
        ) {
            CircularProgressIndicator(
                color = colors.accent,
                modifier = Modifier.padding(spacing.space2),
            )
            Text(
                text = message,
                style = typography.body,
                color = colors.textSecondary,
            )
            AstryxStatusDot(
                status = AstryxStatus.SUCCESS,
                label = stringResource(R.string.vault_status),
            )
        }
    }
}
