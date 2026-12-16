package com.tvbox.app.platformlive

import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.data.network.NetworkRetryPolicy
import com.tvbox.app.data.network.executeCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * 平台直播纯 Kotlin 网络层。
 *
 * 取代旧 `platformlive.aar`（gomobile JNI）：所有请求走仓库统一 OkHttp 出口
 * （[HttpClients.default]），复用其 DNS/明文守卫/跳转拦截与超时口径。
 * 单测可注入 [client] 指向 MockWebServer，不触碰真实网络。
 */
internal object PlHttp {

    /** 可注入出口；默认复用全局客户端。 */
    @Volatile
    var client: OkHttpClient = HttpClients.default

    suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (name, value) -> if (name.isNotBlank() && value.isNotBlank()) builder.header(name, value) }
        client.executeCancellable(builder.build(), NetworkRetryPolicy.IdempotentGet).use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.string()
        }
    }

    suspend fun getJson(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): JsonObject {
        val text = getText(url, headers)
        val element = runCatching { JSON.parseToJsonElement(text) }.getOrNull()
        return element as? JsonObject ?: throw IOException("接口返回的不是 JSON 对象")
    }

    suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().apply {
            form.forEach { (name, value) -> add(name, value) }
        }.build()
        val builder = Request.Builder().url(url).post(body)
        headers.forEach { (name, value) -> if (name.isNotBlank() && value.isNotBlank()) builder.header(name, value) }
        client.executeCancellable(builder.build()).use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.string()
        }
    }

    /** JSON POST（虎牙 anonymousLogin 等接口用）。 */
    suspend fun postJson(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val requestBody = body.toRequestBody("application/json; charset=utf-8".toMediaType())
        val builder = Request.Builder().url(url).post(requestBody)
        headers.forEach { (name, value) -> if (name.isNotBlank() && value.isNotBlank()) builder.header(name, value) }
        client.executeCancellable(builder.build()).use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.string()
        }
    }

    /** 二进制 POST（虎牙 WUP 用 application/x-wup）。 */
    suspend fun postBytes(
        url: String,
        body: ByteArray,
        contentType: String,
        headers: Map<String, String> = emptyMap(),
    ): ByteArray = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).post(body.toRequestBody(contentType.toMediaType()))
        headers.forEach { (name, value) -> if (name.isNotBlank() && value.isNotBlank()) builder.header(name, value) }
        client.executeCancellable(builder.build()).use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body.bytes()
        }
    }

    private val JSON = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }
}

/** 宽松取对象：缺失或类型不符时返回 null，避免单字段异常拖垮整页。 */
internal fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

internal fun JsonElement?.arrOrNull(): JsonArray? = this as? JsonArray

/** 取字符串字段；数字/布尔按字面量返回，空值与 null 返回空串。 */
internal fun JsonObject?.text(key: String): String {
    val element = this?.get(key) ?: return ""
    return when (element) {
        is JsonNull -> ""
        is JsonPrimitive -> element.content
        else -> element.toString()
    }.trim()
}

internal fun JsonObject?.int(key: String, fallback: Int = 0): Int {
    val raw = text(key)
    return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt() ?: fallback
}

/** 取整数：兼容数字、数字串、小数（截断），失败返回 null。 */
internal fun JsonElement?.intOrNull(): Int? {
    val raw = when (this) {
        is JsonNull -> return null
        is JsonPrimitive -> content
        else -> return null
    }.trim()
    return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt()
}

internal fun JsonObject?.objectOrNull(key: String): JsonObject? = this?.get(key).objOrNull()

internal fun JsonObject?.arrayOrNull(key: String): JsonArray? = this?.get(key).arrOrNull()
