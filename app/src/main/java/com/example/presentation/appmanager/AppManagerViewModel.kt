package com.example.presentation.appmanager

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AdbError
import com.example.domain.model.AppFilter
import com.example.domain.model.AppInfo
import com.example.domain.model.AppSortOrder
import com.example.domain.model.AppType
import com.example.domain.model.ConnectionState
import com.example.domain.repository.DeviceRepository
import com.example.domain.usecase.GetInstalledAppsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AppManagerUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val allApps: List<AppInfo> = emptyList(),
    val filteredApps: List<AppInfo> = emptyList(),
    val searchQuery: String = "",
    val selectedFilter: AppFilter = AppFilter.ALL,
    val sortOrder: AppSortOrder = AppSortOrder.NAME_ASC,
    val isLoading: Boolean = false,
    val error: AdbError? = null
)

@HiltViewModel
class AppManagerViewModel @Inject constructor(
    private val deviceRepository: DeviceRepository,
    private val getInstalledAppsUseCase: GetInstalledAppsUseCase
) : ViewModel() {

    private val rawApps = MutableStateFlow<List<AppInfo>>(emptyList())
    private val searchQuery = MutableStateFlow("")
    private val selectedFilter = MutableStateFlow(AppFilter.ALL)
    private val sortOrder = MutableStateFlow(AppSortOrder.NAME_ASC)
    private val isLoading = MutableStateFlow(false)
    private val errorState = MutableStateFlow<AdbError?>(null)

    private data class QueryParams(
        val query: String,
        val filter: AppFilter,
        val sort: AppSortOrder
    )

    private val queryParamsFlow = combine(searchQuery, selectedFilter, sortOrder) { q, f, s ->
        QueryParams(q, f, s)
    }

    val uiState: StateFlow<AppManagerUiState> = combine(
        deviceRepository.connectionState,
        rawApps,
        queryParamsFlow,
        isLoading,
        errorState
    ) { conn, apps, params, loading, err ->
        val trimmed = params.query.trim().lowercase()
        val filtered = apps.asSequence()
            .filter { app ->
                when (params.filter) {
                    AppFilter.ALL -> true
                    AppFilter.USER -> app.appType == AppType.USER
                    AppFilter.SYSTEM -> app.appType == AppType.SYSTEM
                }
            }
            .filter { app ->
                trimmed.isEmpty() ||
                    app.appName.lowercase().contains(trimmed) ||
                    app.packageName.lowercase().contains(trimmed)
            }
            .let { seq ->
                when (params.sort) {
                    AppSortOrder.NAME_ASC -> seq.sortedBy { it.appName.lowercase() }
                    AppSortOrder.NAME_DESC -> seq.sortedByDescending { it.appName.lowercase() }
                    AppSortOrder.PACKAGE_ASC -> seq.sortedBy { it.packageName.lowercase() }
                }
            }
            .toList()

        AppManagerUiState(
            connectionState = conn,
            allApps = apps,
            filteredApps = filtered,
            searchQuery = params.query,
            selectedFilter = params.filter,
            sortOrder = params.sort,
            isLoading = loading,
            error = err
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AppManagerUiState()
    )

    init {
        viewModelScope.launch {
            deviceRepository.connectionState.collect { state ->
                if (state is ConnectionState.Connected) {
                    loadApps(forceRefresh = false)
                } else {
                    rawApps.value = emptyList()
                    errorState.value = null
                    isLoading.value = false
                }
            }
        }
    }

    fun loadApps(forceRefresh: Boolean = true) {
        if (deviceRepository.connectionState.value !is ConnectionState.Connected) return
        viewModelScope.launch {
            isLoading.value = true
            errorState.value = null
            getInstalledAppsUseCase(forceRefresh = forceRefresh).fold(
                onSuccess = { list ->
                    rawApps.value = list
                },
                onFailure = { throwable ->
                    errorState.value = deviceRepository.mapThrowableToAdbError(throwable)
                }
            )
            isLoading.value = false
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun onFilterChange(filter: AppFilter) {
        selectedFilter.value = filter
    }

    fun cycleSortOrder() {
        sortOrder.value = when (sortOrder.value) {
            AppSortOrder.NAME_ASC -> AppSortOrder.NAME_DESC
            AppSortOrder.NAME_DESC -> AppSortOrder.PACKAGE_ASC
            AppSortOrder.PACKAGE_ASC -> AppSortOrder.NAME_ASC
        }
    }
}
