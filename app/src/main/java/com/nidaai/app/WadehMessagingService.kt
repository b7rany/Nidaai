package com.nidaai.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf

object WadehAppState {
    @Volatile var foreground: Boolean = false
    @Volatile var inRoom: Boolean = false
    var openRoomRequested by mutableStateOf(false)
}

object WadehFirebase {
    fun initialize(context: Context): FirebaseApp? {
        val apiKey = BuildConfig.FIREBASE_API_KEY
        val appId = BuildConfig.FIREBASE_APP_ID
        val senderId = BuildConfig.FIREBASE_SENDER_ID
        val projectId = BuildConfig.FIREBASE_PROJECT_ID
        if (apiKey.isBlank() || appId.isBlank() || senderId.isBlank() || projectId.isBlank()) return null
        return FirebaseApp.getApps(context).firstOrNull()
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApiKey(apiKey)
                    .setApplicationId(appId)
                    .setGcmSenderId(senderId)
                    .setProjectId(projectId)
                    .build()
            )
    }
}

class WadehMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val session = WadehSession.token(applicationContext)
        if (session.isBlank()) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { WadehApi.registerPushToken(session, token) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (message.data["type"] != "room_alert") return
        val notificationsEnabled = getSharedPreferences("wadeh_settings", Context.MODE_PRIVATE)
            .getBoolean("notifications_enabled", true)
        if (!notificationsEnabled) return

        val senderName = message.data["sender_name"].orEmpty().trim()
        val title = if (senderName.isNotBlank()) "تنبيه من $senderName" else message.data["title"].orEmpty().ifBlank { "تنبيه من الغرفة" }
        val body = message.data["body"].orEmpty().ifBlank { "هناك شخص بانتظارك في الغرفة" }
        if (WadehAppState.foreground && WadehAppState.inRoom) {
            vibrateForRoomAlert()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(applicationContext, body, Toast.LENGTH_LONG).show()
            }
        } else {
            showRoomNotification(title, body)
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateForRoomAlert() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 180, 300), -1))
            } else {
                vibrator.vibrate(longArrayOf(0, 300, 180, 300), -1)
            }
        }
    }

    private fun showRoomNotification(title: String, body: String) {
        val channelId = "wadeh_room_alerts"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "تنبيهات الغرفة",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيه عند انتظار أحد الأعضاء في الغرفة العامة"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 350, 180, 350)
            }
            manager.createNotificationChannel(channel)
        }

        val openRoom = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra("open_public_room", true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            101,
            openRoom,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setVibrate(longArrayOf(0, 350, 180, 350))
            .setContentIntent(pendingIntent)
            .build()
        runCatching {
            NotificationManagerCompat.from(this).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        }
    }
}
