package com.example.appms.device

import com.hoho.android.usbserial.driver.UsbSerialPort

/**
 * 串口线参数（与《设备接口与传输说明》附录 A 一致）。
 */
data class SerialLineConfig(
    val baudRate: Int,
    val dataBits: Int,
    val parity: Int,
    val stopBits: Int
) {
    fun toDescription(): String {
        val pChar = when (parity) {
            UsbSerialPort.PARITY_ODD -> "O"
            UsbSerialPort.PARITY_EVEN -> "E"
            else -> "N"
        }
        val sChar = if (stopBits == UsbSerialPort.STOPBITS_2) "2" else "1"
        return "${baudRate} ${dataBits}${pChar}${sChar}"
    }

    fun parityDisplayName(): String = when (parity) {
        UsbSerialPort.PARITY_ODD -> "ODD"
        UsbSerialPort.PARITY_EVEN -> "EVEN"
        else -> "NONE"
    }

    fun stopBitsDisplay(): Int = if (stopBits == UsbSerialPort.STOPBITS_2) 2 else 1

    companion object {
        /** 多数 9600 型号：9600 8N1 */
        val DEFAULT_9600_8N1 = SerialLineConfig(
            baudRate = 9600,
            dataBits = 8,
            parity = UsbSerialPort.PARITY_NONE,
            stopBits = UsbSerialPort.STOPBITS_1
        )

        /** 尼德克 AR1RS：9600 8 odd 1 */
        val NIDEK_AR1RS = SerialLineConfig(
            baudRate = 9600,
            dataBits = 8,
            parity = UsbSerialPort.PARITY_ODD,
            stopBits = UsbSerialPort.STOPBITS_1
        )

        /** 尼德克 RT5100：2400 7 even 2 */
        val NIDEK_RT5100 = SerialLineConfig(
            baudRate = 2400,
            dataBits = 7,
            parity = UsbSerialPort.PARITY_EVEN,
            stopBits = UsbSerialPort.STOPBITS_2
        )
    }
}
