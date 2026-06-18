package com.example.appms.ui.home

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.appms.data.AuthRepository
import com.example.appms.data.BackendDeviceConfig
import com.example.appms.data.CloudUploadRepository
import com.example.appms.data.DeviceCatalog
import com.example.appms.data.DeviceEntry
import com.example.appms.data.PreferencesRepository
import com.example.appms.R
import com.example.appms.data.buildPatientGkid
import com.example.appms.device.FtdiD2xxIo
import com.example.appms.device.LineBuffer
import com.example.appms.device.SerialBackend
import com.example.appms.device.SerialConfigParser
import com.example.appms.device.SerialIo
import com.example.appms.device.TcpConnectionManager
import com.example.appms.device.UsbSerialIo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingExam(
    val raw: String,
    val sourceLabel: String
)

data class HomeUiState(
    val username: String = "",
    val baseUrl: String = PreferencesRepository.DEFAULT_BASE_URL,
    val selectedDeviceId: String = DeviceCatalog.defaultDevice().id,
    val organizationId: String = "",
    val organizationName: String = "",
    val tcpHost: String = "",
    val tcpPort: String = "5000",
    val baudRate: String = "9600",
    val dataBits: String = "8",
    val parityName: String = "NONE",
    val stopBits: String = "1",
    val controlLineMode: String = "NONE",
    val serialBackend: SerialBackend = SerialBackend.USB_SERIAL,
    val usbConnected: Boolean = false,
    val tcpConnected: Boolean = false,
    val transportStatus: String = "等待连接",
    val usbPermissionState: String = "未知",
    val usbDeviceName: String = "",
    val usbVidPid: String = "",
    val usbDriverName: String = "",
    val lastRawChunk: String = "",
    val receivedBytes: Long = 0,
    val receivedFrames: Int = 0,
    val serialLogs: List<String> = emptyList(),
    val toast: String? = null,
    val uploadBusy: Boolean = false
) {
    fun currentDevice(): DeviceEntry =
        DeviceCatalog.findById(selectedDeviceId) ?: DeviceCatalog.defaultDevice()

    fun fullUploadUrl(): String {
        val d = currentDevice()
        return baseUrl.trimEnd('/') + d.uploadPath
    }
}

class HomeViewModel(
    application: Application,
    private val auth: AuthRepository,
    private val prefs: PreferencesRepository,
    private val cloud: CloudUploadRepository
) : AndroidViewModel(application) {
    companion object {
        private const val RT5100_DEVICE_ID = "nidek_rt5100"
        private const val RT5100_CONTROL_LINE_MODE = "DTR_RTS"
    }

    private val app = application.applicationContext

    private val _ui = MutableStateFlow(HomeUiState(username = auth.getUsername().orEmpty()))
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    /** 主界面：数据传输框提示文案 */
    private val _transmissionMessage = MutableStateFlow("")
    val transmissionMessage: StateFlow<String> = _transmissionMessage.asStateFlow()

    /** 主界面：当前收到数据的预览 */
    private val _dataPreview = MutableStateFlow("")
    val dataPreview: StateFlow<String> = _dataPreview.asStateFlow()

    /** 主界面：患者编号输入 */
    private val _patientIdInput = MutableStateFlow("")
    val patientIdInput: StateFlow<String> = _patientIdInput.asStateFlow()

    private val _remoteDeviceConfigs = MutableStateFlow<List<BackendDeviceConfig>>(emptyList())
    val remoteDeviceConfigs: StateFlow<List<BackendDeviceConfig>> = _remoteDeviceConfigs.asStateFlow()

    private val _currentPending = MutableStateFlow<PendingExam?>(null)
    val currentPending: StateFlow<PendingExam?> = _currentPending.asStateFlow()

    private val pendingQueue = ArrayDeque<PendingExam>()

    private var serialIo: SerialIo? = null
    private var tcpIo: TcpConnectionManager? = null

    private val lineUsb = LineBuffer { line -> onSerialLine("USB", line) }
    private val lineTcp = LineBuffer { line -> onSerialLine("TCP", line) }
    private val usbFrameBuffer = StringBuilder()
    private val tcpFrameBuffer = StringBuilder()
    private val rt5100FrameBuffer = StringBuilder()

    init {
        viewModelScope.launch {
            prefs.baseUrl.collect { url ->
                _ui.update { it.copy(baseUrl = url) }
            }
        }
        viewModelScope.launch {
            prefs.selectedDeviceId.collect { id ->
                _ui.update { it.copy(selectedDeviceId = id) }
            }
        }
        viewModelScope.launch {
            prefs.organizationId.collect { v ->
                _ui.update { it.copy(organizationId = v) }
            }
        }
        viewModelScope.launch {
            prefs.organizationName.collect { v ->
                _ui.update { it.copy(organizationName = v) }
            }
        }
        viewModelScope.launch {
            prefs.tcpHost.collect { h ->
                _ui.update { it.copy(tcpHost = h) }
            }
        }
        viewModelScope.launch {
            prefs.tcpPort.collect { p ->
                _ui.update { it.copy(tcpPort = p.toString()) }
            }
        }
        viewModelScope.launch {
            prefs.baudRate.collect { b ->
                _ui.update { it.copy(baudRate = b.toString()) }
            }
        }
        viewModelScope.launch {
            prefs.dataBits.collect { b ->
                _ui.update { it.copy(dataBits = b.toString()) }
            }
        }
        viewModelScope.launch {
            prefs.parityName.collect { p ->
                _ui.update { it.copy(parityName = p) }
            }
        }
        viewModelScope.launch {
            prefs.stopBits.collect { s ->
                _ui.update { it.copy(stopBits = s.toString()) }
            }
        }
        viewModelScope.launch {
            prefs.controlLineMode.collect { mode ->
                _ui.update { it.copy(controlLineMode = mode) }
            }
        }
    }

    /** 尼德克 RT5100：后端按「无空格」连续串解析；去掉 ASCII 空格与全角空格。 */
    private fun normalizeNidekRt5100ForUpload(raw: String): String =
        raw.filter { it != ' ' && it != '\u3000' }

    private fun enqueuePending(raw: String) {
        val d = _ui.value.currentDevice()
        val payload = if (d.id == RT5100_DEVICE_ID) {
            normalizeNidekRt5100ForUpload(raw)
        } else {
            raw
        }
        enqueueExam(payload, "${d.brand} ${d.model}")
    }

    private fun enqueueExam(raw: String, sourceLabel: String) {
        val item = PendingExam(raw = raw, sourceLabel = sourceLabel)
        if (_currentPending.value == null) {
            _currentPending.value = item
            _transmissionMessage.value = "数据已传输"
            _dataPreview.value = raw
        } else {
            pendingQueue.addLast(item)
        }
    }

    private fun updateTransportStatus(message: String) {
        _ui.update { current ->
            current.copy(
                transportStatus = message,
                serialLogs = (listOf(message) + current.serialLogs).take(10)
            )
        }
    }

    private fun updateUsbDiagnostics(
        permissionState: String? = null,
        deviceName: String? = null,
        vidPid: String? = null,
        driverName: String? = null
    ) {
        _ui.update {
            it.copy(
                usbPermissionState = permissionState ?: it.usbPermissionState,
                usbDeviceName = deviceName ?: it.usbDeviceName,
                usbVidPid = vidPid ?: it.usbVidPid,
                usbDriverName = driverName ?: it.usbDriverName
            )
        }
    }

    private fun resetUsbDiagnostics() {
        _ui.update {
            it.copy(
                usbPermissionState = "未知",
                usbDeviceName = "",
                usbVidPid = "",
                usbDriverName = "",
                lastRawChunk = "",
                receivedBytes = 0,
                receivedFrames = 0,
                serialLogs = emptyList()
            )
        }
    }

    private fun debugAscii(bytes: ByteArray): String = buildString {
        for (b in bytes) {
            when (val v = b.toInt() and 0xFF) {
                0x0D -> append("<CR>")
                0x0A -> append("<LF>")
                0x04 -> append("<EOT>")
                else -> append(v.toChar())
            }
        }
    }

    private fun visibleAscii(bytes: ByteArray): String = buildString {
        for (b in bytes) {
            when (val v = b.toInt() and 0xFF) {
                0x0D, 0x0A, 0x04 -> {}
                else -> append(v.toChar())
            }
        }
    }

    private fun noteIncomingBytes(source: String, bytes: ByteArray) {
        val visible = visibleAscii(bytes)
        _ui.update {
            val appended = if (visible.isNotBlank()) {
                (it.lastRawChunk + visible).takeLast(200)
            } else {
                it.lastRawChunk
            }
            it.copy(
                transportStatus = "$source 收到 ${bytes.size} 字节 TXT=${debugAscii(bytes)}",
                lastRawChunk = appended,
                receivedBytes = it.receivedBytes + bytes.size
            )
        }
    }

    private fun appendRt5100Text(bytes: ByteArray) {
        for (b in bytes) {
            when (b.toInt() and 0xFF) {
                0x04 -> {
                    val frame = rt5100FrameBuffer.toString().trim()
                    rt5100FrameBuffer.clear()
                    if (frame.isNotEmpty()) {
                        _ui.update { it.copy(receivedFrames = it.receivedFrames + 1) }
                        updateTransportStatus("RT5100 完整报文已接收，准备上传")
                        enqueuePending(frame)
                    }
                }
                0x0D, 0x0A -> {
                    if (rt5100FrameBuffer.isNotEmpty() && rt5100FrameBuffer.last() != '\n') {
                        rt5100FrameBuffer.append('\n')
                    }
                }
                else -> rt5100FrameBuffer.append((b.toInt() and 0xFF).toChar())
            }
        }
    }

    private fun onSerialLine(source: String, line: String) {
        val frameBuffer = if (source == "USB") usbFrameBuffer else tcpFrameBuffer
        val normalized = line.trim()
        if (normalized.isEmpty()) return
        if (frameBuffer.isNotEmpty()) {
            frameBuffer.append('\n')
        }
        frameBuffer.append(normalized)
        updateTransportStatus("$source 已解析行：$normalized")
        if (normalized.startsWith("PD", ignoreCase = true)) {
            val frame = frameBuffer.toString()
            frameBuffer.clear()
            _ui.update { it.copy(receivedFrames = it.receivedFrames + 1) }
            enqueuePending(frame)
        }
    }

    fun onPatientIdInputChange(value: String) {
        _patientIdInput.value = value
    }

    fun fetchDeviceConfigsFromBackend() {
        viewModelScope.launch {
            val base = _ui.value.baseUrl.trim()
            if (base.isEmpty()) {
                _ui.update { it.copy(toast = "请先填写云端域名") }
                return@launch
            }
            val result = cloud.fetchDeviceConfigs(base)
            result.onSuccess { list ->
                _remoteDeviceConfigs.value = list
                _ui.update { it.copy(toast = if (list.isEmpty()) "后端未返回设备列表" else "已获取设备列表") }
            }.onFailure { e ->
                _ui.update { it.copy(toast = "获取设备失败：${e.message ?: "未知错误"}") }
            }
        }
    }

    fun applyBackendDeviceConfig(activity: ComponentActivity, config: BackendDeviceConfig) {
        val matched = DeviceCatalog.entries.firstOrNull {
            it.brand == config.brand && it.model == config.model
        }
        if (matched != null) {
            onDeviceSelectedAndAutoConnect(activity, matched.id)
        }
        config.baudRate?.let { onBaudChange(it.toString()) }
        config.dataBits?.let { onDataBitsChange(it.toString()) }
        config.parity?.let { onParityChange(it) }
        config.stopBits?.let { onStopBitsChange(it.toString()) }
        config.tcpHost?.let { onTcpHostChange(it) }
        config.tcpPort?.let { onTcpPortChange(it.toString()) }
        _ui.update {
            it.copy(
                toast = "已填充：${config.brand} ${config.model}"
            )
        }
    }

    fun dismissToast() {
        _ui.update { it.copy(toast = null) }
    }

    fun onBaseUrlChange(value: String) {
        _ui.update { it.copy(baseUrl = value) }
    }

    fun onDeviceSelected(deviceId: String) {
        val d = DeviceCatalog.findById(deviceId) ?: return
        _ui.update {
            it.copy(
                selectedDeviceId = deviceId,
                controlLineMode = if (d.id == RT5100_DEVICE_ID) {
                    RT5100_CONTROL_LINE_MODE
                } else {
                    it.controlLineMode
                }
            )
        }
        val preset = d.serialPreset
        if (preset != null) {
            _ui.update {
                it.copy(
                    baudRate = preset.baudRate.toString(),
                    dataBits = preset.dataBits.toString(),
                    parityName = preset.parityDisplayName(),
                    stopBits = preset.stopBitsDisplay().toString()
                )
            }
        }
        updateTransportStatus(
            if (d.id == RT5100_DEVICE_ID) {
                "已选择 RT5100，默认控制线模式切换为 $RT5100_CONTROL_LINE_MODE"
            } else {
                "已选择设备：${d.brand} ${d.model}"
            }
        )
    }

    /** 设备选择后自动发起 USB 连接（serial 型号）。 */
    fun onDeviceSelectedAndAutoConnect(activity: ComponentActivity, deviceId: String) {
        val d = DeviceCatalog.findById(deviceId) ?: return
        onDeviceSelected(deviceId)
        if (d.supportsSerialTransport) {
            connectUsb(activity)
        } else {
            updateTransportStatus("当前设备非串口接口，无需 USB 连接")
        }
    }

    fun onOrganizationIdChange(value: String) {
        _ui.update { it.copy(organizationId = value) }
    }

    fun onOrganizationNameChange(value: String) {
        _ui.update { it.copy(organizationName = value) }
    }

    fun onTcpHostChange(value: String) {
        _ui.update { it.copy(tcpHost = value) }
    }

    fun onTcpPortChange(value: String) {
        _ui.update { it.copy(tcpPort = value.filter { ch -> ch.isDigit() }) }
    }

    fun onBaudChange(value: String) {
        _ui.update { it.copy(baudRate = value.filter { ch -> ch.isDigit() }) }
    }

    fun onDataBitsChange(value: String) {
        val v = value.filter { it.isDigit() }
        if (v.isEmpty() || v == "7" || v == "8") {
            _ui.update { it.copy(dataBits = v.ifEmpty { "8" }) }
        }
    }

    fun onParityChange(value: String) {
        _ui.update { it.copy(parityName = value.uppercase()) }
    }

    fun onStopBitsChange(value: String) {
        val v = value.filter { it.isDigit() }
        if (v.isEmpty() || v == "1" || v == "2") {
            _ui.update { it.copy(stopBits = v.ifEmpty { "1" }) }
        }
    }

    fun onControlLineModeChange(value: String) {
        val mode = if (_ui.value.currentDevice().id == RT5100_DEVICE_ID) {
            RT5100_CONTROL_LINE_MODE
        } else {
            value.uppercase()
        }
        _ui.update { it.copy(controlLineMode = mode) }
        (serialIo as? UsbSerialIo)?.updateControlLineMode(mode)
        updateTransportStatus("控制线模式已切换为 $mode")
    }

    fun setSerialBackend(backend: SerialBackend) {
        _ui.update { it.copy(serialBackend = backend) }
        updateTransportStatus("当前串口后端：$backend")
    }

    fun persistSettings() {
        viewModelScope.launch {
            val s = _ui.value
            prefs.setBaseUrl(s.baseUrl)
            prefs.setSelectedDeviceId(s.selectedDeviceId)
            prefs.setOrganizationId(s.organizationId)
            prefs.setOrganizationName(s.organizationName)
            prefs.setTcpHost(s.tcpHost)
            prefs.setTcpPort(s.tcpPort.toIntOrNull() ?: 5000)
            prefs.setBaudRate(s.baudRate.toIntOrNull() ?: 9600)
            prefs.setDataBits(s.dataBits.toIntOrNull() ?: 8)
            prefs.setParityName(s.parityName)
            prefs.setStopBits(s.stopBits.toIntOrNull() ?: 1)
            prefs.setControlLineMode(s.controlLineMode)
            _ui.update { it.copy(toast = "已保存设置") }
        }
    }

    private fun currentSerialConfig() = SerialConfigParser.fromFields(
        baud = _ui.value.baudRate.toIntOrNull() ?: 9600,
        dataBits = _ui.value.dataBits.toIntOrNull() ?: 8,
        parityName = _ui.value.parityName,
        stopBitsInt = _ui.value.stopBits.toIntOrNull() ?: 1
    )

    private fun currentControlLineMode(): String =
        if (_ui.value.currentDevice().id == RT5100_DEVICE_ID) {
            RT5100_CONTROL_LINE_MODE
        } else {
            _ui.value.controlLineMode
        }

    private fun onUsbBytes(bytes: ByteArray) {
        noteIncomingBytes("USB", bytes)
        if (_ui.value.currentDevice().id == RT5100_DEVICE_ID) {
            appendRt5100Text(bytes)
        } else {
            lineUsb.append(bytes)
        }
    }

    private fun buildSerialIo(): SerialIo {
        val device = _ui.value.currentDevice()
        val cfg = currentSerialConfig()
        val controlLineMode = currentControlLineMode()
        if (device.id == "nidek_rt5100") {
            _ui.update { it.copy(serialBackend = SerialBackend.FTDI_D2XX) }
            updateTransportStatus("RT5100 已临时强制使用 FTDI_D2XX，控制线=$controlLineMode")
            return FtdiD2xxIo(
                appContext = app,
                scope = viewModelScope,
                lineConfig = cfg,
                controlLineMode = controlLineMode,
                onBytes = ::onUsbBytes,
                onStatus = ::updateTransportStatus,
                onConnectionChanged = { connected ->
                    _ui.update { it.copy(usbConnected = connected) }
                },
                onDiagnostics = { permissionState, deviceName, vidPid, driverName ->
                    updateUsbDiagnostics(
                        permissionState = permissionState,
                        deviceName = deviceName,
                        vidPid = vidPid,
                        driverName = driverName
                    )
                }
            )
        }
        return when (_ui.value.serialBackend) {
            SerialBackend.USB_SERIAL -> UsbSerialIo(
                appContext = app,
                scope = viewModelScope,
                lineConfig = cfg,
                controlLineMode = controlLineMode,
                onBytes = ::onUsbBytes,
                onStatus = ::updateTransportStatus,
                onConnectionChanged = { connected ->
                    _ui.update { it.copy(usbConnected = connected) }
                },
                onDiagnostics = { permissionState, deviceName, vidPid, driverName ->
                    updateUsbDiagnostics(
                        permissionState = permissionState,
                        deviceName = deviceName,
                        vidPid = vidPid,
                        driverName = driverName
                    )
                }
            )
            SerialBackend.FTDI_D2XX -> FtdiD2xxIo(
                appContext = app,
                scope = viewModelScope,
                lineConfig = cfg,
                controlLineMode = controlLineMode,
                onBytes = ::onUsbBytes,
                onStatus = ::updateTransportStatus,
                onConnectionChanged = { connected ->
                    _ui.update { it.copy(usbConnected = connected) }
                },
                onDiagnostics = { permissionState, deviceName, vidPid, driverName ->
                    updateUsbDiagnostics(
                        permissionState = permissionState,
                        deviceName = deviceName,
                        vidPid = vidPid,
                        driverName = driverName
                    )
                }
            )
        }
    }

    fun connectUsb(activity: ComponentActivity) {
        val d = _ui.value.currentDevice()
        if (!d.supportsSerialTransport) {
            _ui.update { it.copy(toast = "当前所选设备为文件夹/影像类接口，请用桌面监听或更换为串口型号") }
            return
        }
        viewModelScope.launch {
            serialIo?.disconnect()
            serialIo = null
            delay(300)
            serialIo = buildSerialIo()
            resetUsbDiagnostics()
            val started = serialIo?.connect(activity) == true
            if (!started) {
                updateTransportStatus("未检测到 USB 设备，请连接 USB 线")
                _ui.update { it.copy(usbConnected = false, toast = "未检测到 USB 设备，请连接 USB 线") }
                return@launch
            }
            _ui.update {
                it.copy(
                    usbConnected = false,
                    toast = "已开始连接 USB 串口"
                )
            }
        }
    }

    fun disconnectUsb() {
        serialIo?.disconnect()
        serialIo = null
        usbFrameBuffer.clear()
        rt5100FrameBuffer.clear()
        _ui.update { it.copy(usbConnected = false, toast = "已断开 USB 串口") }
    }

    fun connectTcp() {
        val host = _ui.value.tcpHost.trim()
        val port = _ui.value.tcpPort.toIntOrNull() ?: 5000
        if (host.isEmpty()) {
            _ui.update { it.copy(toast = "请填写 TCP 主机地址") }
            return
        }
        if (tcpIo == null) {
            tcpIo = TcpConnectionManager(viewModelScope) { bytes ->
                noteIncomingBytes("TCP", bytes)
                lineTcp.append(bytes)
            }
        }
        tcpIo?.connect(host, port)
        _ui.update { it.copy(tcpConnected = true, toast = "正在连接 TCP…", transportStatus = "正在连接 TCP $host:$port") }
    }

    fun disconnectTcp() {
        tcpIo?.disconnect()
        tcpFrameBuffer.clear()
        _ui.update { it.copy(tcpConnected = false, toast = "已断开 TCP") }
    }

    fun simulateIncomingData() {
        enqueuePending("SIM OD -3.25 OS -2.75  ${System.currentTimeMillis()}")
        _ui.update {
            it.copy(
                transportStatus = "已注入模拟数据",
                lastRawChunk = "SIMULATED_FRAME",
                receivedFrames = it.receivedFrames + 1
            )
        }
    }

    fun confirmUpload() {
        val current = _currentPending.value ?: run {
            _ui.update { it.copy(toast = "暂无待上传数据") }
            return
        }
        val patientId = _patientIdInput.value
        val device = _ui.value.currentDevice()
        val path = device.uploadPath

        if (path != "/jt/filePatientid" && path != "/jt/file") {
            _ui.update {
                it.copy(toast = "当前设备接口 $path 需 multipart，请在设备端或桌面端处理")
            }
            return
        }

        if (path == "/jt/filePatientid" && patientId.isBlank()) {
            _ui.update { it.copy(toast = "请输入患者编号") }
            return
        }

        viewModelScope.launch {
            val base = _ui.value.baseUrl.trim()
            if (base.isEmpty()) {
                _ui.update { it.copy(toast = "请在设备设置中填写云端域名") }
                return@launch
            }
            val fullUrl = _ui.value.fullUploadUrl()
            val orgId = _ui.value.organizationId.trim()
            val orgName = _ui.value.organizationName.trim()

            if (path == "/jt/filePatientid" && orgId.isEmpty()) {
                _ui.update { it.copy(toast = app.getString(R.string.upload_org_id_required)) }
                return@launch
            }

            _ui.update { it.copy(uploadBusy = true) }

            val result = when (path) {
                "/jt/filePatientid" -> {
                    val trimmedPid = patientId.trim()
                    val gkid = buildPatientGkid(trimmedPid, orgName)
                    cloud.uploadFilePatientId(
                        fullUrl = fullUrl,
                        brand = device.brand,
                        deviceModel = device.model,
                        patientGkid = gkid,
                        organizationId = orgId,
                        organizationName = orgName,
                        fileContent = current.raw
                    )
                }
                "/jt/file" -> {
                    cloud.uploadFolderFile(
                        fullUrl = fullUrl,
                        brand = device.brand,
                        deviceModel = device.model,
                        organizationId = orgId,
                        organizationName = orgName,
                        fileContent = current.raw
                    )
                }
                else -> Result.failure(IllegalStateException("unsupported path"))
            }

            result.onSuccess {
                _ui.update { it.copy(uploadBusy = false) }
                _transmissionMessage.value = "数据传输成功"
                _patientIdInput.value = ""
                delay(1200)
                _transmissionMessage.value = ""
                _dataPreview.value = ""
                _currentPending.value = null
                val next = pendingQueue.removeFirstOrNull()
                if (next != null) {
                    _currentPending.value = next
                    _transmissionMessage.value = "数据已传输"
                    _dataPreview.value = next.raw
                }
            }.onFailure { e ->
                _ui.update {
                    it.copy(uploadBusy = false, toast = "上传失败：${e.message ?: "未知错误"}")
                }
            }
        }
    }

    fun skipCurrentPending() {
        _currentPending.value = null
        _transmissionMessage.value = ""
        _dataPreview.value = ""
        _patientIdInput.value = ""
        val next = pendingQueue.removeFirstOrNull()
        if (next != null) {
            _currentPending.value = next
            _transmissionMessage.value = "数据已传输"
            _dataPreview.value = next.raw
        }
    }

    fun tryUnlockDeviceSettings(password: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(prefs.verifyDeviceSettingsPassword(password))
        }
    }

    fun saveDeviceSettingsPassword(newPassword: String) {
        viewModelScope.launch {
            prefs.setDeviceSettingsPassword(newPassword)
            _ui.update { it.copy(toast = "设备设置密码已更新") }
        }
    }

    fun logout(onDone: () -> Unit) {
        disconnectUsb()
        disconnectTcp()
        auth.logout()
        onDone()
    }

    override fun onCleared() {
        super.onCleared()
        serialIo?.disconnect()
        tcpIo?.disconnect()
    }
}
