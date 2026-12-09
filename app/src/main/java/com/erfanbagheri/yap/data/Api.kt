package com.erfanbagheri.yap.data

import com.erfanbagheri.yap.BuildConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class ApiException(
    val status: Int,
    val code: String? = null,
    message: String? = null,
) : Exception(message ?: code ?: "http_$status")

class Api(private val prefs: Prefs) {
    val baseUrl: String = BuildConfig.BASE_URL.trimEnd('/')
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private suspend fun call(method: String, path: String, body: JsonObject? = null): JsonObject =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val builder = Request.Builder().url(baseUrl + path)
        prefs.token?.let { builder.header("Authorization", "Bearer $it") }
        val jsonBody = (body ?: buildJsonObject { }).toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = when (method) {
            "GET" -> builder.get().build()
            "POST" -> builder.post(jsonBody).build()
            "PATCH" -> builder.patch(jsonBody).build()
            "DELETE" -> builder.delete().build()
            else -> error("bad method $method")
        }
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val obj = if (text.isBlank()) buildJsonObject { }
                else runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { buildJsonObject { } }
                if (!response.isSuccessful) {
                    throw ApiException(
                        response.code,
                        obj["code"]?.jsonPrimitive?.contentOrNull,
                        obj["message"]?.jsonPrimitive?.contentOrNull,
                    )
                }
                obj
            }
        }

    private suspend inline fun <reified T> decode(obj: JsonObject): T = json.decodeFromJsonElement(obj)

    suspend fun register(username: String, password: String, displayName: String): AuthResponse =
        decode(call("POST", "/api/register", buildJsonObject {
            put("username", username)
            put("password", password)
            put("displayName", displayName)
        }))

    suspend fun login(username: String, password: String): AuthResponse =
        decode(call("POST", "/api/login", buildJsonObject {
            put("username", username)
            put("password", password)
        }))

    suspend fun me(): UserDto = decode<UserResponse>(call("GET", "/api/me")).user

    suspend fun patchMe(displayName: String? = null, password: String? = null, currentPassword: String? = null): UserDto =
        decode<UserResponse>(call("PATCH", "/api/me", buildJsonObject {
            if (displayName != null) put("displayName", displayName)
            if (password != null) put("password", password)
            if (currentPassword != null) put("currentPassword", currentPassword)
        })).user

    suspend fun chats(): List<ChatDto> = decode<ChatsResponse>(call("GET", "/api/chats")).chats

    suspend fun createDm(username: String): ChatDto =
        decode<ChatResponse>(call("POST", "/api/chats", buildJsonObject {
            put("type", "dm")
            put("username", username)
        })).chat

    suspend fun messages(chatId: String, after: Long): MessagesResponse =
        decode(call("GET", "/api/chats/$chatId/messages?after=$after&limit=50"))

    suspend fun markRead(chatId: String, upTo: Long) {
        call("POST", "/api/chats/$chatId/read", buildJsonObject { put("upTo", upTo) })
    }

    suspend fun findUser(username: String): UserDto = decode<UserResponse>(call("GET", "/api/users/$username")).user

    suspend fun registerDevice(fcmToken: String) {
        call("POST", "/api/devices", buildJsonObject {
            put("fcmToken", fcmToken)
            put("platform", "android")
        })
    }
}
