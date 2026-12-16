package com.example.navigation

import kotlinx.serialization.Serializable

@Serializable
data object DashboardRoute

@Serializable
data object ConnectionRoute

@Serializable
data object AppManagerRoute

@Serializable
data class AppDetailsRoute(val packageName: String)

@Serializable
data object InstallApkRoute

@Serializable
data object SettingsRoute
