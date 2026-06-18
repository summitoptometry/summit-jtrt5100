package com.example.appms.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class CloudUploadRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * 串口类设备：`POST /jt/filePatientid`，Body 与后端 `json.loads(request.body)` 键名一致。
     * 必填：`brand`、`device`、`patientGkid`（机构名+患者编号）、`file_content`（仪器原始字符串）、`organizationId`（建议）。
     */
    suspend fun uploadFilePatientId(
        fullUrl: String,
        brand: String,
        deviceModel: String,
        patientGkid: String,
        organizationId: String,
        organizationName: String,
        fileContent: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject().apply {
                put("brand", brand)
                put("device", deviceModel)
                putOrganizationId(organizationId)
                val on = organizationName.trim()
                if (on.isNotEmpty()) put("organizationName", on)
                put("patientGkid", patientGkid)
                put("file_content", fileContent)
            }.toString()

            val body = json.toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(fullUrl)
                .post(body)
                .header("Content-Type", "application/json; charset=utf-8")
                .build()

            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}: $text")
                }
                text
            }
        }
    }

    /** `folder` 类型：文档第二节 `/jt/file`，无 patientGkid。 */
    suspend fun uploadFolderFile(
        fullUrl: String,
        brand: String,
        deviceModel: String,
        organizationId: String,
        organizationName: String,
        fileContent: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject().apply {
                put("brand", brand)
                put("device", deviceModel)
                putOrganizationId(organizationId)
                put("organizationName", organizationName)
                put("file_content", fileContent)
            }.toString()

            val body = json.toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(fullUrl)
                .post(body)
                .header("Content-Type", "application/json; charset=utf-8")
                .build()

            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}: $text")
                }
                text
            }
        }
    }

    /**
     * 从后端获取设备映射，优先尝试新接口，其次兼容旧接口。
     * 新接口：
     * - GET /jt-device/options/
     * - POST /jt-device/list/
     * 旧接口：
     * - GET /jt/deviceMappings
     * - GET /jt/devices
     */
    suspend fun fetchDeviceConfigs(baseUrl: String): Result<List<BackendDeviceConfig>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val root = baseUrl.trim().trimEnd('/')
                val candidates = listOf(
                    RequestSpec(
                        method = "GET",
                        url = "$root/jt-device/options/"
                    ),
                    RequestSpec(
                        method = "POST",
                        url = "$root/jt-device/list/",
                        jsonBody = JSONObject().apply {
                            put("page", 1)
                            put("page_size", 200)
                        }.toString()
                    ),
                    RequestSpec(
                        method = "GET",
                        url = "$root/jt/deviceMappings"
                    ),
                    RequestSpec(
                        method = "GET",
                        url = "$root/jt/devices"
                    )
                )
                var lastError: String? = null
                for (spec in candidates) {
                    try {
                        val builder = Request.Builder().url(spec.url)
                        when (spec.method) {
                            "POST" -> {
                                val body = (spec.jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE)
                                builder.post(body)
                                builder.header("Content-Type", "application/json; charset=utf-8")
                            }
                            else -> builder.get()
                        }
                        val request = builder.build()
                        client.newCall(request).execute().use { response ->
                            val text = response.body?.string().orEmpty()
                            if (!response.isSuccessful) {
                                lastError = "HTTP ${response.code}"
                                return@use
                            }
                            val parsed = parseDeviceConfigs(text)
                            if (parsed.isNotEmpty()) return@runCatching parsed
                        }
                    } catch (e: Exception) {
                        lastError = e.message
                    }
                }
                error(lastError ?: "未获取到设备配置")
            }
        }

    /** 兼容旧版演示字段（非文档格式） */
    suspend fun uploadExaminationLegacy(
        uploadUrl: String,
        patientId: String,
        rawPayload: String,
        sourceLabel: String,
        username: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject().apply {
                put("patientId", patientId)
                put("rawData", rawPayload)
                put("deviceSource", sourceLabel)
                put("operator", username ?: "")
                put("timestamp", System.currentTimeMillis())
            }.toString()

            val body = json.toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(uploadUrl)
                .post(body)
                .header("Content-Type", "application/json; charset=utf-8")
                .build()

            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}: $text")
                }
                text
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/** 与后端 `organizationId` 对齐：纯数字用 JSON 数字；空则省略键，避免传空字符串导致服务端逻辑异常。 */
private fun JSONObject.putOrganizationId(raw: String) {
    val t = raw.trim()
    if (t.isEmpty()) return
    val n = t.toLongOrNull()
    if (n != null) put("organizationId", n)
    else put("organizationId", t)
}

private fun parseDeviceConfigs(text: String): List<BackendDeviceConfig> {
    val trimmed = text.trim()
    if (trimmed.startsWith("{")) {
        val root = JSONObject(trimmed)
        parseWrappedPayload(root)?.let { wrapped ->
            if (wrapped.isNotEmpty()) return wrapped
        }
        return parseNestedMapping(root)
    }
    if (trimmed.startsWith("[")) {
        val arr = JSONArray(trimmed)
        return parseArrayMapping(arr)
    }
    return emptyList()
}

private fun parseNestedMapping(root: JSONObject): List<BackendDeviceConfig> {
    val out = mutableListOf<BackendDeviceConfig>()
    val brands = root.keys()
    while (brands.hasNext()) {
        val brand = brands.next()
        val modelsObj = root.optJSONObject(brand) ?: continue
        val models = modelsObj.keys()
        while (models.hasNext()) {
            val model = models.next()
            val item = modelsObj.optJSONObject(model) ?: continue
            val serial = item.optJSONObject("serialConfig")
                ?: item.optJSONObject("serial_config")
                ?: item.optJSONObject("serial")
            val lan = item.optJSONObject("lanConfig")
                ?: item.optJSONObject("lan_config")
                ?: item.optJSONObject("lan")
            out += BackendDeviceConfig(
                brand = brand,
                model = model,
                connectionType = item.optStringAny("connectionType", "connection_type")
                    .ifBlank { "serial" },
                baudRate = serial?.optIntAny("baudRate", "baud_rate")
                    ?: item.optIntAny("baudRate", "baud_rate"),
                dataBits = serial?.optIntAny("dataBits", "data_bits")
                    ?: item.optIntAny("dataBits", "data_bits"),
                parity = serial?.optStringAny("parity"),
                stopBits = serial?.optIntAny("stopBits", "stop_bits")
                    ?: item.optIntAny("stopBits", "stop_bits"),
                tcpHost = lan?.optStringAny("host", "ip", "address", "server"),
                tcpPort = lan?.optIntAny("port")
                    ?: item.optIntAny("tcp_port", "port")
            )
        }
    }
    return out
}

private fun parseArrayMapping(arr: JSONArray): List<BackendDeviceConfig> {
    val out = mutableListOf<BackendDeviceConfig>()
    for (i in 0 until arr.length()) {
        val item = arr.optJSONObject(i) ?: continue
        val serial = item.optJSONObject("serialConfig")
            ?: item.optJSONObject("serial_config")
            ?: item.optJSONObject("serial")
        val lan = item.optJSONObject("lanConfig")
            ?: item.optJSONObject("lan_config")
            ?: item.optJSONObject("lan")
        out += BackendDeviceConfig(
            brand = item.optStringAny("brand"),
            model = item.optStringAny("model", "model_name", "device", "device_model"),
            connectionType = item.optStringAny("connectionType", "connection_type")
                .ifBlank { "serial" },
            baudRate = serial?.optIntAny("baudRate", "baud_rate")
                ?: item.optIntAny("baudRate", "baud_rate"),
            dataBits = serial?.optIntAny("dataBits", "data_bits")
                ?: item.optIntAny("dataBits", "data_bits"),
            parity = serial?.optStringAny("parity")
                ?: item.optStringAny("parity").ifBlank { null },
            stopBits = serial?.optIntAny("stopBits", "stop_bits")
                ?: item.optIntAny("stopBits", "stop_bits"),
            tcpHost = lan?.optStringAny("host", "ip", "address", "server")
                ?: item.optStringAny("tcp_host", "host", "ip").ifBlank { null },
            tcpPort = lan?.optIntAny("port")
                ?: item.optIntAny("tcp_port", "port")
        )
    }
    return out
}

private fun JSONObject.optIntOrNull(name: String): Int? =
    if (!has(name)) null else optInt(name)

private fun JSONObject.optStringOrNull(name: String): String? =
    if (has(name)) optString(name) else null

private fun JSONObject.optStringAny(vararg keys: String): String {
    for (key in keys) {
        if (has(key)) {
            return opt(key)?.toString()?.trim().orEmpty()
        }
    }
    return ""
}

private fun JSONObject.optIntAny(vararg keys: String): Int? {
    for (key in keys) {
        if (!has(key)) continue
        val raw = opt(key) ?: continue
        when (raw) {
            is Number -> return raw.toInt()
            is String -> raw.trim().toIntOrNull()?.let { return it }
        }
    }
    return null
}

private fun parseWrappedPayload(root: JSONObject): List<BackendDeviceConfig>? {
    val directList = root.optJSONArray("list")
    if (directList != null) return parseArrayMapping(directList)

    val data = root.optJSONObject("data") ?: return null
    data.optJSONArray("list")?.let { list ->
        return parseArrayMapping(list)
    }
    data.optJSONObject("brand_model_map")?.let { map ->
        return parseNestedMapping(map)
    }
    return null
}

private data class RequestSpec(
    val method: String,
    val url: String,
    val jsonBody: String? = null
)
