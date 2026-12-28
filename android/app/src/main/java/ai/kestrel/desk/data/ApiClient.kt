package ai.kestrel.desk.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val statusCode: Int, override val message: String) : IOException(message)

class ApiClient {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        isLenient = true
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(55, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(70, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun normalizedBase(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "Enter your execution desk URL" }
        val parsed = trimmed.toHttpUrlOrNull() ?: throw IllegalArgumentException("That desk URL is not valid")
        require(parsed.scheme == "https" || parsed.host in LOCAL_HOSTS) {
            "Use HTTPS for a remote desk. Cleartext HTTP is only allowed for localhost or the Android emulator host 10.0.2.2"
        }
        return trimmed
    }

    private fun url(base: String, path: String): String = normalizedBase(base) + path

    private fun request(base: String, path: String, key: String): Request.Builder =
        Request.Builder()
            .url(url(base, path))
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")

    private suspend inline fun <reified T> execute(request: Request): T = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content
                }.getOrNull() ?: "Desk returned HTTP ${response.code}"
                throw ApiException(response.code, detail)
            }
            if (body.isBlank()) throw ApiException(response.code, "Desk returned an empty response")
            json.decodeFromString<T>(body)
        }
    }

    suspend fun health(base: String): HealthDto {
        val request = Request.Builder().url(url(base, "/api/v1/health")).get().build()
        return execute(request)
    }

    suspend fun snapshot(base: String, key: String): Snapshot =
        execute(request(base, "/api/v1/snapshot", key).get().build())

    suspend fun connect(base: String, key: String, payload: ConnectRequest): Snapshot {
        val body = json.encodeToString(payload).toRequestBody(jsonMedia)
        return execute(request(base, "/api/v1/account/connect", key).post(body).build())
    }

    suspend fun disconnect(base: String, key: String): Snapshot =
        execute(request(base, "/api/v1/account/disconnect", key).post(ByteArray(0).toRequestBody(null)).build())

    suspend fun arm(base: String, key: String, armed: Boolean, flatten: Boolean = false): Snapshot {
        val body = json.encodeToString(ArmRequest(armed, flatten)).toRequestBody(jsonMedia)
        return execute(request(base, "/api/v1/trading/arm", key).post(body).build())
    }

    suspend fun flatten(base: String, key: String): Snapshot =
        execute(request(base, "/api/v1/trading/flatten", key).post(ByteArray(0).toRequestBody(null)).build())

    suspend fun closePosition(base: String, key: String, positionId: String): Snapshot =
        execute(request(base, "/api/v1/trading/close/$positionId", key).post(ByteArray(0).toRequestBody(null)).build())

    suspend fun patchSettings(base: String, key: String, patch: JsonObject): Snapshot {
        val body = patch.toString().toRequestBody(jsonMedia)
        return execute(request(base, "/api/v1/settings", key).patch(body).build())
    }

    suspend fun trades(base: String, key: String, limit: Int = 150): TradesResponse =
        execute(request(base, "/api/v1/trades?limit=$limit", key).get().build())

    suspend fun tradeDetail(base: String, key: String, tradeId: Int): TradeDto =
        execute(request(base, "/api/v1/trades/$tradeId", key).get().build())

    fun websocketUrl(base: String): String {
        val normal = normalizedBase(base)
        val ws = when {
            normal.startsWith("https://") -> "wss://" + normal.removePrefix("https://")
            normal.startsWith("http://") -> "ws://" + normal.removePrefix("http://")
            else -> normal
        }
        return "$ws/ws/live"
    }

    companion object {
        val LOCAL_HOSTS = setOf("10.0.2.2", "localhost", "127.0.0.1")
    }
}

fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.content
fun JsonElement?.pretty(): String = this?.toString() ?: ""
