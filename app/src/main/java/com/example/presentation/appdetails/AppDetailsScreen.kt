package com.example.presentation.appdetails

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.AppType
import com.example.domain.model.UninstallResult
import com.example.ui.components.AppMonogramBadge
import com.example.ui.components.AppTypeTag
import com.example.ui.components.ErrorBannerCard
import com.example.ui.components.FormatUtils
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusConnectedGreen
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailsScreen(
    onNavigateBack: () -> Unit,
    onUninstallSuccess: () -> Unit,
    viewModel: AppDetailsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.uninstallResult) {
        if (state.uninstallResult is UninstallResult.Success) {
            delay(1_100L)
            onUninstallSuccess()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.app_details_title)) },
            navigationIcon = {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("app_details_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back_cd)
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = viewModel::loadDetails,
                    enabled = !state.isLoading && !state.isUninstalling,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.apps_refresh_cd)
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            when {
                state.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                state.error != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ErrorBannerCard(
                            message = state.error!!.userMessage,
                            technicalDetail = state.error!!.technicalDetail
                        )
                        Button(
                            onClick = viewModel::loadDetails,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.apps_retry))
                        }
                    }
                }

                state.appInfo != null -> {
                    val info = state.appInfo!!
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Header Card
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    AppMonogramBadge(
                                        appName = info.appName,
                                        packageName = info.packageName,
                                        appType = info.appType,
                                        size = 58.dp
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = info.appName,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = info.packageName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        AppTypeTag(appType = info.appType)
                                    }
                                }
                            }
                        }

                        // Uninstall status feedback
                        if (state.isUninstalling) {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        Text(
                                            text = stringResource(R.string.uninstall_in_progress),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        when (val res = state.uninstallResult) {
                            is UninstallResult.Success -> {
                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = MaterialTheme.shapes.medium,
                                        color = StatusConnectedGreen.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, StatusConnectedGreen.copy(alpha = 0.45f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = StatusConnectedGreen
                                            )
                                            Text(
                                                text = res.message,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                            is UninstallResult.Failure -> {
                                item {
                                    ErrorBannerCard(
                                        message = res.error.userMessage,
                                        technicalDetail = res.error.technicalDetail
                                    )
                                }
                            }
                            null -> Unit
                        }

                        // Metadata Card
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    DetailRow(
                                        label = stringResource(R.string.app_details_version_name),
                                        value = info.versionName.ifBlank { "Không xác định" },
                                        mono = true
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                                    DetailRow(
                                        label = stringResource(R.string.app_details_version_code),
                                        value = if (info.versionCode > 0L) info.versionCode.toString() else "Không xác định",
                                        mono = true
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                                    DetailRow(
                                        label = stringResource(R.string.app_details_size),
                                        value = FormatUtils.formatFileSize(info.apkSizeBytes),
                                        mono = true
                                    )
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                                    DetailRow(
                                        label = stringResource(R.string.app_details_type),
                                        value = if (info.appType == AppType.SYSTEM) {
                                            "Ứng dụng hệ thống (System)"
                                        } else {
                                            "Ứng dụng người dùng (User)"
                                        }
                                    )
                                    if (info.targetSdk > 0 || info.minSdk > 0) {
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                                        DetailRow(
                                            label = stringResource(R.string.app_details_sdk),
                                            value = "Target API ${info.targetSdk} / Min API ${info.minSdk}",
                                            mono = true
                                        )
                                    }
                                    if (info.installerPackage.isNotBlank()) {
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                                        DetailRow(
                                            label = stringResource(R.string.app_details_installer),
                                            value = info.installerPackage,
                                            mono = true
                                        )
                                    }
                                    if (info.apkPath.isNotBlank()) {
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                                        DetailRow(
                                            label = stringResource(R.string.app_details_apk_path),
                                            value = info.apkPath,
                                            mono = true
                                        )
                                    }
                                }
                            }
                        }

                        // System app safety notice
                        if (info.appType == AppType.SYSTEM) {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary
                                        )
                                        Text(
                                            text = stringResource(R.string.app_details_system_warning),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        // Actions
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = viewModel::openRawPackageInfo,
                                    enabled = !state.isUninstalling,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .testTag("view_package_info_button")
                                ) {
                                    Icon(Icons.Rounded.Code, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.app_details_view_package_info))
                                }

                                Button(
                                    onClick = viewModel::openUninstallConfirm,
                                    enabled = !state.isUninstalling && state.uninstallResult !is UninstallResult.Success,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .testTag("uninstall_app_button")
                                ) {
                                    Icon(Icons.Rounded.DeleteForever, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (info.appType == AppType.SYSTEM) {
                                            stringResource(R.string.app_details_uninstall_system)
                                        } else {
                                            stringResource(R.string.app_details_uninstall)
                                        },
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }

                    // Mandatory Confirmation Dialog before Uninstall
                    if (state.showUninstallConfirmDialog) {
                        AlertDialog(
                            onDismissRequest = viewModel::dismissUninstallConfirm,
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteForever,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            title = { Text(stringResource(R.string.uninstall_confirm_title)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(R.string.uninstall_confirm_message))
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = info.appName,
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Text(
                                                text = info.packageName,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (info.appType == AppType.SYSTEM) {
                                        Text(
                                            text = "Lệnh thực thi: pm uninstall --user 0 ${info.packageName}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = viewModel::confirmUninstall,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ),
                                    modifier = Modifier.testTag("confirm_uninstall_button")
                                ) {
                                    Text(stringResource(R.string.action_confirm))
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = viewModel::dismissUninstallConfirm,
                                    modifier = Modifier.testTag("cancel_uninstall_button")
                                ) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            }
                        )
                    }

                    // Modal Bottom Sheet showing raw `dumpsys package` info
                    if (state.showRawPackageSheet) {
                        ModalBottomSheet(onDismissRequest = viewModel::dismissRawPackageInfo) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.app_details_raw_info_title),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 380.dp),
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                                ) {
                                    Text(
                                        text = info.rawDumpsysExcerpt.ifBlank { "Không có dữ liệu dumpsys." },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .padding(12.dp)
                                            .verticalScroll(rememberScrollState())
                                    )
                                }
                                Button(
                                    onClick = viewModel::dismissRawPackageInfo,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text(stringResource(R.string.action_close))
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    mono: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = if (mono) {
                MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
