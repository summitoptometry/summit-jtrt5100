package com.example.appms.device

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.activity.ComponentActivity
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * RS232→USB→Type-C：通过 USB 串口驱动读取数据（需 OTG 与设备权限）。
 */
class UsbSerialIo(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private var lineConfig: SerialLineConfig,
    private var controlLineMode: String,
    private val onBytes: (ByteArray) -> Unit,
    private val onStatus: (String) -> Unit = {},
    private val onConnectionChanged: (Boolean) -> Unit = {},
    private val onDiagnostics: (
        permissionState: String?,
        deviceName: String?,
        vidPid: String?,
        driverName: String?
    ) -> Unit = { _, _, _, _ -> }
) : SerialIo {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.example.appms.USB_PERMISSION"
        private const val TARGET_VID = 1027
        private const val TARGET_PID = 24577
    }

    private var port: UsbSerialPort? = null
    private var usbConnection: UsbDeviceConnection? = null
    private var readJob: Job? = null
    private var permissionReceiver: BroadcastReceiver? = null

    private fun closeCurrentPort(reason: String? = null) {
        reason?.let { onStatus(it) }

        readJob?.cancel()
        readJob = null

        runCatching { port?.close() }
        port = null

        runCatching { usbConnection?.close() }
        usbConnection = null

        unregisterReceiver()
        onConnectionChanged(false)
    }

    /** @return false 表示当前无 USB 设备枚举到 */
    override fun connect(@Suppress("UNUSED_PARAMETER") activity: ComponentActivity): Boolean {
        unregisterReceiver()
        closeCurrentPort()
        val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull {
            it.vendorId == TARGET_VID && it.productId == TARGET_PID
        } ?: run {
            onDiagnostics("未枚举到设备", null, null, null)
            onStatus("未找到目标 USB 设备 vid=$TARGET_VID pid=$TARGET_PID")
            onConnectionChanged(false)
            return false
        }
        onDiagnostics(
            if (usbManager.hasPermission(device)) "已授权" else "待授权",
            device.productName ?: device.deviceName,
            "VID=${device.vendorId}, PID=${device.productId}",
            null
        )
        onStatus(
            "已发现 USB 设备 vid=${device.vendorId} pid=${device.productId}，串口参数=${lineConfig.toDescription()}，控制线=$controlLineMode"
        )

        permissionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != ACTION_USB_PERMISSION) return
                val dev = getUsbDeviceExtra(intent) ?: return
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                if (granted) {
                    onDiagnostics("已授权", dev.productName ?: dev.deviceName, "VID=${dev.vendorId}, PID=${dev.productId}", null)
                    onStatus("USB 权限已授予，开始打开串口")
                    openPort(usbManager, dev)
                } else {
                    onDiagnostics("权限被拒绝", dev.productName ?: dev.deviceName, "VID=${dev.vendorId}, PID=${dev.productId}", null)
                    onStatus("USB 权限被拒绝")
                    onConnectionChanged(false)
                }
            }
        }
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(permissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(permissionReceiver, filter)
        }

        if (usbManager.hasPermission(device)) {
            onDiagnostics("已授权", null, null, null)
            onStatus("USB 权限已存在，直接打开串口")
            openPort(usbManager, device)
        } else {
            val pi = PendingIntent.getBroadcast(
                appContext,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(appContext.packageName),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
            )
            onDiagnostics("请求中", null, null, null)
            onStatus("正在请求 USB 权限")
            usbManager.requestPermission(device, pi)
        }
        return true
    }

    private fun openPort(usbManager: UsbManager, device: UsbDevice) {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        val driver = drivers.firstOrNull { it.device.deviceId == device.deviceId }
            ?: run {
                onDiagnostics(null, null, null, "未匹配到驱动")
                closeCurrentPort("未找到可用 USB 串口驱动")
                return
            }
        onDiagnostics(
            if (usbManager.hasPermission(device)) "已授权" else "待授权",
            device.productName ?: device.deviceName,
            "VID=${device.vendorId}, PID=${device.productId}",
            driver.javaClass.simpleName
        )
        val conn = usbManager.openDevice(driver.device) ?: run {
            closeCurrentPort("无法打开 USB 设备连接")
            return
        }
        usbConnection = conn
        try {
            val serialPort = driver.ports.firstOrNull()
                ?: throw IllegalStateException("未找到串口端口")
            serialPort.open(conn)

            port = serialPort

            applyParameters(serialPort)
            applyControlLines(serialPort)
            runCatching { serialPort.purgeHwBuffers(true, true) }

            onConnectionChanged(true)
            onStatus("串口已打开，开始读取")
            readJob?.cancel()
            readJob = scope.launch(Dispatchers.IO) {
                val buffer = ByteArray(4096)
                while (isActive) {
                    try {
                        val n = serialPort.read(buffer, 2000)
                        if (n > 0) {
                            val data = buffer.copyOf(n)
                            val hex = data.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                            val ascii = data.toString(Charsets.US_ASCII)
                                .replace("\r", "<CR>")
                                .replace("\n", "<LF>")
                            onStatus("收到 $n 字节 HEX=$hex ASCII=$ascii")
                            onBytes(data)
                        }
                    } catch (e: Exception) {
                        closeCurrentPort("串口读取中断：${e.message ?: e.javaClass.simpleName}")
                        break
                    }
                }
            }
        } catch (e: Exception) {
            closeCurrentPort("打开串口失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun disconnect() {
        closeCurrentPort("USB 串口已断开")
    }

    fun updateLineConfig(config: SerialLineConfig) {
        lineConfig = config
        try {
            port?.let {
                applyParameters(it)
                applyControlLines(it)
            }
        } catch (_: Exception) {
        }
    }

    fun updateControlLineMode(mode: String) {
        controlLineMode = mode.uppercase()
        try {
            port?.let { applyControlLines(it) }
        } catch (_: Exception) {
        }
    }

    private fun applyParameters(serialPort: UsbSerialPort) {
        serialPort.setParameters(
            lineConfig.baudRate,
            lineConfig.dataBits,
            lineConfig.stopBits,
            lineConfig.parity
        )
    }

    private fun applyControlLines(serialPort: UsbSerialPort) {
        when (controlLineMode.uppercase()) {
            "DTR" -> {
                serialPort.dtr = true
                serialPort.rts = false
            }
            "RTS" -> {
                serialPort.dtr = false
                serialPort.rts = true
            }
            "DTR_RTS" -> {
                serialPort.dtr = true
                serialPort.rts = true
            }
            else -> {
                serialPort.dtr = false
                serialPort.rts = false
            }
        }
        onStatus("串口已打开，控制线=$controlLineMode，参数=${lineConfig.toDescription()}")
    }

    private fun unregisterReceiver() {
        permissionReceiver?.let {
            try {
                appContext.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        permissionReceiver = null
    }
}

private fun getUsbDeviceExtra(intent: Intent): UsbDevice? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
    }
}
