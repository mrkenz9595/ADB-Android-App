package com.example.data.repository

import com.example.data.local.DataStoreManager
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val dataStoreManager: DataStoreManager
) : SettingsRepository {

    override val settings: Flow<AppSettings> = dataStoreManager.settingsFlow

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStoreManager.setThemeMode(mode)
    }

    override suspend fun setAutoReconnect(enabled: Boolean) {
        dataStoreManager.setAutoReconnect(enabled)
    }

    override suspend fun setSaveConnectionHistory(enabled: Boolean) {
        dataStoreManager.setSaveConnectionHistory(enabled)
    }

    override suspend fun clearConnectionData() {
        dataStoreManager.clearConnectionData()
    }
}
