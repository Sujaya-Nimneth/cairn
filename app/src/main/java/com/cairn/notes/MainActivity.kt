package com.cairn.notes

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.cairn.notes.core.session.LockState
import com.cairn.notes.core.session.VaultSession
import com.cairn.notes.domain.model.AppSettings
import com.cairn.notes.domain.model.DarkMode
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.ui.CairnRoot
import com.cairn.notes.ui.design.astryx.theme.AstryxTheme
import com.cairn.notes.ui.util.findFragmentActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var vaultSession: VaultSession

    @Inject
    lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Protect the very first frame. SecureWindowEffect adjusts the flags
        // afterwards once the user's settings have loaded.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }
        enableEdgeToEdge()
        lifecycleScope.launch { vaultSession.initialize() }

        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            val lockState by vaultSession.state.collectAsStateWithLifecycle()
            val dark = when (settings.darkMode) {
                DarkMode.SYSTEM -> isSystemInDarkTheme()
                DarkMode.LIGHT -> false
                DarkMode.DARK -> true
            }
            val effectiveDark = dark || !settings.themePreset.supportsLight
            val secure = settings.secureWindow || lockState != LockState.Unlocked

            SecureWindowEffect(secure = secure, dark = effectiveDark)

            AstryxTheme(preset = settings.themePreset, darkTheme = effectiveDark) {
                Surface(color = AstryxTheme.colors.backgroundBody) {
                    CairnRoot(
                        lockState = lockState,
                        onRetryInit = {
                            lifecycleScope.launch { vaultSession.retryInitialize() }
                        },
                        onRetryWipe = { vaultSession.startWipe() },
                    )
                }
            }
        }
    }
}

@Composable
private fun SecureWindowEffect(secure: Boolean, dark: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current

    DisposableEffect(secure) {
        val activity = context.findFragmentActivity()
        if (activity != null) {
            if (secure) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setRecentsScreenshotEnabled(!secure)
            }
        }
        onDispose { }
    }

    SideEffect {
        val activity = context.findFragmentActivity() ?: return@SideEffect
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
