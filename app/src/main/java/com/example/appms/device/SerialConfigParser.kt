package com.example.appms.device

import com.hoho.android.usbserial.driver.UsbSerialPort

object SerialConfigParser {
    /**
     * 与 `deviceMappings.js` 中 `serialConfig` 一致：
     * parity: `none` | `odd` | `even`；stopBits 为 1 或 2。
     */
    fun fromDeviceMappingJs(
        baudRate: Int,
        dataBits: Int,
        parity: String,
        stopBits: Int
    ): SerialLineConfig = fromFields(
        baud = baudRate,
        dataBits = dataBits,
        parityName = when (parity.lowercase()) {
            "odd" -> "ODD"
            "even" -> "EVEN"
            else -> "NONE"
        },
        stopBitsInt = stopBits
    )

    fun fromFields(
        baud: Int,
        dataBits: Int,
        parityName: String,
        stopBitsInt: Int
    ): SerialLineConfig {
        val parity = when (parityName.uppercase()) {
            "ODD", "O" -> UsbSerialPort.PARITY_ODD
            "EVEN", "E" -> UsbSerialPort.PARITY_EVEN
            else -> UsbSerialPort.PARITY_NONE
        }
        val stop = if (stopBitsInt >= 2) UsbSerialPort.STOPBITS_2 else UsbSerialPort.STOPBITS_1
        val db = dataBits.coerceIn(7, 8)
        return SerialLineConfig(baud, db, parity, stop)
    }
}
