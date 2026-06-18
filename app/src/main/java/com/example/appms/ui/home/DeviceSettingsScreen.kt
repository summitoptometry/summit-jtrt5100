package com.example.appms.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.appms.R
import com.example.appms.data.DeviceCatalog
import com.example.appms.device.SerialBackend
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceSettingsScreen(
    viewModel: HomeViewModel,
    onBack: () -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    val device = ui.currentDevice()
    val activity = LocalContext.current as ComponentActivity
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var unlocked by remember { mutableStateOf(false) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf<String?>(null) }

    var showDevicePicker by remember { mutableStateOf(false) }
    var showBackendDevicePicker by remember { mutableStateOf(false) }
    var newDevicePassword by remember { mutableStateOf("") }
    var newDevicePassword2 by remember { mutableStateOf("") }

    val orgFieldTextStyle = MaterialTheme.typography.bodySmall.copy(
        fontSize = 12.sp,
        lineHeight = 16.sp
    )

    LaunchedEffect(ui.toast) {
        val t = ui.toast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(t)
        viewModel.dismissToast()
    }

    if (showDevicePicker) {
        AlertDialog(
            onDismissRequest = { showDevicePicker = false },
            title = { Text(stringResource(R.string.device_select)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    DeviceCatalog.entries.forEach { d ->
                        TextButton(
                            onClick = {
                                viewModel.onDeviceSelectedAndAutoConnect(activity, d.id)
                                showDevicePicker = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${d.brand} ${d.model} · ${d.connectionType}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDevicePicker = false }) {
                    Text(stringResource(R.string.close_dialog))
                }
            }
        )
    }

    val remoteConfigs by viewModel.remoteDeviceConfigs.collectAsState()
    if (showBackendDevicePicker) {
        AlertDialog(
            onDismissRequest = { showBackendDevicePicker = false },
            title = { Text(stringResource(R.string.remote_device_select_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    if (remoteConfigs.isEmpty()) {
                        Text(stringResource(R.string.remote_device_empty))
                    } else {
                        remoteConfigs.forEach { d ->
                            TextButton(
                                onClick = {
                                    viewModel.applyBackendDeviceConfig(activity, d)
                                    showBackendDevicePicker = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("${d.brand} ${d.model} · ${d.connectionType}")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBackendDevicePicker = false }) {
                    Text(stringResource(R.string.close_dialog))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title)) },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text(stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            viewModel.fetchDeviceConfigsFromBackend()
                            showBackendDevicePicker = true
                        }
                    ) {
                        Text(stringResource(R.string.fetch_device))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!unlocked) {
                Text(
                    text = stringResource(R.string.device_settings_password_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = {
                        passwordInput = it
                        passwordError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.device_settings_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = passwordError != null,
                    supportingText = {
                        if (passwordError != null) {
                            Text(passwordError!!)
                        }
                    }
                )
                Button(
                    onClick = {
                        viewModel.tryUnlockDeviceSettings(passwordInput) { ok ->
                            if (ok) {
                                unlocked = true
                                passwordError = null
                            } else {
                                passwordError = "密码错误"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.enter_device_settings))
                }
            } else {

            OutlinedButton(
                onClick = { showDevicePicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("${stringResource(R.string.device_select)}：${device.brand} ${device.model}")
            }
            Text(
                text = stringResource(R.string.device_upload_hint, device.uploadNote, device.connectionType),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = ui.baseUrl,
                onValueChange = viewModel::onBaseUrlChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.base_url)) },
                singleLine = true
            )
            Text(
                text = stringResource(R.string.full_upload_url, ui.fullUploadUrl()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = ui.organizationId,
                    onValueChange = viewModel::onOrganizationIdChange,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.organization_id)) },
                    textStyle = orgFieldTextStyle,
                    singleLine = true
                )
                OutlinedTextField(
                    value = ui.organizationName,
                    onValueChange = viewModel::onOrganizationNameChange,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.organization_name)) },
                    textStyle = orgFieldTextStyle,
                    singleLine = false,
                    maxLines = 3,
                    minLines = 1
                )
            }

            Text(stringResource(R.string.section_serial_params), style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = ui.baudRate,
                    onValueChange = viewModel::onBaudChange,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.baud_rate)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(
                    value = ui.dataBits,
                    onValueChange = viewModel::onDataBitsChange,
                    modifier = Modifier.weight(0.5f),
                    label = { Text(stringResource(R.string.data_bits)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
            Text(
                text = stringResource(R.string.parity),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("NONE", "ODD", "EVEN").forEach { p ->
                    FilterChip(
                        selected = ui.parityName == p,
                        onClick = { viewModel.onParityChange(p) },
                        label = { Text(p) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Text(
                text = "串口后端",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SerialBackend.entries.forEach { backend ->
                    FilterChip(
                        selected = ui.serialBackend == backend,
                        onClick = { viewModel.setSerialBackend(backend) },
                        label = { Text(backend.name) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            OutlinedTextField(
                value = ui.stopBits,
                onValueChange = viewModel::onStopBitsChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.stop_bits)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Text(
                text = stringResource(R.string.control_line_mode),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("NONE", "DTR", "RTS", "DTR_RTS").forEach { mode ->
                    FilterChip(
                        selected = ui.controlLineMode == mode,
                        onClick = { viewModel.onControlLineModeChange(mode) },
                        label = { Text(mode) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = ui.tcpHost,
                    onValueChange = viewModel::onTcpHostChange,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.tcp_host)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = ui.tcpPort,
                    onValueChange = viewModel::onTcpPortChange,
                    modifier = Modifier.weight(0.45f),
                    label = { Text(stringResource(R.string.tcp_port)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }

            Button(onClick = { viewModel.persistSettings() }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.save_settings))
            }

            Text(stringResource(R.string.section_change_device_password), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = newDevicePassword,
                onValueChange = { newDevicePassword = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.new_device_password)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation()
            )
            OutlinedTextField(
                value = newDevicePassword2,
                onValueChange = { newDevicePassword2 = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.new_device_password_again)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation()
            )
            OutlinedButton(
                onClick = {
                    if (newDevicePassword.isBlank()) {
                        return@OutlinedButton
                    }
                    if (newDevicePassword != newDevicePassword2) {
                        scope.launch { snackbarHostState.showSnackbar("两次密码不一致") }
                        return@OutlinedButton
                    }
                    viewModel.saveDeviceSettingsPassword(newDevicePassword)
                    newDevicePassword = ""
                    newDevicePassword2 = ""
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.save_device_password))
            }

            Text(stringResource(R.string.section_usb), style = MaterialTheme.typography.titleSmall)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { viewModel.connectUsb(activity) },
                    modifier = Modifier.weight(1f),
                    enabled = device.supportsSerialTransport
                ) {
                    Text(stringResource(R.string.connect_usb_serial))
                }
                OutlinedButton(
                    onClick = { viewModel.disconnectUsb() },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.disconnect))
                }
            }
            Text(
                text = stringResource(
                    R.string.transport_debug_connection,
                    if (ui.usbConnected) "已连接" else "未连接",
                    if (ui.tcpConnected) "已连接" else "未连接"
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.transport_debug_status, ui.transportStatus),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(stringResource(R.string.section_tcp), style = MaterialTheme.typography.titleSmall)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { viewModel.connectTcp() },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.connect_tcp))
                }
                OutlinedButton(
                    onClick = { viewModel.disconnectTcp() },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.disconnect))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { viewModel.simulateIncomingData() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.simulate_data))
            }
            }
        }
    }
}
