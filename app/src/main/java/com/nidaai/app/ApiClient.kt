package com.nidaai.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class WadehOnlineUser(val userCode: String, val displayName: String)

data class WadehChatMessage(
    val id: Long,
    val body: String,
    val senderCode: String,
    val displayName: String,
    val createdAt: String
)

data class WadehChatBatch(
    val messages: List<WadehChatMessage>,
    val generation: Long
)

data class WadehRtcCredentials(
    val appId: String,
    val channelName: String,
    val uid: Int,
    val token: String,
    val expiresIn: Int
)

data class WadehChannel(
    val code: String,
    val name: String,
    val kind: String
) {
    val displayKind: String
        get() = when (kind) {
            "humanitarian" -> "إنسانية"
            "private" -> "خاصة"
            else -> "عامة"
        }
}

class WadehApiException(message: String, val statusCode: Int = 0) : Exception(message)

object WadehSession {
    private const val PREFS = "wadeh_session"
    private const val TOKEN = "bearer_token"
    private const val DISPLAY_NAME = "display_name"

    fun token(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TOKEN, "").orEmpty()

    fun displayName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(DISPLAY_NAME, "").orEmpty()

    fun save(context: Context, token: String, displayName: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TOKEN, token)
            .putString(DISPLAY_NAME, displayName)
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

object WadehApi {
    private fun JSONObject.objectValue(key: String): JSONObject {
        return when (val value = opt(key)) {
            is JSONObject -> value
            is String -> (org.json.JSONTokener(value).nextValue() as? JSONObject)
                ?: throw WadehApiException("بيانات الخادم غير مكتملة: $key")
            else -> throw WadehApiException("بيانات الخادم غير مكتملة: $key")
        }
    }

    private val baseUrl: String
        get() = BuildConfig.API_BASE_URL.trimEnd('/')

    private suspend fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        token: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) throw WadehApiException("عنوان الخادم غير مضبوط على نسخة التطبيق.")
        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 60000
            setRequestProperty("Accept", "application/json")
            token?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = if (raw.isBlank()) {
                JSONObject()
            } else {
                try {
                    val parsed = org.json.JSONTokener(raw).nextValue()
                    when (parsed) {
                        is JSONObject -> parsed
                        is String -> {
                            val nested = org.json.JSONTokener(parsed).nextValue()
                            nested as? JSONObject
                                ?: throw WadehApiException("استجابة الخادم ليست بصيغة JSON صحيحة.")
                        }
                        else -> throw WadehApiException("استجابة الخادم ليست كائن JSON.")
                    }
                } catch (error: WadehApiException) {
                    throw error
                } catch (_: Exception) {
                    throw WadehApiException(
                        if (status !in 200..299) "تعذر إكمال الطلب إلى الخادم (HTTP $status)." 
                        else "أرسل الخادم استجابة غير متوقعة. تحقق من عنوان الخادم."
                    )
                }
            }
            if (status !in 200..299) {
                throw WadehApiException(json.optString("error").ifBlank { "تعذر إكمال الطلب إلى الخادم." }, status)
            }
            json
        } finally {
            connection.disconnect()
        }
    }

        suspend fun guestLogin(displayName: String): Triple<String, String, String> {
        val result = request("POST", "/api/v1/auth/guest", JSONObject().put("display_name", displayName.trim()))
        val user = result.objectValue("user")
        return Triple(result.getString("token"), user.getString("display_name"), user.getString("user_code"))
    }

    suspend fun currentUser(token: String): Pair<String, String> {
        val user = request("GET", "/api/v1/auth/me", token = token).objectValue("user")
        return user.getString("display_name") to user.optString("user_code")
    }

    suspend fun updateDisplayName(token: String, displayName: String): String {
        val result = request(
            "PATCH",
            "/api/v1/auth/me",
            JSONObject().put("display_name", displayName.trim()),
            token
        )
        return result.getString("display_name")
    }

    suspend fun publicChannels(): List<WadehChannel> {
        val array: JSONArray = request("GET", "/api/v1/channels").getJSONArray("channels")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(WadehChannel(item.getString("code").trim(), item.getString("name"), item.optString("kind", "general")))
            }
        }
    }

    suspend fun joinPublicChannel(token: String, code: String): WadehChannel {
        val result = request("POST", "/api/v1/channels/$code/join", JSONObject(), token)
        val item = result.objectValue("channel")
        return WadehChannel(item.getString("code").trim(), item.getString("name"), item.optString("kind", "general"))
    }

    suspend fun createPrivateChannel(token: String, name: String): WadehChannel {
        val result = request("POST", "/api/v1/channels/private", JSONObject().put("name", name.trim()), token)
        val item = result.getJSONObject("channel")
        return WadehChannel(item.getString("code").trim(), item.getString("name"), item.optString("kind", "private"))
    }

    suspend fun redeemInvitation(token: String, invitationToken: String): WadehChannel {
        val result = request("POST", "/api/v1/invitations/redeem", JSONObject().put("token", invitationToken.trim()), token)
        val item = result.getJSONObject("channel")
        return WadehChannel(item.getString("code").trim(), item.getString("name"), item.optString("kind", "private"))
    }

    suspend fun rtcToken(token: String, channelCode: String): WadehRtcCredentials {
        val result = request(
            "POST",
            "/api/v1/rtc/token",
            JSONObject().put("channel_code", channelCode),
            token
        )
        return WadehRtcCredentials(
            appId = result.getString("app_id"),
            channelName = result.getString("channel_name"),
            uid = result.getInt("uid"),
            token = result.getString("token"),
            expiresIn = result.optInt("expires_in", 3600)
        )
    }


    suspend fun channelMessages(token: String, channelCode: String, afterId: Long = 0): WadehChatBatch {
        val result = request("GET", "/api/v1/messages?channel=$channelCode&after=$afterId", token = token)
        val array = result.optJSONArray("messages") ?: JSONArray()
        val messages = buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(WadehChatMessage(
                    id = item.getLong("id"),
                    body = item.getString("body"),
                    senderCode = item.optString("sender_code", "??"),
                    displayName = item.optString("display_name", ""),
                    createdAt = item.optString("created_at", "")
                ))
            }
        }
        return WadehChatBatch(messages, result.optLong("generation", 1L))
    }

    suspend fun sendChannelMessage(token: String, channelCode: String, message: String): WadehChatMessage {
        val result = request(
            "POST", "/api/v1/messages",
            JSONObject().put("channel_code", channelCode).put("body", message),
            token
        ).getJSONObject("message")
        return WadehChatMessage(
            id = result.getLong("id"),
            body = result.getString("body"),
            senderCode = result.optString("sender_code", "??"),
            displayName = result.optString("display_name", ""),
            createdAt = result.optString("created_at", "")
        )
    }


    suspend fun heartbeat(token: String) {
        request("POST", "/api/v1/presence/heartbeat", JSONObject(), token)
    }

    suspend fun channelNudges(token: String, afterMillis: Long): List<WadehChatMessage> {
        val result = request("GET", "/api/v1/nudges?after=$afterMillis", token = token)
        val array = result.optJSONArray("nudges") ?: JSONArray()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(WadehChatMessage(
                    id = item.getLong("id"),
                    body = item.getString("body"),
                    senderCode = item.optString("sender_code", "??"),
                    displayName = item.optString("display_name", ""),
                    createdAt = item.optString("created_at", "")
                ))
            }
        }
    }

    suspend fun onlineUsers(token: String): List<WadehOnlineUser> {
        val array = request("GET", "/api/v1/presence", token = token).optJSONArray("users") ?: JSONArray()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(WadehOnlineUser(item.optString("user_code"), item.optString("display_name")))
            }
        }
    }

    suspend fun logout(token: String) {
        request("POST", "/api/v1/auth/logout", JSONObject(), token)
    }
}
