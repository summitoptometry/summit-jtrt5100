package com.example.appms.device

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.activity.ComponentActivity
import com.ftdi.j2xx.D2xxManager
import com.ftdi.j2xx.FT_Device
import com.hoho.android.usbserial.driver.UsbSerialPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.min

class FtdiD2xxIo(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val lineConfig: SerialLineConfig,
    private val controlLineMode: String,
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
        private const val ACTION_USB_PERMISSION = "com.example.appms.USB_PERMISSION_FTDI_D2XX"
        private const val TARGET_VID = 1027
        private const val TARGET_PID = 24577
    }

    private var permissionReceiver: BroadcastReceiver? = null
    private var readJob: Job? = null
    private var d2xxManager: D2xxManager? = null
    private var ftDevice: FT_Device? = null
    private var queueIdleCount: Int = 0

    override fun connect(activity: ComponentActivity): Boolean {
        disconnect()
        unregisterReceiver()

        val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
        val manager = try {
            D2xxManager.getInstance(appContext).also { d2xxManager = it }
        } catch (e: Exception) {
            onStatus("D2XX 初始化失败：${e.message ?: e.javaClass.simpleName}")
            onConnectionChanged(false)
            return false
        }

        val device = usbManager.deviceList.values.firstOrNull {
            manager.isFtDevice(it) && it.vendorId == TARGET_VID && it.productId == TARGET_PID
        } ?: usbManager.deviceList.values.firstOrNull {
            manager.isFtDevice(it)
        } ?: run {
            onDiagnostics("未枚举到设备", null, null, "FTDI Java D2XX")
            onStatus("未找到 FTDI 设备")
            onConnectionChanged(false)
            return false
        }

        onDiagnostics(
            if (usbManager.hasPermission(device)) "已授权" else "待授权",
            device.productName ?: device.deviceName,
            "VID=${device.vendorId}, PID=${device.productId}",
            "FTDI Java D2XX"
        )
        onStatus(
            "D2XX 已发现 FTDI 设备 vid=${device.vendorId} pid=${device.productId}，串口参数=${lineConfig.toDescription()}，控制线=$controlLineMode"
        )

        permissionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != ACTION_USB_PERMISSION) return
                val dev = getUsbDeviceExtra(intent) ?: return
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                if (granted) {
                    onDiagnostics(
                        "已授权",
                        dev.productName ?: dev.deviceName,
                        "VID=${dev.vendorId}, PID=${dev.productId}",
                        "FTDI Java D2XX"
                    )
                    onStatus("D2XX USB 权限已授予，开始打开设备")
                    openFtdiDevice(activity, dev)
                } else {
                    onDiagnostics(
                        "权限被拒绝",
                        dev.productName ?: dev.deviceName,
                        "VID=${dev.vendorId}, PID=${dev.productId}",
                        "FTDI Java D2XX"
                    )
                    onStatus("D2XX USB 权限被拒绝")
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
            onDiagnostics("已授权", null, null, "FTDI Java D2XX")
            onStatus("D2XX USB 权限已存在，直接打开设备")
            openFtdiDevice(activity, device)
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
            onDiagnostics("请求中", null, null, "FTDI Java D2XX")
            onStatus("D2XX 正在请求 USB 权限")
            usbManager.requestPermission(device, pi)
        }

        return true
    }

    override fun disconnect() {
        onStatus("D2XX 开始断开设备")
        readJob?.cancel()
        readJob = null

        runCatching { ftDevice?.close() }
        ftDevice = null
        queueIdleCount = 0

        unregisterReceiver()
        onConnectionChanged(false)
        onStatus("D2XX 设备已断开")
    }

    private fun openFtdiDevice(activity: ComponentActivity, device: UsbDevice) {
        val manager = d2xxManager
        if (manager == null) {
            onStatus("D2XX 管理器为空")
            onConnectionChanged(false)
            unregisterReceiver()
            return
        }

        try {
            onStatus("D2XX 开始构造 DriverParameters")
            val driverParams = D2xxManager.DriverParameters().apply {
                setMaxBufferSize(16 * 1024)
                setMaxTransferSize(16 * 1024)
                setBufferNumber(16)
                setReadTimeout(250)
            }
            onStatus("D2XX DriverParameters 已设置: buf=16384 transfer=16384 count=16 timeout=250")

            val count = manager.createDeviceInfoList(activity)
            onStatus("D2XX createDeviceInfoList count=$count")
            if (count <= 0) {
                onStatus("D2XX 没扫描到 FTDI 设备")
                onConnectionChanged(false)
                unregisterReceiver()
                return
            }

            onStatus("D2XX 准备调用 openByUsbDevice")
            val dev = manager.openByUsbDevice(activity, device, driverParams)
            val openedDevice = if (dev == null) {
                onStatus("D2XX openByUsbDevice 返回 null，尝试 openByIndex(0)")
                val dev2 = manager.openByIndex(activity, 0, driverParams)
                if (dev2 == null) {
                    onStatus("D2XX openByIndex 也返回 null")
                    onConnectionChanged(false)
                    unregisterReceiver()
                    return
                }
                onStatus("D2XX openByIndex 返回非空，isOpen=${dev2.isOpen}")
                if (!dev2.isOpen) {
                    onStatus("D2XX openByIndex 返回对象但 isOpen=false")
                    onConnectionChanged(false)
                    unregisterReceiver()
                    return
                }
                dev2
            } else {
                onStatus("D2XX openByUsbDevice 返回非空，isOpen=${dev.isOpen}")
                if (!dev.isOpen) {
                    onStatus("D2XX openByUsbDevice 返回对象但 isOpen=false")
                    onConnectionChanged(false)
                    unregisterReceiver()
                    return
                }
                dev
            }
            onStatus("D2XX 打开设备成功")

            onStatus("D2XX 准备复位 BitMode -> UART")
            openedDevice.setBitMode(0.toByte(), D2xxManager.FT_BITMODE_RESET)
            onStatus("D2XX BitMode 已复位")

            onStatus("D2XX 准备设置波特率=${lineConfig.baudRate}")
            if (!openedDevice.setBaudRate(lineConfig.baudRate)) {
                throw IllegalStateException("D2XX 设置波特率失败")
            }
            onStatus("D2XX 波特率设置成功")

            onStatus(
                "D2XX 准备设置数据格式 dataBits=${lineConfig.dataBits} stopBits=${lineConfig.stopBitsDisplay()} parity=${lineConfig.parityDisplayName()}"
            )
            if (!openedDevice.setDataCharacteristics(
                    toFtdiDataBits(lineConfig.dataBits),
                    toFtdiStopBits(lineConfig.stopBits),
                    toFtdiParity(lineConfig.parity)
                )
            ) {
                throw IllegalStateException("D2XX 设置数据位/停止位/校验位失败")
            }
            onStatus("D2XX 数据格式设置成功")

            onStatus("D2XX 准备设置流控=NONE")
            if (!openedDevice.setFlowControl(
                    D2xxManager.FT_FLOW_NONE.toShort(),
                    0x11.toByte(),
                    0x13.toByte()
                )
            ) {
                throw IllegalStateException("D2XX 设置流控失败")
            }
            onStatus("D2XX 流控设置成功")

            onStatus("D2XX 准备设置 LatencyTimer=2")
            openedDevice.setLatencyTimer(2)
            onStatus("D2XX LatencyTimer 设置成功")

            onStatus("D2XX 准备应用控制线=$controlLineMode")
            applyControlLines(openedDevice)
            onStatus("D2XX 控制线应用完成")

            ftDevice = openedDevice
            queueIdleCount = 0
            onConnectionChanged(true)
            onStatus("D2XX 设备已打开，开始读取")

            readJob?.cancel()
            readJob = scope.launch(Dispatchers.IO) {
                onStatus("D2XX 读取协程已启动")
                while (isActive) {
                    try {
                        val current = ftDevice ?: break
                        if (!current.isOpen) {
                            onStatus("D2XX 设备已关闭")
                            onConnectionChanged(false)
                            break
                        }

                        val available = current.getQueueStatus()
                        if (available < 0) {
                            throw IllegalStateException("getQueueStatus=$available")
                        }

                        if (available == 0) {
                            queueIdleCount += 1
                            if (queueIdleCount == 1 || queueIdleCount % 50 == 0) {
                                onStatus("D2XX getQueueStatus=0，等待设备数据 idle=$queueIdleCount")
                            }
                            delay(20)
                            continue
                        }
                        queueIdleCount = 0

                        val readLen = min(available, 4096)
                        onStatus("D2XX getQueueStatus=$available，准备读取 $readLen 字节")
                        val buffer = ByteArray(readLen)
                        val n = current.read(buffer, readLen)
                        if (n < 0) {
                            throw IllegalStateException("read=$n")
                        }

                        if (n > 0) {
                            val data = if (n == buffer.size) buffer else buffer.copyOf(n)
                            val hex = data.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                            val ascii = data.toString(Charsets.US_ASCII)
                                .replace("\r", "<CR>")
                                .replace("\n", "<LF>")
                            onStatus("D2XX 收到 $n 字节 HEX=$hex TXT=$ascii")
                            onBytes(data)
                        } else {
                            onStatus("D2XX read 返回 0 字节")
                        }
                    } catch (e: Exception) {
                        onStatus("D2XX 读取中断：${e.javaClass.simpleName}: ${e.message ?: "无详细信息"}")
                        disconnect()
                        break
                    }
                }
            }
        } catch (e: Exception) {
            runCatching { ftDevice?.close() }
            ftDevice = null
            queueIdleCount = 0
            onStatus("D2XX 打开失败：${e.javaClass.simpleName}: ${e.message ?: "无详细信息"}")
            onConnectionChanged(false)
        } finally {
            unregisterReceiver()
        }
    }

    private fun applyControlLines(dev: FT_Device) {
        when (controlLineMode.uppercase()) {
            "DTR" -> {
                runCatching { dev.setDtr() }
                runCatching { dev.clrRts() }
            }
            "RTS" -> {
                runCatching { dev.clrDtr() }
                runCatching { dev.setRts() }
            }
            "DTR_RTS" -> {
                runCatching { dev.setDtr() }
                runCatching { dev.setRts() }
            }
            else -> {
                runCatching { dev.clrDtr() }
                runCatching { dev.clrRts() }
            }
        }
    }

    private fun toFtdiDataBits(dataBits: Int): Byte = when (dataBits) {
        7 -> D2xxManager.FT_DATA_BITS_7
        else -> D2xxManager.FT_DATA_BITS_8
    }

    private fun toFtdiStopBits(stopBits: Int): Byte = when (stopBits) {
        2 -> D2xxManager.FT_STOP_BITS_2
        else -> D2xxManager.FT_STOP_BITS_1
    }

    private fun toFtdiParity(parity: Int): Byte = when (parity) {
        UsbSerialPort.PARITY_ODD -> D2xxManager.FT_PARITY_ODD
        UsbSerialPort.PARITY_EVEN -> D2xxManager.FT_PARITY_EVEN
        UsbSerialPort.PARITY_MARK -> D2xxManager.FT_PARITY_MARK
        UsbSerialPort.PARITY_SPACE -> D2xxManager.FT_PARITY_SPACE
        else -> D2xxManager.FT_PARITY_NONE
    }

    private fun unregisterReceiver() {
        val receiver = permissionReceiver ?: return
        runCatching { appContext.unregisterReceiver(receiver) }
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
