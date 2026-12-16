package com.example.presentation.connection

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.ConnectionState
import com.example.domain.model.PairingState
import com.example.domain.model.SavedDevice
import com.example.ui.components.ConnectionStatusBadge
import com.example.ui.components.ErrorBannerCard
import com.example.ui.components.FormatUtils
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusConnectedGreen

@Composable
fun ConnectionScreen(
    onOpenAppManager: () -> Unit,
    viewModel: ConnectionViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isConnecting = state.connectionState is ConnectionState.Connecting ||
        state.connectionState is ConnectionState.AwaitingAuthorization
    val connectedDevice = (state.connectionState as? ConnectionState.Connected)?.device

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.connect_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        ConnectionStatusBadge(state = state.connectionState)
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = state.selectedTabIndex == 0,
                            onClick = { viewModel.selectTab(0) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            modifier = Modifier.testTag("tab_connect_tcp")
                        ) {
                            Text(text = stringResource(R.string.connect_tab_tcp))
                        }
                        SegmentedButton(
                            selected = state.selectedTabIndex == 1,
                            onClick = { viewModel.selectTab(1) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            modifier = Modifier.testTag("tab_wireless_pair")
                        ) {
                            Text(text = stringResource(R.string.connect_tab_pair))
                        }
                    }
                }
            }

            // Connected success quick-jump card
            if (connectedDevice != null) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = StatusConnectedGreen.copy(alpha = 0.12f)
                        ),
                        border = BorderStroke(1.dp, StatusConnectedGreen.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = StatusConnectedGreen
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = connectedDevice.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = connectedDevice.address +
                                            if (connectedDevice.isTlsConnection) " (TLS 1.3)" else " (TCP/IP)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = StatusConnectedGreen
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = onOpenAppManager,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("open_apps_after_connect_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Apps,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = stringResource(R.string.action_manage_apps))
                                }
                                OutlinedButton(
                                    onClick = viewModel::disconnect,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("disconnect_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LinkOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(text = stringResource(R.string.disconnect_btn))
                                }
                            }
                        }
                    }
                }
            }

            // Tab 0: Direct TCP/IP & Wireless Debugging Connect
            if (state.selectedTabIndex == 0) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            OutlinedTextField(
                                value = state.hostInput,
                                onValueChange = viewModel::onHostChange,
                                label = { Text(stringResource(R.string.connect_ip_label)) },
                                placeholder = { Text(stringResource(R.string.connect_ip_hint)) },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Rounded.Router, contentDescription = null)
                                },
                                singleLine = true,
                                enabled = !isConnecting,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ip_address_input")
                            )

                            OutlinedTextField(
                                value = state.portInput,
                                onValueChange = viewModel::onPortChange,
                                label = { Text(stringResource(R.string.connect_port_label)) },
                                placeholder = { Text(stringResource(R.string.connect_port_hint)) },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Rounded.Tag, contentDescription = null)
                                },
                                singleLine = true,
                                enabled = !isConnecting,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("port_input")
                            )

                            // Quick port helper chip
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AssistChip(
                                    onClick = { viewModel.onPortChange("5555") },
                                    label = { Text("TCP/IP 5555", fontFamily = MonoFontFamily) },
                                    enabled = !isConnecting
                                )
                                Text(
                                    text = "hoặc port Wireless Debugging",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Progress / Awaiting RSA Auth feedback
                            AnimatedVisibility(visible = isConnecting) {
                                val statusMsg = when (val cs = state.connectionState) {
                                    is ConnectionState.Connecting -> cs.statusMessage
                                    is ConnectionState.AwaitingAuthorization ->
                                        stringResource(R.string.connect_auth_hint)
                                    else -> ""
                                }
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.5.dp,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                        Text(
                                            text = statusMsg,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                            }

                            // Input or Connection error
                            val errorText = state.inputError
                                ?: (state.connectionState as? ConnectionState.Error)?.error?.userMessage
                            val techDetail = (state.connectionState as? ConnectionState.Error)?.error?.technicalDetail
                            if (!errorText.isNullOrBlank() && !isConnecting) {
                                ErrorBannerCard(message = errorText, technicalDetail = techDetail)
                            }

                            // Action Buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (isConnecting) {
                                    OutlinedButton(
                                        onClick = viewModel::cancelConnecting,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 50.dp)
                                            .testTag("cancel_connect_button")
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.connect_cancel_btn))
                                    }
                                } else {
                                    Button(
                                        onClick = viewModel::connect,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 50.dp)
                                            .testTag("connect_button")
                                    ) {
                                        Icon(Icons.Rounded.WifiTethering, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.connect_btn),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Tab 1: Wireless Debugging Pairing (Android 11+ SPAKE2 + TLS 1.3)
                item {
                    WirelessPairingCard(
                        host = state.pairHostInput,
                        port = state.pairPortInput,
                        code = state.pairCodeInput,
                        inputError = state.inputError,
                        pairingState = state.pairingState,
                        onHostChange = viewModel::onPairHostChange,
                        onPortChange = viewModel::onPairPortChange,
                        onCodeChange = viewModel::onPairCodeChange,
                        onPairClick = viewModel::pairWireless,
                        onSwitchToConnect = {
                            viewModel.resetPairingState()
                            viewModel.selectTab(0)
                        }
                    )
                }
            }

            // Saved Device History Section
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.connect_history_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            if (state.savedDevices.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = stringResource(R.string.connect_history_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(
                    items = state.savedDevices,
                    key = { "${it.host}:${it.port}" }
                ) { device ->
                    SavedDeviceRow(
                        device = device,
                        onSelect = { viewModel.selectSavedDevice(device, connectImmediately = false) },
                        onQuickConnect = { viewModel.selectSavedDevice(device, connectImmediately = true) },
                        onDelete = { viewModel.removeSavedDevice(device) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun WirelessPairingCard(
    host: String,
    port: String,
    code: String,
    inputError: String?,
    pairingState: PairingState,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onPairClick: () -> Unit,
    onSwitchToConnect: () -> Unit
) {
    val isPairing = pairingState is PairingState.Pairing

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.pair_guide),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            OutlinedTextField(
                value = host,
                onValueChange = onHostChange,
                label = { Text(stringResource(R.string.connect_ip_label)) },
                placeholder = { Text(stringResource(R.string.connect_ip_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Router, contentDescription = null) },
                singleLine = true,
                enabled = !isPairing,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pair_ip_input")
            )

            OutlinedTextField(
                value = port,
                onValueChange = onPortChange,
                label = { Text(stringResource(R.string.pair_port_label)) },
                placeholder = { Text("Ví dụ: 37123") },
                leadingIcon = { Icon(Icons.Rounded.Tag, contentDescription = null) },
                singleLine = true,
                enabled = !isPairing,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pair_port_input")
            )

            OutlinedTextField(
                value = code,
                onValueChange = onCodeChange,
                label = { Text(stringResource(R.string.pair_code_label)) },
                placeholder = { Text(stringResource(R.string.pair_code_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Pin, contentDescription = null) },
                singleLine = true,
                enabled = !isPairing,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pair_code_input")
            )

            when (pairingState) {
                is PairingState.Pairing -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            text = pairingState.stage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                is PairingState.Success -> {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = StatusConnectedGreen.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, StatusConnectedGreen.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = pairingState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            FilledTonalButton(
                                onClick = onSwitchToConnect,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("pair_switch_to_connect_button")
                            ) {
                                Text("Chuyển sang bước Kết nối ADB")
                            }
                        }
                    }
                }
                is PairingState.Failure -> {
                    ErrorBannerCard(
                        message = pairingState.error.userMessage,
                        technicalDetail = pairingState.error.technicalDetail
                    )
                }
                PairingState.Idle -> Unit
            }

            if (!inputError.isNullOrBlank() && pairingState !is PairingState.Failure) {
                ErrorBannerCard(message = inputError)
            }

            Button(
                onClick = onPairClick,
                enabled = !isPairing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("pair_submit_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                )
            ) {
                Icon(Icons.Rounded.PhonelinkLock, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.pair_btn),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun SavedDeviceRow(
    device: SavedDevice,
    onSelect: () -> Unit,
    onQuickConnect: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .testTag("saved_device_${device.host}_${device.port}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Devices,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = device.label.ifBlank { "${device.host}:${device.port}" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${device.host}:${device.port}" +
                        if (device.lastConnectedMillis > 0L) " • ${FormatUtils.formatTimestamp(device.lastConnectedMillis)}" else "",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalButton(
                onClick = onQuickConnect,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.connect_btn), style = MaterialTheme.typography.labelMedium)
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.connect_delete_history_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
