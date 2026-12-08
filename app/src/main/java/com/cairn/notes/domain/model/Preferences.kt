package com.cairn.notes.domain.model

enum class ThemePreset(val displayName: String, val supportsLight: Boolean) {
    NEUTRAL("Neutral", true),
    STONE("Stone", true),
    MATCHA("Matcha", true),
    BUTTER("Butter", true),
    GOTHIC("Gothic", false),
}

enum class DarkMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AutoLockInterval(val minutes: Long) {
    IMMEDIATELY(0),
    ONE_MINUTE(1),
    FIVE_MINUTES(5),
    FIFTEEN_MINUTES(15),
    ;

    val millis: Long get() = minutes * 60_000L

    companion object {
        fun fromMinutes(minutes: Long): AutoLockInterval =
            entries.firstOrNull { it.minutes == minutes } ?: IMMEDIATELY
    }
}

data class AppSettings(
    val themePreset: ThemePreset = ThemePreset.NEUTRAL,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val autoLock: AutoLockInterval = AutoLockInterval.IMMEDIATELY,
    val secureWindow: Boolean = true,
    val biometricEnabled: Boolean = false,
    val onboardingComplete: Boolean = false,
)
