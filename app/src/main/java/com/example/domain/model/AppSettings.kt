package com.example.domain.model

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val autoReconnect: Boolean = false,
    val saveConnectionHistory: Boolean = true,
    val lastHost: String = "",
    val lastPort: Int = 5555
)
