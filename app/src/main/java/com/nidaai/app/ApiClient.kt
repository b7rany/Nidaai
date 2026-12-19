package com.nidaai.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class WadehRtcCredentials(
    val appId: String,
    val channelName: String,
    val uid: Int,
    val token: String,
    val expiresIn: Int
)

data class WadehSecurityQuestion(val id: String, val label: String)
data class WadehAccountResult(val token: String, val displayName: String, val publicId: String, val accountRole: String)
data class WadehUserProfile(val displayName: String, val publicId: String, val accountRole: String)
data class WadehAdminUser(val publicId: String, val displayName: String, val accountRole: String, val isActive: Boolean)
data class WadehAdminChannel(val id: Long, val code: String, val name: String, val kind: String, val visibility: String, val isActive: Boolean)
data class WadehAuditEntry(val action: String, val targetPublicId: String, val actorPublicId: String, val actorName: String, val createdAt: String)
data class WadehChannelMember(
    val publicId: String,
    val displayName: String,
    val role: String,
    val joinedAt: String
)
data class WadehChannelMembers(
    val myRole: String,
    val members: List<WadehChannelMember>,
    val onlineCount: Int = 0
)
data class WadehMessage(
    val id: Long,
    val body: String,
    val senderName: String,
    val senderPublicId: String,
    val createdAt: String
)
data class WadehStatistics(
    val activeAccounts: Int,
    val activeChannels: Int,
    val totalMessages: Int,
    val channelMemberships: Int,
    val activeVoiceUsers: Int = 0,
    val totalVoiceMinutes: Long = 0
)
data class WadehActivityEntry(val id: Long, val eventType: String, val channelCode: String, val channelName: String, val createdAt: String)
data class WadehNotification(val id: Long, val type: String, val title: String, val body: String, val isRead: Boolean, val createdAt: String)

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
    private const val PUBLIC_ID = "public_id"
    private const val ACCOUNT_ROLE = "account_role"

    fun token(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TOKEN, "").orEmpty()

    fun displayName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(DISPLAY_NAME, "").orEmpty()

    fun publicId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PUBLIC_ID, "").orEmpty()

    fun accountRole(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACCOUNT_ROLE, "user").orEmpty()

    fun save(context: Context, token: String, displayName: String, publicId: String = "", accountRole: String = "user") {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TOKEN, token)
            .putString(DISPLAY_NAME, displayName)
            .putString(PUBLIC_ID, publicId)
            .putString(ACCOUNT_ROLE, accountRole)
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

object WadehApi {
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
            val json = if (raw.isBlank()) JSONObject() else JSONObject(raw)
            if (status !in 200..299) {
                throw WadehApiException(json.optString("error").ifBlank { "تعذر إكمال الطلب إلى الخادم." }, status)
            }
            json
        } finally {
            connection.disconnect()
        }
    }

    suspend fun securityQuestions(): List<WadehSecurityQuestion> {
        val array = request("GET", "/api/v2/auth/questions").getJSONArray("questions")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(WadehSecurityQuestion(item.getString("id"), item.getString("label")))
            }
        }
    }

    suspend fun register(publicId: String, displayName: String, password: String, questionId: String, answer: String): WadehAccountResult {
        val body = JSONObject()
            .put("public_id", normalizeDigits(publicId.trim()))
            .put("display_name", displayName.trim())
            .put("password", normalizeDigits(password))
            .put("secret_question_id", questionId)
            .put("secret_answer", answer.trim())
        val result = request("POST", "/api/v2/auth/register", body)
        val user = result.getJSONObject("user")
        return WadehAccountResult(
            result.getString("token"),
            user.getString("display_name"),
            user.getString("public_id").trim(),
            user.optString("account_role", "user")
        )
    }

    suspend fun login(publicId: String, password: String): WadehAccountResult {
        val body = JSONObject()
            .put("public_id", normalizeDigits(publicId.trim()))
            .put("password", normalizeDigits(password))
        val result = request("POST", "/api/v2/auth/login", body)
        val user = result.getJSONObject("user")
        return WadehAccountResult(
            result.getString("token"),
            user.getString("display_name"),
            user.getString("public_id").trim(),
            user.optString("account_role", "user")
        )
    }

    suspend fun recoveryQuestion(publicId: String): WadehSecurityQuestion {
        val normalizedId = normalizeDigits(publicId.trim())
        val result = request("GET", "/api/v2/auth/recovery-question?public_id=$normalizedId")
        val question = result.getJSONObject("question")
        return WadehSecurityQuestion(question.getString("id"), question.getString("label"))
    }

    suspend fun recoverAccount(publicId: String, answer: String, newPassword: String) {
        request(
            "POST",
            "/api/v2/auth/recover",
            JSONObject()
                .put("public_id", normalizeDigits(publicId.trim()))
                .put("secret_answer", answer.trim())
                .put("new_password", normalizeDigits(newPassword))
        )
    }

    suspend fun setupRecovery(token: String, questionId: String, answer: String) {
        request(
            "POST",
            "/api/v2/auth/recovery-setup",
            JSONObject().put("secret_question_id", questionId).put("secret_answer", answer.trim()),
            token
        )
    }

    suspend fun updateProfile(token: String, displayName: String): String {
        val user = request(
            "PATCH",
            "/api/v2/auth/profile",
            JSONObject().put("display_name", displayName.trim()),
            token
        ).getJSONObject("user")
        return user.optString("display_name")
    }

    suspend fun changePassword(token: String, oldPassword: String, newPassword: String) {
        request(
            "POST",
            "/api/v2/auth/password",
            JSONObject()
                .put("old_password", normalizeDigits(oldPassword))
                .put("new_password", normalizeDigits(newPassword)),
            token
        )
    }

    suspend fun currentUser(token: String): WadehUserProfile {
        val user = request("GET", "/api/v1/auth/me", token = token).getJSONObject("user")
        return WadehUserProfile(
            user.optString("display_name"),
            user.optString("public_id").trim(),
            user.optString("account_role", "user")
        )
    }

    suspend fun adminUsers(token: String): List<WadehAdminUser> {
        val array = request("GET", "/api/v2/admin/users", token = token).getJSONArray("users")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    WadehAdminUser(
                        item.getString("public_id").trim(),
                        item.getString("display_name"),
                        item.optString("account_role", "user"),
                        item.optBoolean("is_active", true)
                    )
                )
            }
        }
    }

    suspend fun adminChannels(token: String): List<WadehAdminChannel> {
        val array = request("GET", "/api/v1/admin/channels", token = token).getJSONArray("channels")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(WadehAdminChannel(
                    id = item.getLong("id"),
                    code = item.getString("code").trim(),
                    name = item.getString("name"),
                    kind = item.optString("kind", "general"),
                    visibility = item.optString("visibility", "public"),
                    isActive = item.optBoolean("is_active", true)
                ))
            }
        }
    }

    suspend fun createAdminChannel(token: String, code: String, name: String, kind: String, visibility: String) {
        request("POST", "/api/v1/admin/channels",
            JSONObject().put("code", code.trim()).put("name", name.trim()).put("kind", kind).put("visibility", visibility),
            token
        )
    }

    suspend fun updateAdminChannel(token: String, id: Long, name: String? = null, active: Boolean? = null) {
        val body = JSONObject()
        name?.let { body.put("name", it.trim()) }
        active?.let { body.put("is_active", it) }
        request("PATCH", "/api/v1/admin/channels/$id", body, token)
    }

    suspend fun adminAudit(token: String): List<WadehAuditEntry> {
        val array = request("GET", "/api/v2/admin/audit", token = token).getJSONArray("entries")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    WadehAuditEntry(
                        action = item.optString("action"),
                        targetPublicId = item.optString("target_public_id"),
                        actorPublicId = item.optString("actor_public_id"),
                        actorName = item.optString("actor_name"),
                        createdAt = item.optString("created_at")
                    )
                )
            }
        }
    }

    suspend fun adminDelegationEnabled(token: String): Boolean =
        request("GET", "/api/v2/admin/delegation", token = token)
            .getJSONObject("delegation").optBoolean("enabled", false)

    suspend fun setAdminDelegation(token: String, enabled: Boolean) {
        request("POST", "/api/v2/admin/delegation", JSONObject().put("enabled", enabled), token)
    }

    suspend fun updateAdminUser(token: String, publicId: String, active: Boolean) {
        request(
            "PATCH",
            "/api/v2/admin/users/$publicId",
            JSONObject().put("is_active", active),
            token
        )
    }

    suspend fun statistics(token: String): WadehStatistics {
        val result = request("GET", "/api/v1/stats", token = token).getJSONObject("statistics")
        return WadehStatistics(
            activeAccounts = result.optInt("active_accounts"),
            activeChannels = result.optInt("active_channels"),
            totalMessages = result.optInt("total_messages"),
            channelMemberships = result.optInt("channel_memberships"),
            activeVoiceUsers = result.optInt("active_voice_users"),
            totalVoiceMinutes = result.optLong("total_voice_minutes")
        )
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
        val item = result.getJSONObject("channel")
        return WadehChannel(item.getString("code").trim(), item.getString("name"), item.optString("kind", "general"))
    }

    suspend fun leaveChannel(token: String, channelCode: String) {
        request("POST", "/api/v1/channels/$channelCode/leave", JSONObject(), token)
    }

    suspend fun createPrivateChannel(token: String, name: String): WadehChannel {
        val result = request("POST", "/api/v1/channels/private", JSONObject().put("name", name.trim()), token)
        val item = result.getJSONObject("channel")
        return WadehChannel(item.getString("code").trim(), item.getString("name"), item.optString("kind", "private"))
    }

    suspend fun createChannelInvitation(token: String, channelCode: String): String {
        val result = request(
            "POST",
            "/api/v1/channels/$channelCode/invitations",
            JSONObject().put("expires_in_hours", 24).put("max_uses", 10),
            token
        )
        return result.getJSONObject("invitation").getString("token")
    }

    suspend fun redeemInvitation(token: String, invitationToken: String): WadehChannel {
        val result = request("POST", "/api/v1/invitations/redeem", JSONObject().put("token", invitationToken.trim()), token)
        val item = result.getJSONObject("channel")
        return WadehChannel(item.getString("code").trim(), item.getString("name"), item.optString("kind", "private"))
    }

    suspend fun channelMembers(token: String, channelCode: String): WadehChannelMembers {
        val result = request("GET", "/api/v1/channels/$channelCode/members", token = token)
        val array = result.getJSONArray("members")
        val members = buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    WadehChannelMember(
                        publicId = item.optString("public_id"),
                        displayName = item.optString("display_name"),
                        role = item.optString("role", "member"),
                        joinedAt = item.optString("joined_at")
                    )
                )
            }
        }
        return WadehChannelMembers(result.optString("my_role", "member"), members, result.optInt("online_count"))
    }

    suspend fun updateChannelMemberRole(token: String, channelCode: String, publicId: String, role: String) {
        request(
            "PATCH",
            "/api/v1/channels/$channelCode/members/$publicId",
            JSONObject().put("role", role),
            token
        )
    }

    suspend fun removeChannelMember(token: String, channelCode: String, publicId: String) {
        request("DELETE", "/api/v1/channels/$channelCode/members/$publicId", token = token)
    }

    suspend fun channelMessages(token: String, channelCode: String, after: Long = 0): List<WadehMessage> {
        val array = request("GET", "/api/v1/channels/$channelCode/messages?after=$after", token = token)
            .getJSONArray("messages")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    WadehMessage(
                        id = item.getLong("id"),
                        body = item.getString("body"),
                        senderName = item.optString("sender_name", "مستخدم"),
                        senderPublicId = item.optString("sender_public_id", ""),
                        createdAt = item.optString("created_at", "")
                    )
                )
            }
        }
    }

    suspend fun sendChannelMessage(token: String, channelCode: String, message: String): WadehMessage {
        val item = request(
            "POST",
            "/api/v1/channels/$channelCode/messages",
            JSONObject().put("body", message.trim()),
            token
        ).getJSONObject("message")
        return WadehMessage(
            id = item.getLong("id"),
            body = item.getString("body"),
            senderName = item.optString("sender_name", "مستخدم"),
            senderPublicId = item.optString("sender_public_id", ""),
            createdAt = item.optString("created_at", "")
        )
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

    suspend fun activity(token: String): List<WadehActivityEntry> {
        val array = request("GET", "/api/v1/activity?limit=100", token = token).getJSONArray("entries")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(WadehActivityEntry(
                    id = item.getLong("id"),
                    eventType = item.optString("event_type"),
                    channelCode = item.optString("channel_code").trim(),
                    channelName = item.optString("channel_name"),
                    createdAt = item.optString("created_at")
                ))
            }
        }
    }

    suspend fun notifications(token: String): List<WadehNotification> {
        val array = request("GET", "/api/v1/notifications?limit=100", token = token).getJSONArray("notifications")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(WadehNotification(
                    id = item.getLong("id"),
                    type = item.optString("notification_type"),
                    title = item.optString("title"),
                    body = item.optString("body"),
                    isRead = item.optBoolean("is_read"),
                    createdAt = item.optString("created_at")
                ))
            }
        }
    }

    suspend fun markNotificationRead(token: String, id: Long) {
        request("PATCH", "/api/v1/notifications/$id/read", JSONObject(), token)
    }

    suspend fun voicePresence(token: String, channelCode: String, action: String) {
        request(
            "POST",
            "/api/v1/voice/presence",
            JSONObject().put("channel_code", channelCode).put("action", action),
            token
        )
    }

    suspend fun logout(token: String) {
        request("POST", "/api/v1/auth/logout", JSONObject(), token)
    }

    private fun normalizeDigits(value: String): String = buildString {
        value.forEach { char ->
            append(
                when (char) {
                    in '٠'..'٩' -> ('0'.code + (char.code - '٠'.code)).toChar()
                    in '۰'..'۹' -> ('0'.code + (char.code - '۰'.code)).toChar()
                    else -> char
                }
            )
        }
    }
}
