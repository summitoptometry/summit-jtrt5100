package com.example.appms.data

import com.example.appms.device.SerialConfigParser
import com.example.appms.device.SerialLineConfig

/**
 * 与 `deviceMappings.js` 同步：品牌、型号、connectionType、serialConfig。
 * 云端域名为 https://aiforoptometry.com
 */
data class DeviceEntry(
    val id: String,
    val brand: String,
    val model: String,
    val connectionType: String,
    val supportsSerialTransport: Boolean,
    val serialPreset: SerialLineConfig?,
    val uploadPath: String,
    val uploadNote: String
)

object DeviceCatalog {
    private val s9600_8n1 = SerialConfigParser.fromDeviceMappingJs(9600, 8, "none", 1)

    val entries: List<DeviceEntry> = listOf(
        DeviceEntry(
            "jumu_rm160", "巨目", "RM160", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        ),
        DeviceEntry(
            "jumu_ar1", "巨目", "AR1", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        ),
        DeviceEntry(
            "fali_fr8900", "法里奥", "FR8900", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        ),
        DeviceEntry(
            "fali_fkr8900", "法里奥", "FKR8900", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        ),
        DeviceEntry(
            "fali_fr710", "法里奥", "FR710", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        ),
        DeviceEntry(
            "tianle_rm8900", "天乐", "RM8900", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        ),
        DeviceEntry(
            "nidek_ar1rs", "尼德克", "AR1RS", "serial", true,
            SerialConfigParser.fromDeviceMappingJs(9600, 8, "odd", 1),
            "/jt/filePatientid", "deviceMappings.js · parity odd"
        ),
        DeviceEntry(
            "nidek_ar1", "尼德克", "AR1", "folderWithPatientId", false,
            null, "/jt/filePatientid", "deviceMappings.js · 无 serialConfig"
        ),
        DeviceEntry(
            "nidek_rt5100", "尼德克", "RT5100", "serial", true,
            SerialConfigParser.fromDeviceMappingJs(2400, 7, "even", 2),
            "/jt/filePatientid", "deviceMappings.js · 2400 7E2"
        ),
        DeviceEntry(
            "nidek_nt510", "尼德克", "NT510", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        ),
        DeviceEntry(
            "jsl_ar800a", "杰士隆", "AR800A", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        ),
        DeviceEntry(
            "jsl_ar1", "杰士隆", "AR1", "serial", true,
            s9600_8n1, "/jt/filePatientid", "deviceMappings.js · serial"
        )
    )

    fun findById(id: String): DeviceEntry? = entries.firstOrNull { it.id == id }

    /** 登录后、未在设置中另选设备时的默认：尼德克 RT5100 */
    fun defaultDevice(): DeviceEntry =
        findById("nidek_rt5100") ?: entries.first()
}
