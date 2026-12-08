package com.cairn.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.cairn.notes.R
import com.cairn.notes.core.session.LockState
import com.cairn.notes.ui.design.astryx.component.AstryxStatusDot
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.design.astryx.token.AstryxStatus
import com.cairn.notes.ui.navigation.CairnNavHost
import com.cairn.notes.ui.vault.VaultLockScreen

@Composable
fun CairnRoot(lockState: LockState) {
    when (lockState) {
        LockState.Initializing -> InitializingScreen()
        LockState.NoVault, LockState.Locked -> VaultLockScreen()
        LockState.Unlocked -> CairnNavHost()
    }
}

@Composable
private fun InitializingScreen() {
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
                text = stringResource(R.string.vault_initializing),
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
