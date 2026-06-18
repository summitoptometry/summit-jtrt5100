package com.example.appms.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AuthRepository(context: Context) {
    private val app = context.applicationContext
    private val masterKey = MasterKey.Builder(app)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        app,
        "appms_auth",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun isLoggedIn(): Boolean = prefs.getString(KEY_TOKEN, null) != null

    fun getUsername(): String? = prefs.getString(KEY_USERNAME, null)

    suspend fun login(
        baseUrl: String,
        username: String,
        password: String
    ): Result<LoginProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val root = baseUrl.trim().trimEnd('/')
            if (root.isEmpty()) error("云端域名为空")

            val body = JSONObject().apply {
                put("username", username.trim())
                put("password", password.trim())
            }.toString().toRequestBody(JSON_MEDIA_TYPE)

            val request = Request.Builder()
                .url("$root/jtlogin/verif")
                .post(body)
                .header("Content-Type", "application/json; charset=utf-8")
                .build()

            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = runCatching {
                        JSONObject(text).optString("error")
                    }.getOrNull()
                    error(errMsg?.ifBlank { null } ?: "HTTP ${response.code}")
                }
                val obj = JSONObject(text)
                val orgId = extractOrganizationId(obj)
                val orgName = extractOrganizationName(obj)

                prefs.edit()
                    .putString(KEY_USERNAME, username.trim())
                    .putString(KEY_TOKEN, "session_${System.currentTimeMillis()}")
                    .apply()

                LoginProfile(
                    organizationId = orgId,
                    organizationName = orgName
                )
            }
        }
    }

    fun logout() {
        prefs.edit().clear().apply()
    }
}

data class LoginProfile(
    val organizationId: String,
    val organizationName: String
)

private const val KEY_TOKEN = "token"
private const val KEY_USERNAME = "username"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/** 兼容多种登录响应结构，避免机构 ID 未写入导致上传接口服务端对空对象 `.get`。 */
private fun extractOrganizationId(root: JSONObject, depth: Int = 0): String {
    if (depth > 4) return ""
    for (key in listOf("organization_id", "organizationId", "org_id", "orgId")) {
        if (!root.has(key)) continue
        val v = root.opt(key) ?: continue
        if (v === JSONObject.NULL) continue
        val s = v.toString().trim()
        if (s.isNotEmpty() && !s.equals("null", ignoreCase = true)) return s
    }
    for (nested in listOf("data", "result", "user", "profile", "organization", "org")) {
        root.optJSONObject(nested)?.let { child ->
            val s = extractOrganizationId(child, depth + 1)
            if (s.isNotEmpty()) return s
        }
    }
    return ""
}

private fun extractOrganizationName(root: JSONObject, depth: Int = 0): String {
    if (depth > 4) return ""
    for (key in listOf("organization_name", "organizationName", "org_name")) {
        if (!root.has(key)) continue
        val s = root.optString(key).trim()
        if (s.isNotEmpty() && s != "null") return s
    }
    for (nested in listOf("data", "result", "user", "profile", "organization", "org")) {
        root.optJSONObject(nested)?.let { child ->
            val s = extractOrganizationName(child, depth + 1)
            if (s.isNotEmpty()) return s
        }
    }
    return ""
}
