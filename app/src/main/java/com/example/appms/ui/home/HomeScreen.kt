package com.example.appms.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.appms.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenDeviceSettings: () -> Unit,
    onLogout: () -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    val transmission by viewModel.transmissionMessage.collectAsState()
    val dataPreview by viewModel.dataPreview.collectAsState()
    val patientId by viewModel.patientIdInput.collectAsState()
    val pending by viewModel.currentPending.collectAsState()

    var transportDebugExpanded by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(ui.toast) {
        val t = ui.toast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(t)
        viewModel.dismissToast()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.main_title)) },
                actions = {
                    TextButton(onClick = { viewModel.logout(onLogout) }) {
                        Text(stringResource(R.string.logout))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(onClick = onOpenDeviceSettings) {
                Text(
                    text = stringResource(R.string.device_config_fab),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 88.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "机构名称：${ui.organizationName.ifBlank { "未设置" }}",
                    style = MaterialTheme.typography.titleMedium
                )

                OutlinedTextField(
                    value = patientId,
                    onValueChange = viewModel::onPatientIdInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.patient_id_field)) },
                    singleLine = true,
                    enabled = !ui.uploadBusy && pending != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                )

                Button(
                    onClick = { viewModel.confirmUpload() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !ui.uploadBusy && pending != null
                ) {
                    Text(stringResource(R.string.confirm_upload_main))
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.data_transmission_box_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = when {
                                transmission.isNotEmpty() -> transmission
                                ui.currentDevice().supportsSerialTransport && !ui.usbConnected ->
                                    stringResource(R.string.please_connect_usb_line)
                                else -> stringResource(R.string.data_transmission_idle)
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (dataPreview.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = dataPreview,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                    )
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { transportDebugExpanded = !transportDebugExpanded }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.transport_debug_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = if (transportDebugExpanded) {
                                    stringResource(R.string.transport_debug_collapse)
                                } else {
                                    stringResource(R.string.transport_debug_expand)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        AnimatedVisibility(visible = transportDebugExpanded) {
                            Column(
                                modifier = Modifier.padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    bottom = 16.dp
                                )
                            ) {
                        Text(
                            text = stringResource(
                                R.string.transport_debug_config,
                                ui.currentDevice().brand,
                                ui.currentDevice().model,
                                ui.baudRate,
                                ui.dataBits,
                                ui.parityName,
                                ui.stopBits
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.transport_debug_control_line, ui.controlLineMode),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "串口后端：${ui.serialBackend}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.transport_debug_connection,
                                if (ui.usbConnected) "已连接" else "未连接",
                                if (ui.tcpConnected) "已连接" else "未连接"
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.transport_debug_counter,
                                ui.receivedBytes,
                                ui.receivedFrames
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.transport_debug_usb_permission, ui.usbPermissionState),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (ui.usbDeviceName.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.transport_debug_usb_device, ui.usbDeviceName),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (ui.usbVidPid.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.transport_debug_usb_vidpid, ui.usbVidPid),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (ui.usbDriverName.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.transport_debug_usb_driver, ui.usbDriverName),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.transport_debug_status, ui.transportStatus),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (ui.lastRawChunk.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.transport_debug_last_chunk, ui.lastRawChunk),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (ui.serialLogs.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.transport_debug_log_title),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            ui.serialLogs.forEach { log ->
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = log,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                            }
                        }
                    }
                }
            }
        }
    }
}
