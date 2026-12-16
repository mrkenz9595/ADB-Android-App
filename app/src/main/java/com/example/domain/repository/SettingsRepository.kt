package com.example.domain.repository

import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setAutoReconnect(enabled: Boolean)
    suspend fun setSaveConnectionHistory(enabled: Boolean)
    suspend fun clearConnectionData()
}
