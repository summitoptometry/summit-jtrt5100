package com.example.appms.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.appms.device.SerialLineConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "appms_settings")

class PreferencesRepository(private val context: Context) {

    /** 未单独保存串口参数时，按当前所选设备目录预设推导（与默认设备 RT5100 一致）。 */
    private fun serialDefaultsFor(prefs: Preferences): SerialLineConfig {
        val id = prefs[KEY_DEVICE_ID] ?: DeviceCatalog.defaultDevice().id
        return DeviceCatalog.findById(id)?.serialPreset ?: SerialLineConfig.DEFAULT_9600_8N1
    }

    private fun defaultControlLineFor(prefs: Preferences): String {
        val id = prefs[KEY_DEVICE_ID] ?: DeviceCatalog.defaultDevice().id
        return if (id == "nidek_rt5100") "DTR_RTS" else "NONE"
    }
    val cloudUploadUrl: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_CLOUD_URL] ?: DEFAULT_LEGACY_CLOUD_URL
    }

    val baseUrl: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_BASE_URL] ?: DEFAULT_BASE_URL
    }

    val selectedDeviceId: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_DEVICE_ID] ?: DeviceCatalog.defaultDevice().id
    }

    val organizationId: Flow<String> = context.dataStore.data.map { it[KEY_ORG_ID] ?: "" }
    val organizationName: Flow<String> = context.dataStore.data.map { it[KEY_ORG_NAME] ?: "" }

    val tcpHost: Flow<String> = context.dataStore.data.map { it[KEY_TCP_HOST] ?: "" }
    val tcpPort: Flow<Int> = context.dataStore.data.map { it[KEY_TCP_PORT] ?: 5000 }

    val baudRate: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_BAUD] ?: serialDefaultsFor(prefs).baudRate
    }
    val dataBits: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_DATA_BITS] ?: serialDefaultsFor(prefs).dataBits
    }
    val parityName: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_PARITY] ?: serialDefaultsFor(prefs).parityDisplayName()
    }
    val stopBits: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_STOP_BITS] ?: serialDefaultsFor(prefs).stopBitsDisplay()
    }
    val controlLineMode: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_CONTROL_LINE_MODE] ?: defaultControlLineFor(prefs)
    }

    suspend fun setCloudUploadUrl(url: String) {
        context.dataStore.edit { it[KEY_CLOUD_URL] = url.trim() }
    }

    suspend fun setBaseUrl(url: String) {
        context.dataStore.edit { it[KEY_BASE_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setSelectedDeviceId(id: String) {
        context.dataStore.edit { it[KEY_DEVICE_ID] = id }
    }

    suspend fun setOrganizationId(id: String) {
        context.dataStore.edit { it[KEY_ORG_ID] = id.trim() }
    }

    suspend fun setOrganizationName(name: String) {
        context.dataStore.edit { it[KEY_ORG_NAME] = name.trim() }
    }

    suspend fun setTcpHost(host: String) {
        context.dataStore.edit { it[KEY_TCP_HOST] = host.trim() }
    }

    suspend fun setTcpPort(port: Int) {
        context.dataStore.edit { it[KEY_TCP_PORT] = port }
    }

    suspend fun setBaudRate(rate: Int) {
        context.dataStore.edit { it[KEY_BAUD] = rate }
    }

    suspend fun setDataBits(bits: Int) {
        context.dataStore.edit { it[KEY_DATA_BITS] = bits.coerceIn(7, 8) }
    }

    suspend fun setParityName(name: String) {
        context.dataStore.edit { it[KEY_PARITY] = name.uppercase() }
    }

    suspend fun setStopBits(bits: Int) {
        context.dataStore.edit { it[KEY_STOP_BITS] = if (bits >= 2) 2 else 1 }
    }

    suspend fun setControlLineMode(mode: String) {
        context.dataStore.edit { it[KEY_CONTROL_LINE_MODE] = mode.uppercase() }
    }

    /** 进入「设备设置」页时校验；默认首次为 123456，可在设置内修改。 */
    suspend fun verifyDeviceSettingsPassword(input: String): Boolean {
        val stored = context.dataStore.data.first()[KEY_DEVICE_SETTINGS_PW]
            ?: DEFAULT_DEVICE_SETTINGS_PASSWORD
        return stored == input.trim()
    }

    suspend fun setDeviceSettingsPassword(newPassword: String) {
        val p = newPassword.trim()
        if (p.isNotEmpty()) {
            context.dataStore.edit { it[KEY_DEVICE_SETTINGS_PW] = p }
        }
    }

    companion object {
        const val DEFAULT_DEVICE_SETTINGS_PASSWORD = "123456"
        const val DEFAULT_BASE_URL = "https://aiforoptometry.com"
        /** 兼容旧版单字段完整 URL */
        const val DEFAULT_LEGACY_CLOUD_URL = "https://aiforoptometry.com/jt/filePatientid"

        private val KEY_CLOUD_URL = stringPreferencesKey("cloud_upload_url")
        private val KEY_BASE_URL = stringPreferencesKey("base_url")
        private val KEY_DEVICE_ID = stringPreferencesKey("selected_device_id")
        private val KEY_ORG_ID = stringPreferencesKey("organization_id")
        private val KEY_ORG_NAME = stringPreferencesKey("organization_name")
        private val KEY_TCP_HOST = stringPreferencesKey("tcp_host")
        private val KEY_TCP_PORT = intPreferencesKey("tcp_port")
        private val KEY_BAUD = intPreferencesKey("baud_rate")
        private val KEY_DATA_BITS = intPreferencesKey("data_bits")
        private val KEY_PARITY = stringPreferencesKey("parity_name")
        private val KEY_STOP_BITS = intPreferencesKey("stop_bits")
        private val KEY_CONTROL_LINE_MODE = stringPreferencesKey("control_line_mode")
        private val KEY_DEVICE_SETTINGS_PW = stringPreferencesKey("device_settings_password")
    }
}
