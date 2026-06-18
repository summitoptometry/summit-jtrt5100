package com.example.appms.data

data class BackendDeviceConfig(
    val brand: String,
    val model: String,
    val connectionType: String,
    val baudRate: Int? = null,
    val dataBits: Int? = null,
    val parity: String? = null,
    val stopBits: Int? = null,
    val tcpHost: String? = null,
    val tcpPort: Int? = null
)
