package com.nidaai.app

import android.os.Bundle
import android.net.TrafficStats
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

// Theme 1: blue night. Theme 2: pure black. Theme 3: dark green.
private var activeWadehTheme by mutableIntStateOf(3)
private val Night: Color get() = when (activeWadehTheme) { 2 -> Color(0xFF050505); 3 -> Color(0xFF09291B); else -> Color(0xFF031B55) }
private val Panel: Color get() = when (activeWadehTheme) { 2 -> Color(0xFF111111); 3 -> Color(0xFF123B28); else -> Color(0xFF05285F) }
private val Panel2: Color get() = when (activeWadehTheme) { 2 -> Color(0xFF1B1B1B); 3 -> Color(0xFF194D34); else -> Color(0xFF0A397B) }
private val Mint: Color get() = when (activeWadehTheme) { 2 -> Color(0xFFBDBDBD); 3 -> Color(0xFF75E0A5); else -> Color(0xFF35D7FF) }
private val MintDark: Color get() = when (activeWadehTheme) { 2 -> Color(0xFF333333); 3 -> Color(0xFF26764D); else -> Color(0xFF0874E8) }
private val Blue: Color get() = when (activeWadehTheme) { 2 -> Color(0xFF424242); 3 -> Color(0xFF35A96C); else -> Color(0xFF1689D8) }
private val Red = Color(0xFFE53935)
private val Paper: Color get() = when (activeWadehTheme) { 2 -> Color(0xFF202020); 3 -> Color(0xFF123B28); else -> Color(0xFF05285F) }
private val Ink: Color get() = when (activeWadehTheme) { 2 -> Color(0xFFF5F5F5); 3 -> Color(0xFFF0FFF5); else -> Color(0xFF102B49) }
private val Muted: Color get() = when (activeWadehTheme) { 2 -> Color(0xFFBDBDBD); 3 -> Color(0xFFA6CDB5); else -> Color(0xFFA9C7E8) }

@Suppress("DEPRECATION")
private fun vibrateNudge(context: android.content.Context) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
    } else {
        context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
    } ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 220, 110, 220), -1))
    } else {
        vibrator.vibrate(longArrayOf(0, 220, 110, 220), -1)
    }
}

private fun postNudgeNotification(context: android.content.Context, sender: String) {
    val manager = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
    val channelId = "wadeh_nudges_v2"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = android.app.NotificationChannel(
            channelId, "تنبيهات النكز", android.app.NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 120, 250)
        }
        manager.createNotificationChannel(channel)
    }
    if (Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        android.app.Notification.Builder(context, channelId)
    } else {
        @Suppress("DEPRECATION")
        android.app.Notification.Builder(context)
    }
    val notification = builder
        .setSmallIcon(R.drawable.wadeh_launcher)
        .setContentTitle("نكزة جديدة")
        .setContentText("أرسل لك $sender نكزة في واضح")
        .setAutoCancel(true)
        .setDefaults(android.app.Notification.DEFAULT_ALL)
        .build()
    manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
}

private fun setVoiceKeepAlive(context: android.content.Context, enabled: Boolean) {
    val intent = android.content.Intent(context, VoiceKeepAliveService::class.java)
    if (enabled) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
        else context.startService(intent)
    } else {
        context.stopService(intent)
    }
}

private fun playPttSound(context: android.content.Context, resourceName: String, fallback: ToneGenerator, fallbackTone: Int) {
    val resourceId = context.resources.getIdentifier(resourceName, "raw", context.packageName)
    if (resourceId == 0) {
        fallback.startTone(fallbackTone, 180)
        return
    }
    runCatching {
        MediaPlayer.create(context, resourceId)?.apply {
            setAudioStreamType(AudioManager.STREAM_MUSIC)
            setOnCompletionListener { player -> player.release() }
            setOnErrorListener { player, _, _ -> player.release(); true }
            start()
        } ?: fallback.startTone(fallbackTone, 180)
    }.onFailure { fallback.startTone(fallbackTone, 180) }
}

@Suppress("DEPRECATION")
private fun vibratePtt(context: android.content.Context) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
    } else {
        context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
    } ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createOneShot(110, VibrationEffect.DEFAULT_AMPLITUDE))
    } else {
        vibrator.vibrate(110)
    }
}

private enum class WadehPage { Home, Channels, Conversation, OnlineUsers, Statistics, Members, Profile, Settings, UserSettings, ThemeSettings, AudioSettings, About, CreateChannel, Invite, ChannelDetails, EditProfile, Help, Login, JoinChannel, RedeemInvite, ManageChannel, Activity, Notifications }

class MainActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Reserve the status-bar area instead of drawing app content behind it.
        // This is important on Android 15 / targetSdk 35 where statusBarColor alone
        // can be ignored when edge-to-edge is active.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
        }
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = false

        // Keep Android's status bar visible with a dark Wadeh-blue background
        // so the clock, battery and network icons remain readable in white.
        window.statusBarColor = android.graphics.Color.rgb(6, 35, 22)
        window.navigationBarColor = android.graphics.Color.rgb(3, 26, 15)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.decorView.systemUiVisibility =
                window.decorView.systemUiVisibility and
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and
                    View.SYSTEM_UI_FLAG_FULLSCREEN.inv() and
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN.inv()
        }

        setContent {
            LaunchedEffect(activeWadehTheme) {
                window.statusBarColor = when (activeWadehTheme) {
                    1 -> android.graphics.Color.rgb(3, 27, 85)
                    2 -> android.graphics.Color.rgb(5, 5, 5)
                    3 -> android.graphics.Color.rgb(6, 35, 22)
                    else -> android.graphics.Color.rgb(3, 27, 85)
                }
                window.navigationBarColor = when (activeWadehTheme) {
                    1 -> android.graphics.Color.rgb(0, 23, 70)
                    2 -> android.graphics.Color.rgb(5, 5, 5)
                    3 -> android.graphics.Color.rgb(3, 26, 15)
                    else -> android.graphics.Color.rgb(0, 23, 70)
                }
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                    .isAppearanceLightStatusBars = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility =
                        window.decorView.systemUiVisibility and
                            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and
                            View.SYSTEM_UI_FLAG_FULLSCREEN.inv() and
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN.inv()
                }
            }
            val fontPrefs = remember { getSharedPreferences("wadeh_settings", android.content.Context.MODE_PRIVATE) }
            var fontScale by remember { mutableFloatStateOf(fontPrefs.getFloat("font_scale", 1f).coerceIn(0.85f, 1.30f)) }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                CompositionLocalProvider(LocalDensity provides Density(density = LocalDensity.current.density, fontScale = fontScale)) {
                    MaterialTheme(colorScheme = darkColorScheme(
                        primary = Blue, secondary = Mint, background = Night, surface = Panel,
                        onPrimary = Color.White, onSecondary = Color.White, onBackground = Color.White, onSurface = Color.White
                    )) { WadehApp(fontScale = fontScale, onFontScaleChange = { value ->
                        fontScale = value.coerceIn(0.85f, 1.30f)
                        fontPrefs.edit().putFloat("font_scale", fontScale).apply()
                    }) }
                }
            }
        }
    }
}

@Composable
private fun WadehApp(fontScale: Float, onFontScaleChange: (Float) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsPrefs = remember { context.getSharedPreferences("wadeh_settings", android.content.Context.MODE_PRIVATE) }
    val installedVersionCode = BuildConfig.VERSION_CODE
    var showReleaseNotes by remember {
        mutableStateOf(settingsPrefs.getInt("last_seen_version_code", 0) < installedVersionCode)
    }
    val dismissReleaseNotes: () -> Unit = {
        settingsPrefs.edit().putInt("last_seen_version_code", installedVersionCode).apply()
        showReleaseNotes = false
    }
    LaunchedEffect(Unit) {
        // One-time migration: apply the newly approved dark-green theme to existing installs.
        if (!settingsPrefs.getBoolean("green_theme_refresh_v1", false)) {
            activeWadehTheme = 3
            settingsPrefs.edit().putInt("appearance_theme", 3).putBoolean("green_theme_refresh_v1", true).apply()
        } else {
            activeWadehTheme = settingsPrefs.getInt("appearance_theme", 3).coerceIn(1, 3)
        }
    }
    var pttSoundsEnabled by remember { mutableStateOf(settingsPrefs.getBoolean("ptt_sounds", true)) }
    var vibrationEnabled by remember { mutableStateOf(settingsPrefs.getBoolean("ptt_vibration", true)) }
    var receiveVolume by remember { mutableIntStateOf(settingsPrefs.getInt("receive_volume", 50)) }
    var microphoneSensitivity by remember { mutableIntStateOf(settingsPrefs.getInt("mic_sensitivity", 38)) }
    var dataSaverEnabled by remember { mutableStateOf(settingsPrefs.getBoolean("data_saver", false)) }
    var page by remember { mutableStateOf(WadehPage.Home) }
    var selectedChannel by remember { mutableStateOf("القناة العامة") }
    var selectedCode by remember { mutableStateOf("101") }
    var channelType by remember { mutableStateOf("عامة") }
    var isTransmitting by remember { mutableStateOf(false) }
    var voiceParticipants by remember { mutableIntStateOf(0) }
    var audioLevel by remember { mutableIntStateOf(0) }
    var networkQuality by remember { mutableStateOf("غير متصل") }
    var activeSpeakerCode by remember { mutableStateOf("") }
    val toneGenerator = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }
    DisposableEffect(Unit) { onDispose { toneGenerator.release() } }
    var voiceJoined by remember { mutableStateOf(false) }
    var voiceConnecting by remember { mutableStateOf(false) }
    var reconnectRequested by remember { mutableStateOf(false) }
    var voiceClient by remember { mutableStateOf<WadehVoiceClient?>(null) }
    var notifications by remember { mutableStateOf(settingsPrefs.getBoolean("notifications_enabled", true)) }
    var speaker by remember { mutableStateOf(settingsPrefs.getBoolean("speaker_enabled", true)) }
    var channelName by remember { mutableStateOf("") }
    var profileName by remember { mutableStateOf(WadehSession.displayName(context).ifBlank { "اسم المستخدم" }) }
    var accountCode by remember { mutableStateOf("") }
    var sessionToken by remember { mutableStateOf(WadehSession.token(context)) }
    var signedIn by remember { mutableStateOf(sessionToken.isNotBlank()) }
    var notice by remember { mutableStateOf("سجّل الدخول وانضم إلى قناة لبدء الاتصال الصوتي.") }

    // Release Agora and Android's communication audio route whenever Wadeh leaves foreground.
    // This prevents other apps (for example WhatsApp) from seeing a stale active-call session.
    val lifecycleOwner = (context as? ComponentActivity)?.lifecycle
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                runCatching { voiceClient?.leave() }
                voiceClient = null
                runCatching { setVoiceKeepAlive(context, false) }
                // Always release Android's communication route, even if Agora's engine
                // was already destroyed or failed during leave().
                runCatching {
                    val audioManager = context.getSystemService(android.media.AudioManager::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audioManager?.clearCommunicationDevice()
                    @Suppress("DEPRECATION")
                    run { audioManager?.isSpeakerphoneOn = false }
                    audioManager?.mode = android.media.AudioManager.MODE_NORMAL
                    audioManager?.abandonAudioFocus(null)
                }
                voiceJoined = false
                voiceConnecting = false
                isTransmitting = false
                reconnectRequested = false
                audioLevel = 0
                activeSpeakerCode = ""
            }
        }
        lifecycleOwner?.addObserver(observer)
        onDispose { lifecycleOwner?.removeObserver(observer) }
    }
    var accountBusy by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }
    var channels by remember { mutableStateOf<List<WadehChannel>>(emptyList()) }
    var onlineUsers by remember { mutableStateOf<List<WadehOnlineUser>>(emptyList()) }
    var onlineUsersError by remember { mutableStateOf<String?>(null) }
    var channelError by remember { mutableStateOf<String?>(null) }
    var inviteToken by remember { mutableStateOf("") }

    val go: (WadehPage) -> Unit = { page = it }

    val startVoice: () -> Unit = {
        if (sessionToken.isBlank()) {
            notice = "سجّل الدخول أولاً لبدء النداء."
            go(WadehPage.Login)
        } else if (!voiceConnecting && !voiceJoined) {
            voiceConnecting = true
            notice = "جارٍ تجهيز الاتصال الصوتي..."
            scope.launch {
                try {
                    if (selectedCode == "101") {
                        WadehApi.joinPublicChannel(sessionToken, selectedCode)
                    }
                    val credentials = WadehApi.rtcToken(sessionToken, selectedCode)
                    val client = WadehVoiceClient(context) { event ->
                        when (event) {
                            "connected" -> {
                                voiceJoined = true
                                voiceConnecting = false
                                reconnectRequested = false
                                runCatching { setVoiceKeepAlive(context, true) }
                                notice = "اتصلت بالقناة. اضغط باستمرار للتحدث، وارفع إصبعك لإنهاء الإرسال."
                            }
                            "disconnected", "connection_lost" -> {
                                voiceJoined = false
                                voiceConnecting = false
                                isTransmitting = false
                                runCatching { setVoiceKeepAlive(context, false) }
                                voiceParticipants = 0
                                audioLevel = 0
                                networkQuality = "غير متصل"
                                reconnectRequested = true
                                notice = "انقطع الاتصال — جاري إعادة الاتصال تلقائياً..."
                            }
                            "token_will_expire", "token_expired" -> {
                                scope.launch {
                                    try {
                                        val refreshed = WadehApi.rtcToken(sessionToken, selectedCode)
                                        val result = voiceClient?.renewToken(refreshed.token) ?: -1
                                        notice = if (result == 0) "تم تجديد صلاحية الاتصال الصوتي." else "تعذر تجديد رمز الاتصال الصوتي."
                                    } catch (error: Exception) {
                                        notice = error.message ?: "تعذر تجديد رمز الاتصال الصوتي."
                                    }
                                }
                            }
                            "reconnecting" -> notice = "جارٍ إعادة الاتصال الصوتي..."
                            "participant_joined" -> {
                                voiceParticipants += 1
                                if (notifications && pttSoundsEnabled) toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 180)
                                if (notifications && vibrationEnabled) vibratePtt(context)
                                notice = "انضم مشارك جديد إلى القناة."
                            }
                            "participant_left" -> {
                                voiceParticipants = (voiceParticipants - 1).coerceAtLeast(0)
                                notice = "غادر أحد المشاركين القناة."
                            }
                            else -> when {
                                event.startsWith("network_quality:") -> {
                                    val values = event.substringAfter(':').split(':')
                                    val quality = values.mapNotNull { it.toIntOrNull() }.filter { it in 1..6 }.maxOrNull()
                                    networkQuality = when (quality) {
                                        1 -> "ممتازة"
                                        2 -> "جيدة"
                                        3 -> "متوسطة"
                                        4, 5 -> "ضعيفة"
                                        6 -> "منقطعة"
                                        else -> "جارٍ القياس"
                                    }
                                }
                                event.startsWith("audio_level:") -> {
                                    audioLevel = event.substringAfter(':').toIntOrNull()?.coerceIn(0, 255) ?: 0
                                }
                                event.startsWith("active_speaker:") -> {
                                    val rtcUid = event.substringAfter(':').toIntOrNull() ?: 0
                                    activeSpeakerCode = when (rtcUid) {
                                        in 1010..1098 -> (rtcUid - 1000).toString()
                                        in 1..998 -> rtcUid.toString().padStart(3, '0')
                                        else -> ""
                                    }
                                }
                                event.startsWith("error:") -> {
                                    voiceJoined = false
                                    voiceConnecting = false
                                    isTransmitting = false
                                    reconnectRequested = true
                                    notice = "تعذر الاتصال — جاري إعادة المحاولة تلقائياً."
                                }
                            }
                        }
                    }
                    voiceClient = client
                    val result = client.join(credentials, speaker)
                    if (result == 0) {
                        client.setPlaybackVolume(receiveVolume)
                        client.setMicrophoneSensitivity(microphoneSensitivity)
                        client.setDataSaver(dataSaverEnabled)
                    }
                    if (result != 0) {
                        setVoiceKeepAlive(context, false)
                        client.leave()
                        voiceClient = null
                        voiceConnecting = false
                        notice = "تعذر بدء الاتصال الصوتي. رمز الخطأ: " + result
                    } else {
                        notice = "يتم الاتصال بالقناة الصوتية..."
                    }
                } catch (error: Exception) {
                    voiceConnecting = false
                    notice = error.message ?: "تعذر تجهيز الاتصال الصوتي."
                }
            }
        }
    }

    LaunchedEffect(sessionToken) {
        onlineUsers = emptyList()
        if (sessionToken.isBlank()) return@LaunchedEffect
        var lastNudgeCheck = System.currentTimeMillis()
        while (true) {
            try {
                WadehApi.heartbeat(sessionToken)
                onlineUsers = WadehApi.onlineUsers(sessionToken)
                onlineUsersError = null
                val nudges = WadehApi.channelNudges(sessionToken, lastNudgeCheck)
                if (nudges.isNotEmpty()) {
                    nudges.forEach {
                        if (notifications) toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 220)
                        // A nudge is an explicit alert and vibrates independently of the PTT vibration switch.
                        vibrateNudge(context)
                        if (notifications) postNudgeNotification(context, it.displayName.ifBlank { it.senderCode })
                        notice = "📳 نكزة من ${it.displayName.ifBlank { it.senderCode }}"
                    }
                    lastNudgeCheck = runCatching {
                        java.time.Instant.parse(nudges.last().createdAt).toEpochMilli()
                    }.getOrDefault(lastNudgeCheck)
                }
            } catch (error: Exception) {
                onlineUsersError = error.message ?: "تعذر تحديث قائمة المتواجدين."
            }
            kotlinx.coroutines.delay(3000)
        }
    }

    LaunchedEffect(reconnectRequested, sessionToken) {
        while (reconnectRequested && sessionToken.isNotBlank()) {
            kotlinx.coroutines.delay(4000)
            if (reconnectRequested && !voiceJoined && !voiceConnecting) startVoice()
            kotlinx.coroutines.delay(5000)
        }
    }

    val microphonePermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoice()
        else notice = "يلزم السماح باستخدام الميكروفون حتى تتمكن من النداء."
    }

    val notificationPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) notice = "لإظهار تنبيهات النكز، اسمح بإشعارات واضح من إعدادات الهاتف."
    }

    LaunchedEffect(notifications) {
        if (notifications && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    LaunchedEffect(Unit) {
        if (sessionToken.isNotBlank()) {
            try {
                val currentAccount = WadehApi.currentUser(sessionToken)
                profileName = currentAccount.first
                accountCode = currentAccount.second
                signedIn = true
                WadehSession.save(context, sessionToken, profileName)
            } catch (error: Exception) {
                if (error is WadehApiException && error.statusCode == 401) {
                    WadehSession.clear(context)
                    sessionToken = ""
                    signedIn = false
                } else {
                    channelError = error.message ?: "تعذر التحقق من الجلسة حالياً."
                }
            }
        }
        try {
            channels = WadehApi.publicChannels()
            channelError = null
        } catch (error: Exception) {
            channelError = error.message ?: "تعذر تحميل القنوات من الخادم."
        }
    }
    val submitAccount: (String) -> Unit = { requestedName ->
        accountBusy = true
        accountError = null
        scope.launch {
            try {
                val result = WadehApi.guestLogin(requestedName)
                sessionToken = result.first
                profileName = result.second
                accountCode = result.third
                notice = "مرحباً بك كضيف. رقم معرفك: ${result.third}"
                WadehSession.save(context, result.first, result.second)
                signedIn = true
                go(WadehPage.Profile)
            } catch (error: Exception) {
                accountError = error.message ?: "تعذر الدخول كضيف حالياً."
            } finally {
                accountBusy = false
            }
        }
    }
    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Night) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
            when (page) {
                WadehPage.Home -> HomeScreen(
                    active = isTransmitting,
                    notice = notice,
                    channel = selectedChannel,
                    code = selectedCode,
                    participants = voiceParticipants,
                    audioLevel = audioLevel,
                    networkQuality = networkQuality,
                    speakerCode = if (isTransmitting) accountCode else activeSpeakerCode,
                    voiceConnected = voiceJoined,
                    voiceConnecting = voiceConnecting,
                    onPressStart = {
                        if (!voiceJoined) {
                            if (voiceConnecting) {
                                notice = "انتظر حتى يكتمل الاتصال بالقناة."
                            } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                startVoice()
                            } else {
                                microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        } else if (!isTransmitting) {
                            val result = voiceClient?.setMicrophoneEnabled(true) ?: -1
                            if (result == 0) {
                                isTransmitting = true
                                activeSpeakerCode = accountCode
                                if (pttSoundsEnabled) playPttSound(context, "ptt_start", toneGenerator, ToneGenerator.TONE_PROP_BEEP)
                                if (vibrationEnabled) vibratePtt(context)
                                notice = "أنت تتحدث الآن. ارفع إصبعك لإنهاء الإرسال."
                            } else {
                                notice = "تعذر فتح الميكروفون."
                            }
                        }
                    },
                    onPressEnd = {
                        if (isTransmitting) {
                            val result = voiceClient?.setMicrophoneEnabled(false) ?: -1
                            if (result == 0) {
                                isTransmitting = false
                                activeSpeakerCode = ""
                                audioLevel = 0
                                if (pttSoundsEnabled) playPttSound(context, "ptt_end", toneGenerator, ToneGenerator.TONE_PROP_ACK)
                                if (vibrationEnabled) vibratePtt(context)
                                notice = "تم إنهاء النداء."
                            } else {
                                isTransmitting = false
                                activeSpeakerCode = ""
                                notice = "تعذر إيقاف إرسال الصوت بشكل طبيعي."
                            }
                        }
                    },
                    onChat = { go(WadehPage.Conversation) }
                )
                WadehPage.Channels -> ChannelsScreen(channels = channels, loadError = channelError, onBack = { go(WadehPage.Home) }, onCreate = { go(WadehPage.CreateChannel) }, onJoin = { go(WadehPage.JoinChannel) }, onRedeem = { go(WadehPage.RedeemInvite) }, onSelect = { name, code ->
                    selectedChannel = name; selectedCode = code; go(WadehPage.ChannelDetails)
                })
                WadehPage.Conversation -> ConversationScreen(token = sessionToken, channelCode = selectedCode, accountCode = accountCode, onBack = { go(WadehPage.Home) }, onNewChatActivity = { if (notifications && pttSoundsEnabled) toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 180); if (notifications && vibrationEnabled) vibratePtt(context) }, onPressStart = { if (!voiceJoined) { if (voiceConnecting) notice = "انتظر حتى يكتمل الاتصال الصوتي." else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoice() else microphonePermission.launch(Manifest.permission.RECORD_AUDIO) } else if (!isTransmitting) { val result = voiceClient?.setMicrophoneEnabled(true) ?: -1; if (result == 0) { isTransmitting = true; if (pttSoundsEnabled) playPttSound(context, "ptt_start", toneGenerator, ToneGenerator.TONE_PROP_BEEP); if (vibrationEnabled) vibratePtt(context); notice = "أنت تتحدث الآن." } else notice = "تعذر فتح الميكروفون." } }, onPressEnd = { if (isTransmitting) { val result = voiceClient?.setMicrophoneEnabled(false) ?: -1; isTransmitting = false; audioLevel = 0; if (pttSoundsEnabled) playPttSound(context, "ptt_end", toneGenerator, ToneGenerator.TONE_PROP_ACK); if (vibrationEnabled) vibratePtt(context); notice = if (result == 0) "انتهى التحدث. أنت الآن في وضع الاستماع." else "تعذر إيقاف إرسال الصوت بشكل طبيعي." } })
                WadehPage.OnlineUsers -> OnlineUsersScreen(users = onlineUsers, error = onlineUsersError, onBack = { go(WadehPage.Home) })
                WadehPage.Statistics -> StatisticsScreen(onBack = { go(WadehPage.Home) })
                WadehPage.Members -> MembersScreen(selectedChannel, onBack = { go(WadehPage.Home) })
                WadehPage.Profile -> ProfileScreen(profileName, accountCode, onBack = { go(WadehPage.Home) }, onEdit = { go(WadehPage.EditProfile) }, onSettings = { go(WadehPage.Settings) }, onLogin = { go(WadehPage.Login) }, signedIn = signedIn, onLogout = {
                    scope.launch {
                        try {
                            voiceClient?.leave()
                            setVoiceKeepAlive(context, false)
                            voiceClient = null
                            voiceJoined = false
                            voiceConnecting = false
                            reconnectRequested = false
                            isTransmitting = false
                            if (sessionToken.isNotBlank()) WadehApi.logout(sessionToken)
                        } catch (error: Exception) {
                            notice = error.message ?: "تعذر إنهاء الجلسة على الخادم."
                        } finally {
                            WadehSession.clear(context)
                            sessionToken = ""
                            signedIn = false
                            profileName = "اسم المستخدم"
                            accountCode = ""
                        }
                    }
                }, onActivity = { go(WadehPage.Activity) }, onNotifications = { go(WadehPage.Notifications) })
                WadehPage.Settings -> SettingsScreen(notifications, speaker, pttSoundsEnabled, vibrationEnabled, onBack = { go(WadehPage.Home) }, onUserSettings = { go(WadehPage.UserSettings) },
                    onThemeScreen = { go(WadehPage.ThemeSettings) },
                    onNotifications = {
                        notifications = it
                        settingsPrefs.edit().putBoolean("notifications_enabled", it).apply()
                        if (it && Build.VERSION.SDK_INT >= 33 &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }, onSpeaker = { speaker = it; settingsPrefs.edit().putBoolean("speaker_enabled", it).apply(); voiceClient?.setSpeakerEnabled(it) },
                    onPttSounds = { pttSoundsEnabled = it; settingsPrefs.edit().putBoolean("ptt_sounds", it).apply() },
                    onVibration = { vibrationEnabled = it; settingsPrefs.edit().putBoolean("ptt_vibration", it).apply() },
                    onAudio = { go(WadehPage.AudioSettings) }, onHelp = { go(WadehPage.Help) }, onAbout = { go(WadehPage.About) }, onActivity = { go(WadehPage.Activity) }, onOpenNotifications = { go(WadehPage.Notifications) },
                    onPermissions = {
                        val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = android.net.Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    })
                WadehPage.UserSettings -> UserSettingsScreen(
                    currentName = profileName,
                    signedIn = signedIn,
                    fontScale = fontScale,
                    onBack = { go(WadehPage.Settings) },
                    onFontScaleChange = onFontScaleChange,
                    onSaveName = { newName ->
                        scope.launch {
                            try {
                                val updated = WadehApi.updateDisplayName(sessionToken, newName)
                                profileName = updated
                                WadehSession.save(context, sessionToken, updated)
                                notice = "تم تحديث اسم الدخول."
                            } catch (error: Exception) {
                                notice = error.message ?: "تعذر تحديث الاسم."
                            }
                        }
                    },
                    onLogout = {
                        scope.launch {
                            try {
                                voiceClient?.leave()
                                setVoiceKeepAlive(context, false)
                                voiceClient = null
                                voiceJoined = false
                                voiceConnecting = false
                                reconnectRequested = false
                                isTransmitting = false
                                if (sessionToken.isNotBlank()) WadehApi.logout(sessionToken)
                            } catch (error: Exception) {
                                notice = error.message ?: "تعذر إنهاء الجلسة على الخادم."
                            } finally {
                                WadehSession.clear(context)
                                sessionToken = ""
                                signedIn = false
                                profileName = "اسم المستخدم"
                                accountCode = ""
                                go(WadehPage.Login)
                            }
                        }
                    }
                )
                WadehPage.ThemeSettings -> ThemeSettingsScreen(selectedTheme = activeWadehTheme, onBack = { go(WadehPage.Settings) }, onTheme = { activeWadehTheme = it; settingsPrefs.edit().putInt("appearance_theme", it).apply() })
                WadehPage.AudioSettings -> AudioSettingsScreen(
                    notifications, speaker, pttSoundsEnabled, vibrationEnabled, receiveVolume, microphoneSensitivity, dataSaverEnabled, audioLevel, isTransmitting,
                    onBack = { go(WadehPage.Settings) },
                    onNotifications = { notifications = it; settingsPrefs.edit().putBoolean("notifications_enabled", it).apply() },
                    onSpeaker = { speaker = it; settingsPrefs.edit().putBoolean("speaker_enabled", it).apply(); voiceClient?.setSpeakerEnabled(it) },
                    onPttSounds = { pttSoundsEnabled = it; settingsPrefs.edit().putBoolean("ptt_sounds", it).apply() },
                    onVibration = { vibrationEnabled = it; settingsPrefs.edit().putBoolean("ptt_vibration", it).apply() },
                    onReceiveVolume = { receiveVolume = it; settingsPrefs.edit().putInt("receive_volume", it).apply(); voiceClient?.setPlaybackVolume(it) },
                    onMicrophoneSensitivity = { microphoneSensitivity = it; settingsPrefs.edit().putInt("mic_sensitivity", it).apply(); voiceClient?.setMicrophoneSensitivity(it) },
                    onDataSaver = { dataSaverEnabled = it; settingsPrefs.edit().putBoolean("data_saver", it).apply(); voiceClient?.setDataSaver(it) },
                    onTestSound = { toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 180) }
                )
                WadehPage.About -> AboutScreen(onBack = { go(WadehPage.Settings) })
                WadehPage.CreateChannel -> CreateChannelScreen(channelName, channelType, onName = { channelName = it }, onType = { channelType = it },
                    onBack = { go(WadehPage.Channels) }, onCreate = {
                        if (channelName.trim().length >= 2) {
                            if (channelType != "خاصة") {
                                notice = "إنشاء القنوات العامة والإنسانية متاح حالياً للمشرفين فقط."
                            } else if (sessionToken.isBlank()) {
                                notice = "سجّل الدخول أولاً لإنشاء قناة خاصة."
                                go(WadehPage.Login)
                            } else {
                                scope.launch {
                                    try {
                                        val created = WadehApi.createPrivateChannel(sessionToken, channelName)
                                        selectedChannel = created.name
                                        selectedCode = created.code
                                        notice = "تم إنشاء القناة الخاصة بنجاح."
                                        channelName = ""
                                        go(WadehPage.ChannelDetails)
                                    } catch (error: Exception) {
                                        notice = error.message ?: "تعذر إنشاء القناة."
                                    }
                                }
                            }
                        }
                    })
                WadehPage.Invite -> InviteScreen(selectedChannel, selectedCode, onBack = { go(WadehPage.ChannelDetails) })
                WadehPage.ChannelDetails -> ChannelDetailsScreen(selectedChannel, selectedCode, onBack = { go(WadehPage.Channels) },
                    onMembers = { go(WadehPage.Members) }, onInvite = { go(WadehPage.Invite) }, onManage = { go(WadehPage.ManageChannel) })
                WadehPage.EditProfile -> EditProfileScreen(profileName, onBack = { go(WadehPage.Profile) }, onSave = { profileName = it; go(WadehPage.Profile) })
                WadehPage.Help -> HelpScreen(onBack = { go(WadehPage.Settings) })
                WadehPage.Login -> AccountScreen(accountBusy, accountError, onBack = { go(WadehPage.Profile) }, onSubmit = submitAccount)
                WadehPage.JoinChannel -> JoinChannelScreen(onBack = { go(WadehPage.Channels) }, onJoin = { code ->
                    scope.launch {
                        try {
                            val joined = WadehApi.joinPublicChannel(sessionToken, code)
                            selectedCode = joined.code
                            selectedChannel = joined.name
                            if (channels.none { it.code == joined.code }) channels = channels + joined
                            notice = "تم الانضمام إلى " + joined.name
                            go(WadehPage.ChannelDetails)
                        } catch (error: Exception) {
                            notice = error.message ?: "تعذر الانضمام إلى القناة."
                        }
                    }
                })
                WadehPage.RedeemInvite -> RedeemInviteScreen(inviteToken, { inviteToken = it }, { go(WadehPage.Channels) }, {
                    scope.launch {
                        try {
                            val joined = WadehApi.redeemInvitation(sessionToken, inviteToken)
                            selectedChannel = joined.name
                            selectedCode = joined.code
                            inviteToken = ""
                            notice = "تم قبول الدعوة والانضمام إلى القناة."
                            go(WadehPage.ChannelDetails)
                        } catch (error: Exception) {
                            notice = error.message ?: "تعذر التحقق من رمز الدعوة."
                        }
                    }
                })
                WadehPage.ManageChannel -> ManageChannelScreen(selectedChannel, { go(WadehPage.ChannelDetails) })
                WadehPage.Activity -> ActivityScreen({ go(WadehPage.Home) })
                WadehPage.Notifications -> NotificationsScreen({ go(WadehPage.Home) })
            }
            }
            if (page in listOf(WadehPage.Home, WadehPage.Conversation, WadehPage.OnlineUsers, WadehPage.Settings)) {
                BottomBar(page, onSelect = go)
            }
        }
    }
    if (showReleaseNotes) {
        AlertDialog(
            onDismissRequest = dismissReleaseNotes,
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Campaign, contentDescription = null, tint = Mint, modifier = Modifier.size(42.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("مرحباً بك في واضح", color = Color.White, fontWeight = FontWeight.Black)
                    Text("الإصدار ${BuildConfig.VERSION_NAME}", color = Mint, fontSize = 12.sp)
                }
            },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text("يسعدنا انضمامك! إليك أبرز مزايا التطبيق والتحسينات:", color = Color.White, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    listOf(
                        "النداء الصوتي الفوري عبر القنوات.",
                        "محادثات نصية للتواصل مع أعضاء القناة.",
                        "حساب شخصي ومعرّف خاص بالمستخدم.",
                        "إعدادات للتحكم بالصوت وتجربة الاستخدام.",
                        "تحسينات مستمرة للاستقرار وسهولة الاستخدام."
                    ).forEach { item ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Mint, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(9.dp))
                            Text(item, color = Color.White, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("ستظهر هذه الرسالة تلقائياً عند تثبيت التطبيق أو عند توفر إصدار أحدث.", color = Muted, fontSize = 11.sp)
                }
            },
            confirmButton = {
                Button(onClick = dismissReleaseNotes, colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
                    Text("ابدأ الاستخدام")
                }
            },
            containerColor = Panel2,
            titleContentColor = Color.White,
            textContentColor = Color.White
        )
    }
}

@Composable
private fun Header(title: String, onBack: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "رجوع", tint = Mint)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
        }
        trailing?.invoke()
    }
}

@Composable
private fun HomeScreen(
    active: Boolean,
    notice: String,
    channel: String,
    code: String,
    participants: Int,
    audioLevel: Int,
    networkQuality: String,
    speakerCode: String,
    voiceConnected: Boolean,
    voiceConnecting: Boolean,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit,
    onChat: () -> Unit
) {
    val currentOnPressStart by rememberUpdatedState(onPressStart)
    val currentOnPressEnd by rememberUpdatedState(onPressEnd)
    var internetSpeedKb by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(Unit) {
        var previousBytes = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()
        var previousTime = android.os.SystemClock.elapsedRealtime()
        while (true) {
            delay(1000)
            val currentBytes = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()
            val currentTime = android.os.SystemClock.elapsedRealtime()
            if (previousBytes >= 0L && currentBytes >= previousBytes && currentTime > previousTime) {
                internetSpeedKb = ((currentBytes - previousBytes).toDouble() * 1000.0 / (currentTime - previousTime) / 1024.0)
            } else internetSpeedKb = null
            previousBytes = currentBytes
            previousTime = currentTime
        }
    }
    val pulseTransition = rememberInfiniteTransition(label = "call-button-pulse")
    val pulse = pulseTransition.animateFloat(initialValue = 1f, targetValue = 1.035f, animationSpec = infiniteRepeatable(animation = tween(950, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse), label = "call-button-scale")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val shortScreen = maxHeight < 560.dp
        val narrowScreen = maxWidth < 360.dp
        val compact = maxHeight < 700.dp || narrowScreen
        val landscape = maxWidth > maxHeight
        val horizontalPadding = when { maxWidth < 360.dp -> 8.dp; maxWidth > 600.dp -> 28.dp; else -> 14.dp }
        // Taller status tiles, scaled to the available viewport height.
        val tileHeight = when {
            maxHeight < 430.dp -> 82.dp
            maxHeight < 560.dp -> 90.dp
            compact -> 100.dp
            else -> 108.dp
        }
        val buttonMin = when { maxHeight < 430.dp -> 126.dp; maxHeight < 500.dp -> 142.dp; else -> 160.dp }
        val buttonMax = if (maxWidth > 600.dp) 280.dp else 264.dp
        val buttonSize = (maxHeight * if (shortScreen) 0.36f else 0.40f).coerceIn(buttonMin, buttonMax)
        val titleSize = if (narrowScreen) 10.sp else 12.sp
        val sectionGap = if (shortScreen || landscape) 6.dp else 11.dp

        Column(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(when (activeWadehTheme) {
                    2 -> listOf(Color(0xFF050505), Color(0xFF171717), Color(0xFF050505))
                    3 -> listOf(Color(0xFF062316), Color(0xFF0D5735), Color(0xFF031A10))
                    else -> listOf(Color(0xFF031B55), Color(0xFF006BE8), Color(0xFF02194D))
                }))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                WadehRadioMark(
                    modifier = Modifier.size(if (compact) 42.dp else 50.dp)
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    "واضح",
                    color = Color.White,
                    fontSize = if (compact) 30.sp else 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp
                )
            }
            Text(
                "إذا نادى أحد، الكل يسمع ويستجيب",
                color = Color(0xFFD7E9FF),
                fontSize = titleSize,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 3.dp, bottom = if (compact) 8.dp else 12.dp)
            )

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // RTL: first tile is at the far right, then center, then far left.
                    Card(
                        Modifier.weight(1f).height(tileHeight).shadow(13.dp, RoundedCornerShape(14.dp), ambientColor = Color(0xFF36E28B), spotColor = Color(0xFF36E28B)),
                        colors = CardDefaults.cardColors(containerColor = Panel2),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(2.dp, Color(0xFF36D98A))
                    ) {
                        Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = Color(0xFF36D98A), modifier = Modifier.size(if (compact) 24.dp else 28.dp))
                            Text(speakerCode.ifBlank { "—" }, color = Mint, fontSize = if (compact) 17.sp else 20.sp, fontWeight = FontWeight.Black, maxLines = 1)
                            Text("معرّف المنادي", color = Color.White, fontSize = if (narrowScreen) 9.sp else 10.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 12.sp)
                        }
                    }
                    Card(
                        Modifier.weight(1f).height(tileHeight).shadow(13.dp, RoundedCornerShape(14.dp), ambientColor = Color(0xFF28C7FF), spotColor = Color(0xFF28C7FF)),
                        colors = CardDefaults.cardColors(containerColor = Panel2),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(2.dp, Color(0xFF35B8FF))
                    ) {
                        Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(Icons.Default.Speed, contentDescription = null, tint = Mint, modifier = Modifier.size(if (compact) 23.dp else 27.dp))
                            Text(internetSpeedKb?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "—", color = Color.White, fontSize = if (compact) 20.sp else 23.sp, fontWeight = FontWeight.Black, maxLines = 1)
                            Text("سرعة النت KB/s", color = Color.White, fontSize = if (narrowScreen) 9.sp else 10.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 12.sp)
                        }
                    }
                    Card(
                        Modifier.weight(1f).height(tileHeight).shadow(13.dp, RoundedCornerShape(14.dp), ambientColor = Color(0xFF36E28B), spotColor = Color(0xFF36E28B)),
                        colors = CardDefaults.cardColors(containerColor = Panel2),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(2.dp, Color(0xFF36D98A))
                    ) {
                        Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(Icons.Default.Groups, contentDescription = null, tint = Color(0xFF36D98A), modifier = Modifier.size(if (compact) 23.dp else 27.dp))
                            Text(if (voiceConnected) (participants + 1).toString() else "0", color = Color.White, fontSize = if (compact) 22.sp else 25.sp, fontWeight = FontWeight.Black, maxLines = 1)
                            Text("المتواجدون بالغرفة", color = Color.White, fontSize = if (narrowScreen) 9.sp else 10.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 12.sp)
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF061B11)), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, if (voiceConnected) Color(0xFF20D65A) else Color(0xFFE53935))) {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (voiceConnected) Color(0xFF20D65A) else Color(0xFFE53935)))
                    Spacer(Modifier.width(9.dp))
                    Text(if (voiceConnected) "متصل" else "جاري الاتصال بالسيرفر", color = if (voiceConnected) Color(0xFF20D65A) else Color(0xFFE53935), fontSize = if (compact) 13.sp else 15.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(sectionGap))
            val waveTransition = rememberInfiniteTransition(label = "voice-wave")
            val wavePhase by waveTransition.animateFloat(
                initialValue = 0f,
                targetValue = 6.28318f,
                animationSpec = infiniteRepeatable(
                    animation = tween(if (audioLevel > 80) 300 else 520),
                    repeatMode = RepeatMode.Restart
                ),
                label = "voice-wave-phase"
            )
            Card(
                modifier = Modifier.fillMaxWidth().height(if (compact) 64.dp else 74.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF041A43)),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(if (active) 2.dp else 1.dp, if (active) Color(0xFFFF3030) else Color(0xFF2466A8))
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(41) { i ->
                            val movement = 0.25f + 0.75f * abs(sin(wavePhase + i * 0.38f))
                            val levelBoost = (audioLevel / 255f).coerceIn(0f, 1f)
                            val waveHeight = if (active) {
                                8f + (movement * (0.35f + levelBoost * 0.95f) * (if (compact) 62f else 76f))
                            } else {
                                7f + ((i * 13) % 9)
                            }
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height((waveHeight * 0.48f).coerceIn(4f, if (compact) 36f else 42f).dp)
                                    .clip(CircleShape)
                                    .background(if (active) Color(0xFFFF3030) else Color(0xFF79BDF4))
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
            Box(
                Modifier.size(buttonSize).graphicsLayer { scaleX = if (active) pulse.value else 1f; scaleY = if (active) pulse.value else 1f }.clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFF20B9FF), Color(0xFF064BBA), Color(0xFF03143B))))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                currentOnPressStart()
                                tryAwaitRelease()
                                currentOnPressEnd()
                            }
                        )
                    }
                    .padding(if (compact) 10.dp else 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.fillMaxSize().clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFF22B9FF), Color(0xFF0874E8), Color(0xFF0341A5))))
                        .padding(3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (active) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(if (compact) 44.dp else 56.dp))
                        Text(
                            if (active) "ارفع إصبعك للإيقاف" else "اضغط باستمرار للتحدث",
                            color = Color.White,
                            fontSize = if (compact) 18.sp else 22.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Spacer(Modifier.height(if (compact) 4.dp else 7.dp))
            Card(
                modifier = Modifier.fillMaxWidth().height(if (compact) 58.dp else 68.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF041A43)),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(if (active) 2.dp else 1.dp, if (active) Color(0xFFFF3030) else Blue)
            ) {
                VoiceWaveform(active, audioLevel, compact, Modifier.fillMaxSize())
            }

        }
    }
}

@Composable
private fun VoiceWaveform(active: Boolean, audioLevel: Int, compact: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "voice-waveform")
    val phase by transition.animateFloat(0f, 6.28318f, infiniteRepeatable(animation = tween(if (audioLevel > 80) 300 else 520)), label = "wave-phase")
    Row(modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        repeat(41) { i ->
            val movement = 0.25f + 0.75f * abs(sin(phase + i * 0.38f))
            val level = (audioLevel / 255f).coerceIn(0f, 1f)
            val h = if (active) 4f + movement * (0.35f + level) * (if (compact) 25f else 30f) else 5f + ((i * 13) % 6)
            Box(Modifier.width(3.dp).height(h.coerceIn(4f, if (compact) 30f else 36f).dp).clip(CircleShape).background(if (active) Color(0xFFFF5050) else Color(0xFF79BDF4)))
        }
    }
}

@Composable
private fun StatusTile(title: String, value: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Card(modifier.height(112.dp), colors = CardDefaults.cardColors(containerColor = Panel2), shape = RoundedCornerShape(13.dp), border = BorderStroke(1.dp, Color(0xFF3B535C))) {
        Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = Mint, modifier = Modifier.size(22.dp))
            Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(value, color = Mint, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text(detail, color = Muted, fontSize = 9.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun FrequencyTile(code: String, channel: String, modifier: Modifier) {
    Card(modifier.height(112.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFB8D88B)), shape = RoundedCornerShape(12.dp), border = BorderStroke(3.dp, Color(0xFF405B3B))) {
        Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("القناة المحددة", color = Color(0xFF20351C), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(code, color = Color(0xFF193018), fontSize = 35.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
            Text(channel, color = Color(0xFF30492B), fontSize = 10.sp, maxLines = 1)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { repeat(17) { Box(Modifier.width(2.dp).height(if (it % 4 == 0) 7.dp else 3.dp).background(Color(0xFF536B43))) } }
        }
    }
}

@Composable
private fun BottomBar(current: WadehPage, onSelect: (WadehPage) -> Unit) {
    NavigationBar(containerColor = if (activeWadehTheme == 3) Color(0xFF031A10) else if (activeWadehTheme == 2) Color(0xFF050505) else Color(0xFF001746), contentColor = Color.White) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            val tabs = listOf(
                Triple(WadehPage.Home, "الرئيسية", Icons.Default.Home),
                Triple(WadehPage.Conversation, "الرسائل", Icons.Default.Chat),
                Triple(WadehPage.OnlineUsers, "المتواجدون", Icons.Default.Groups),
                Triple(WadehPage.Settings, "الإعدادات", Icons.Default.Settings)
            )
            tabs.forEach { (target, label, icon) ->
                NavigationBarItem(selected = current == target, onClick = { onSelect(target) }, icon = { Icon(icon, null) }, label = { Text(label, fontSize = 9.sp) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.White, selectedTextColor = Color.White, indicatorColor = if (activeWadehTheme == 3) Color(0xFF26764D) else Color(0xFF0874E8), unselectedIconColor = if (activeWadehTheme == 3) Color(0xFFA6CDB5) else Color(0xFF9CCEFF), unselectedTextColor = if (activeWadehTheme == 3) Color(0xFFA6CDB5) else Color(0xFF9CCEFF)))
            }
        }
    }
}
@Composable
private fun ScreenShell(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Night).imePadding()) {
        Header(title, onBack)
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), content = content)
    }
}

@Composable
private fun ChannelsScreen(channels: List<WadehChannel>, loadError: String?, onBack: () -> Unit, onCreate: () -> Unit, onJoin: () -> Unit, onRedeem: () -> Unit, onSelect: (String, String) -> Unit) {
    ScreenShell("القنوات", onBack) {
        var filter by remember { mutableStateOf("الكل") }
        var query by remember { mutableStateOf("") }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("ابحث عن قناة") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("الكل", "عامة", "إنسانية", "خاصة").forEach { label ->
                FilterChip(selected = filter == label, onClick = { filter = label }, label = { Text(label) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MintDark, selectedLabelColor = Color.White))
            }
        }
        val visibleChannels = channels.filter { channel ->
            (filter == "الكل" || filter == channel.displayKind) && channel.name.contains(query, true)
        }
        Text("القنوات العامة المحمّلة من الخادم", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
        if (visibleChannels.isEmpty()) {
            Text(if (channels.isEmpty()) (loadError ?: "لا توجد قنوات عامة منشورة حالياً.") else "لا توجد نتائج مطابقة.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 18.dp))
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
            items(visibleChannels) { channel ->
                val name = channel.name
                val code = channel.code
                val type = channel.displayKind
                Card(Modifier.fillMaxWidth().clickable { onSelect(name, code) }, colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(15.dp)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (type == "خاصة") Icons.Default.Lock else if (type == "إنسانية") Icons.Default.VolunteerActivism else Icons.Default.Public, null, tint = Blue, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) { Text(name, color = Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp); Text("قناة $type • العدد الفعلي يظهر بعد الاتصال", color = Color(0xFF657078), fontSize = 10.sp) }
                        Text(code, color = Ink, fontSize = 20.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black)
                        Icon(Icons.Default.ChevronLeft, null, tint = Blue)
                    }
                }
            }
        }
        OutlinedButton(onClick = onJoin, Modifier.fillMaxWidth().padding(bottom = 8.dp)) { Icon(Icons.Default.Login, null); Spacer(Modifier.width(8.dp)); Text("الانضمام برقم القناة") }
        OutlinedButton(onClick = onRedeem, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) { Icon(Icons.Default.VpnKey, null); Spacer(Modifier.width(8.dp)); Text("لدي رمز دعوة") }
        Button(onClick = onCreate, Modifier.fillMaxWidth().padding(bottom = 16.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue), shape = RoundedCornerShape(13.dp)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("إنشاء قناة جديدة") }
    }
}

@Composable
private fun ChannelDetailsScreen(name: String, code: String, onBack: () -> Unit, onMembers: () -> Unit, onInvite: () -> Unit, onManage: () -> Unit) {
    ScreenShell("تفاصيل القناة", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Podcasts, null, tint = Blue, modifier = Modifier.size(54.dp))
                Text(name, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Black)
                Text("رقم القناة: $code", color = Ink, fontSize = 17.sp)
                Text("بيانات الحضور والاتصال ستظهر بعد ربط الخادم", color = Color(0xFF69747A), fontSize = 11.sp, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(18.dp))
        ActionRow("المتواجدون في القناة", "عرض الأعضاء والصلاحيات", Icons.Default.Groups, onMembers)
        ActionRow("دعوة أعضاء", "رابط دعوة أو رمز QR للقنوات الخاصة", Icons.Default.Share, onInvite)
        ActionRow("إدارة القناة", "صلاحيات المالك والمشرفين والأعضاء", Icons.Default.Tune, onManage)
    }
}

@Composable
private fun CreateChannelScreen(name: String, type: String, onName: (String) -> Unit, onType: (String) -> Unit, onBack: () -> Unit, onCreate: () -> Unit) {
    ScreenShell("إنشاء قناة", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("أنشئ مساحة للتواصل", color = Ink, fontWeight = FontWeight.Black, fontSize = 18.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(name, onName, Modifier.fillMaxWidth(), label = { Text("اسم القناة") }, placeholder = { Text("مثلاً: فريق الإغاثة") }, singleLine = true)
                Spacer(Modifier.height(12.dp))
                Text("نوع القناة", color = Ink, fontWeight = FontWeight.Bold)
                listOf("عامة", "إنسانية", "خاصة").forEach { option ->
                    Row(Modifier.fillMaxWidth().clickable { onType(option) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = type == option, onClick = { onType(option) })
                        Text(option, color = Ink)
                    }
                }
                Text(if (type == "خاصة") "الدخول بدعوة أو رمز فقط، وليس بمجرد معرفة الرقم." else "يمكن للمستخدمين العثور على القناة والانضمام وفق صلاحياتها.", color = Color(0xFF68757A), fontSize = 11.sp)
                Spacer(Modifier.height(14.dp))
                Button(onClick = onCreate, Modifier.fillMaxWidth(), enabled = name.trim().length >= 2, colors = ButtonDefaults.buttonColors(containerColor = MintDark)) { Text("إنشاء القناة", color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun InviteScreen(channel: String, code: String, onBack: () -> Unit) {
    ScreenShell("دعوة إلى القناة", onBack) {
        Spacer(Modifier.height(18.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.QrCode2, null, tint = Blue, modifier = Modifier.size(88.dp))
                Text(channel, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text("رقم القناة: $code", color = Ink, fontSize = 16.sp)
                Spacer(Modifier.height(18.dp))
                Text("رابط الدعوة سيُنشأ من الخادم بعد تفعيل صلاحيات مالك القناة.", color = Color(0xFF667078), textAlign = TextAlign.Center, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Link, null); Spacer(Modifier.width(8.dp)); Text("إنشاء رابط دعوة — قريباً") }
                OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.QrCode, null); Spacer(Modifier.width(8.dp)); Text("عرض رمز QR — قريباً") }
            }
        }
    }
}

@Composable
private fun MembersScreen(channel: String, onBack: () -> Unit) {
    ScreenShell("المتواجدون", onBack) {
        Spacer(Modifier.height(10.dp))
        Text(channel, color = Mint, fontWeight = FontWeight.Bold)
        Text("لا توجد بيانات حضور حية قبل تشغيل خدمة الاتصال", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Groups, null, tint = Mint, modifier = Modifier.size(48.dp))
                Text("بانتظار الاتصال بالخادم", color = Color.White, fontWeight = FontWeight.Bold)
                Text("سيظهر هنا الأعضاء المتصلون فعلياً وأدوارهم داخل القناة.", color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun ProfileScreen(name: String, accountCode: String, onBack: () -> Unit, onEdit: () -> Unit, onSettings: () -> Unit, onLogin: () -> Unit, signedIn: Boolean, onLogout: () -> Unit, onActivity: () -> Unit, onNotifications: () -> Unit) {
    ScreenShell("حسابي", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.AccountCircle, null, tint = Blue, modifier = Modifier.size(86.dp))
                Text(name, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Black)
                if (signedIn && accountCode.isNotBlank()) Text("رقم المعرف: $accountCode", color = Color(0xFF0874E8), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(if (signedIn) "الحساب متصل بالخادم" else "لم يتم تسجيل الدخول", color = Color(0xFF667078), fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                OutlinedButton(onClick = onLogin, Modifier.fillMaxWidth()) { Text(if (signedIn) "إعادة تسجيل الدخول" else "تسجيل الدخول أو إنشاء حساب") }
                if (signedIn) OutlinedButton(onClick = onLogout, Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }
                Button(onClick = onEdit, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Blue)) { Icon(Icons.Default.Edit, null); Spacer(Modifier.width(8.dp)); Text("تعديل الملف الشخصي") }
            }
        }
        Spacer(Modifier.height(12.dp))
        // Account shortcuts are consolidated under the main Settings screen.
    }
}

@Composable
private fun EditProfileScreen(current: String, onBack: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(current) { mutableStateOf(current) }
    ScreenShell("تعديل الملف الشخصي", onBack) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("الاسم الظاهر") }, singleLine = true)
        Spacer(Modifier.height(14.dp))
        Button(onClick = { if (name.isNotBlank()) onSave(name.trim()) }, Modifier.fillMaxWidth(), enabled = name.isNotBlank()) { Text("حفظ التعديلات") }
    }
}

@Composable
private fun ThemePicker(selectedTheme: Int, onTheme: (Int) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Palette, null, tint = Mint)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("المظهر والثيم", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("اختر مظهر التطبيق واحفظ اختيارك تلقائياً", color = Muted, fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            listOf(1 to "الوضع الليلي — أزرق", 2 to "الوضع الليلي — أسود", 3 to "أخضر غامق").forEach { (id, label) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (selectedTheme == id) Color(0xFF0B4C8C) else Color.Transparent)
                        .clickable { onTheme(id) }.padding(horizontal = 9.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = selectedTheme == id, onClick = { onTheme(id) }, colors = RadioButtonDefaults.colors(selectedColor = Mint, unselectedColor = Muted))
                    Spacer(Modifier.width(5.dp))
                    Text(label, color = Color.White, fontSize = 12.sp, fontWeight = if (selectedTheme == id) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun ThemeSettingsScreen(selectedTheme: Int, onBack: () -> Unit, onTheme: (Int) -> Unit) {
    ScreenShell("المظهر والثيم", onBack) {
        Spacer(Modifier.height(12.dp))
        Text("اختر المظهر المناسب لك. يتم حفظ اختيارك تلقائياً.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp))
        ThemePicker(selectedTheme, onTheme)
    }
}

@Composable
private fun UserSettingsScreen(
    currentName: String,
    signedIn: Boolean,
    fontScale: Float,
    onBack: () -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onSaveName: (String) -> Unit,
    onLogout: () -> Unit
) {
    var newName by remember(currentName) { mutableStateOf(currentName) }
    ScreenShell("إعدادات المستخدم", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("تغيير اسم الدخول", color = Color.White, fontWeight = FontWeight.Bold)
                Text("سيظهر الاسم الجديد في الدردشة وقائمة المتواجدين.", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { if (it.length <= 60) newName = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("اسم المستخدم") }
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onSaveName(newName.trim()) },
                    enabled = signedIn && newName.trim().length >= 2 && newName.trim() != currentName,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("حفظ الاسم") }
            }
        }
        Card(Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("حجم الخط: " + (fontScale * 100).toInt() + "%", color = Color.White, fontWeight = FontWeight.Bold)
                Text("تكبير أو تصغير النصوص في التطبيق", color = Muted, fontSize = 11.sp)
                Slider(value = fontScale, onValueChange = onFontScaleChange, valueRange = 0.85f..1.30f, steps = 8)
            }
        }
        Button(
            onClick = onLogout,
            enabled = signedIn,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB3261E))
        ) {
            Text("تسجيل خروج")
        }
    }
}

@Composable
private fun SettingsScreen(notifications: Boolean, speaker: Boolean, pttSounds: Boolean, vibration: Boolean, onBack: () -> Unit, onUserSettings: () -> Unit, onThemeScreen: () -> Unit, onNotifications: (Boolean) -> Unit, onSpeaker: (Boolean) -> Unit, onPttSounds: (Boolean) -> Unit, onVibration: (Boolean) -> Unit, onAudio: () -> Unit, onHelp: () -> Unit, onAbout: () -> Unit, onActivity: () -> Unit, onOpenNotifications: () -> Unit, onPermissions: () -> Unit) {
    ScreenShell("الإعدادات", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(12.dp))
        ActionRow("إعدادات المستخدم", "تغيير اسم الدخول وحجم الخط وتسجيل الخروج", Icons.Default.AccountCircle, onUserSettings)
        ActionRow("المظهر والثيم", "اختر من بين جميع المظاهر المتاحة", Icons.Default.Palette, onThemeScreen)
        ActionRow("الصوت والنداء", "الإشعارات ومكبر الصوت والنغمات والاهتزاز", Icons.Default.GraphicEq, onAudio)
        SettingInfoRow("اللغة", "العربية — اللغة المتاحة حالياً", Icons.Default.Language)
        ActionRow("الأذونات", "إدارة إذن الميكروفون وإعدادات التطبيق من أندرويد", Icons.Default.Security, onPermissions)
        ActionRow("سجل النشاط", "النداءات والقنوات السابقة", Icons.Default.History, onActivity)
        ActionRow("الإشعارات", "تنبيهات الدعوات والقنوات", Icons.Default.Notifications, onOpenNotifications)
        ActionRow("الأمان والخصوصية", "إدارة أذونات التطبيق وخصوصية الحساب", Icons.Default.Security, onPermissions)
        ActionRow("المساعدة والدعم", "تعرف على طريقة استخدام واضح", Icons.Default.Help, onHelp)
        Spacer(Modifier.height(10.dp))
        Text("تصميم وبرمجة", color = Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text("أبو الدرغام البحراني", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text("الإصدار 1.1.0", color = Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun AudioSettingsScreen(notifications: Boolean, speaker: Boolean, pttSounds: Boolean, vibration: Boolean, receiveVolume: Int, microphoneSensitivity: Int, dataSaver: Boolean, audioLevel: Int, isTransmitting: Boolean, onBack: () -> Unit, onNotifications: (Boolean) -> Unit, onSpeaker: (Boolean) -> Unit, onPttSounds: (Boolean) -> Unit, onVibration: (Boolean) -> Unit, onReceiveVolume: (Int) -> Unit, onMicrophoneSensitivity: (Int) -> Unit, onDataSaver: (Boolean) -> Unit, onTestSound: () -> Unit) {
    val context = LocalContext.current
    ScreenShell("الصوت والنداء", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(12.dp))
        SettingSwitch("الإشعارات", "تفعيل تنبيهات التطبيق", Icons.Default.Notifications, notifications, onNotifications)
        SettingSwitch("تحويل الصوت إلى مكبر الصوت", "مفعّل افتراضياً؛ أوقفه لاستخدام سماعة الأذن", Icons.Default.VolumeUp, speaker, onSpeaker)
        SettingSwitch("نغمات بداية ونهاية النداء", "تشغيل النغمتين عند بدء التحدث وإنهائه", Icons.Default.NotificationsActive, pttSounds, onPttSounds)
        SettingSwitch("الاهتزاز عند النداء", "اهتزاز عند الضغط لبدء التحدث وعند الإفلات", Icons.Default.Vibration, vibration, onVibration)
        OutlinedButton(onClick = { vibratePtt(context) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Vibration, null)
            Spacer(Modifier.width(8.dp))
            Text("اختبار الاهتزاز")
        }
        SettingSwitch("توفير البيانات", "استخدام ملف صوت منخفض النطاق للشبكات الضعيفة", Icons.Default.DataSaverOn, dataSaver, onDataSaver)
        Card(Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("مستوى صوت الاستقبال: $receiveVolume%", color = Color.White, fontWeight = FontWeight.Bold)
                Slider(value = receiveVolume.toFloat(), onValueChange = { onReceiveVolume(it.toInt()) }, valueRange = 0f..100f)
                Text("حساسية الميكروفون: $microphoneSensitivity%", color = Color.White, fontWeight = FontWeight.Bold)
                Slider(value = microphoneSensitivity.toFloat(), onValueChange = { onMicrophoneSensitivity(it.toInt()) }, valueRange = 0f..100f)
                OutlinedButton(onClick = onTestSound, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.VolumeUp, null); Spacer(Modifier.width(8.dp)); Text("اختبار نغمة الجهاز")
                }
            }
        }
        Card(Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("اختبار مستوى الميكروفون", color = Color.White, fontWeight = FontWeight.Bold)
                Text(if (isTransmitting) "تحدث الآن لمشاهدة مستوى الصوت الوارد من الميكروفون." else "اضغط باستمرار على زر النداء في الرئيسية لقياس الميكروفون.", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = (audioLevel / 255f).coerceIn(0f, 1f),
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)),
                    color = if (isTransmitting) Color(0xFFFF3030) else Mint,
                    trackColor = Color(0xFF29496D)
                )
                Text(if (isTransmitting) "مستوى الإدخال: $audioLevel / 255" else "الميكروفون في وضع الاستماع", color = Muted, fontSize = 10.sp)
            }
        }
        SettingInfoRow("الميكروفون", "يتطلب السماح باستخدام الميكروفون؛ الحساسية تضبط كسب الإدخال أثناء الاتصال", Icons.Default.Mic)
        SettingInfoRow("اختبار الصوت", "اختبر إخراج الجهاز بالنغمة القصيرة أعلاه", Icons.Default.GraphicEq)
        Text("لن نعرض مؤشرات إشارة أو جودة صوت وهمية؛ ستظهر القيم الحقيقية بعد تفعيل الخدمة واختبارها.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun SettingInfoRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Card(Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Mint, modifier = Modifier.size(25.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold)
                Text(subtitle, color = Muted, fontSize = 10.sp)
            }
            Icon(Icons.Default.Info, null, tint = Muted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Mint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(title, color = Color.White, fontWeight = FontWeight.Bold); Text(subtitle, color = Muted, fontSize = 10.sp) }
            Switch(checked, onCheckedChange = onChecked)
        }
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit = {}) {
    Card(Modifier.fillMaxWidth().padding(bottom = 9.dp).clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Mint, modifier = Modifier.size(25.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(title, color = Color.White, fontWeight = FontWeight.Bold); Text(subtitle, color = Muted, fontSize = 10.sp) }
            Icon(Icons.Default.ChevronLeft, null, tint = Muted)
        }
    }
}

@Composable
private fun HelpScreen(onBack: () -> Unit) {
    ScreenShell("المساعدة", onBack) {
        Spacer(Modifier.height(12.dp))
        listOf("يدخل جميع المستخدمين إلى القناة الافتراضية تلقائياً.", "اضغط باستمرار على زر النداء للتحدث وارفع إصبعك لإنهاء الإرسال.", "يمكنك استخدام زر التحدث داخل الدردشة دون مغادرتها.", "عند انقطاع الشبكة يحاول التطبيق استعادة الاتصال تلقائياً.").forEachIndexed { i, item ->
            Card(Modifier.fillMaxWidth().padding(bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                    Text("${i + 1}.", color = Mint, fontWeight = FontWeight.Black)
                    Spacer(Modifier.width(8.dp))
                    Text(item, color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}


@Composable
private fun AccountScreen(busy: Boolean, error: String?, onBack: () -> Unit, onSubmit: (String) -> Unit) {
    var displayName by remember { mutableStateOf("") }
    ScreenShell("الدخول إلى واضح", onBack) {
        Spacer(Modifier.height(18.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(20.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.AccountCircle, contentDescription = null, tint = Color(0xFF0874E8), modifier = Modifier.size(76.dp))
                Spacer(Modifier.height(12.dp))
                Text("مرحباً بك في واضح", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(8.dp))
                Text(
                    "سيُخصص لك معرّف عشوائي تلقائياً، وسيظهر اسمك في الدردشة.",
                    color = Color(0xFF526B83), fontSize = 13.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(value = displayName, onValueChange = { if (it.length <= 60) displayName = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("اسم المستخدم") }, placeholder = { Text("اكتب اسمك") })
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(error, color = Color(0xFFB3261E), fontSize = 12.sp, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { onSubmit(displayName.trim()) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && displayName.trim().length >= 2,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0874E8))
                ) {
                    Text(if (busy) "جارٍ الدخول..." else "دخول")
                }
                Spacer(Modifier.height(8.dp))
                Text("سيظهر معرّفك العشوائي بعد تسجيل الدخول.", color = Color(0xFF526B83), fontSize = 11.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun JoinChannelScreen(onBack: () -> Unit, onJoin: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    ScreenShell("الانضمام إلى قناة", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(18.dp)) {
                Text("أدخل رقم القناة", color = Ink, fontWeight = FontWeight.Black, fontSize = 19.sp)
                OutlinedTextField(code, { if (it.length <= 3 && it.all(Char::isDigit)) code = it }, Modifier.fillMaxWidth(), label = { Text("رقم من ثلاثة أرقام") }, singleLine = true)
                Text("القنوات الخاصة تتطلب دعوة ولا يكفي معرفة رقمها.", color = Color(0xFF657078), fontSize = 11.sp)
                Button(onClick = { onJoin(code) }, Modifier.fillMaxWidth(), enabled = code.length == 3 && code.toIntOrNull() in 100..999) { Text("متابعة") }
            }
        }
    }
}

@Composable
private fun RedeemInviteScreen(token: String, onToken: (String) -> Unit, onBack: () -> Unit, onRedeem: () -> Unit) {
    ScreenShell("استخدام دعوة", onBack) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(token, onToken, Modifier.fillMaxWidth(), label = { Text("رمز الدعوة") })
        Button(onClick = onRedeem, Modifier.fillMaxWidth(), enabled = token.isNotBlank()) { Text("التحقق والانضمام") }
        Text("سيتم التحقق من صلاحية الرمز وعدد استخداماته من الخادم عند الربط.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun ManageChannelScreen(channel: String, onBack: () -> Unit) {
    ScreenShell("إدارة القناة", onBack) {
        Spacer(Modifier.height(10.dp)); Text(channel, color = Mint, fontWeight = FontWeight.Bold)
        ActionRow("إدارة الأعضاء", "عرض الأعضاء وتغيير أدوارهم", Icons.Default.Groups) {}
        ActionRow("المشرفون", "تعيين المشرفين وإلغاء صلاحياتهم", Icons.Default.AdminPanelSettings) {}
        ActionRow("الدعوات النشطة", "إدارة روابط ورموز الدعوة", Icons.Default.VpnKey) {}
        ActionRow("إيقاف القناة", "تعطيل القناة مؤقتاً", Icons.Default.PauseCircle) {}
        Text("هذه عناصر واجهة؛ تنفيذ الصلاحيات يتطلب ربط API والتحقق من هوية المالك.", color = Muted, fontSize = 11.sp)
    }
}


private fun chatSenderColor(senderCode: String): Color {
    val hue = (senderCode.hashCode().ushr(1) % 360).toFloat()
    return Color.hsv(hue, 0.62f, 0.96f)
}

@Composable
private fun ConversationScreen(token: String, channelCode: String, accountCode: String, onBack: () -> Unit, onNewChatActivity: () -> Unit, onPressStart: () -> Unit, onPressEnd: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val messages = remember(token, channelCode) { mutableStateListOf<WadehChatMessage>() }
    var chatGeneration by remember(token, channelCode) { mutableLongStateOf(-1L) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showEmoji by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(messages.size, keyboardOpen) {
        if (messages.isNotEmpty()) {
            if (keyboardOpen) delay(180)
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(token, channelCode) {
        if (token.isBlank()) {
            error = "سجّل الدخول أولاً لاستخدام المحادثة."
            loading = false
            return@LaunchedEffect
        }
        while (true) {
            try {
                val hadLoadedMessages = messages.isNotEmpty()
                val batch = WadehApi.channelMessages(token, channelCode, messages.lastOrNull()?.id ?: 0L)
                if (chatGeneration != batch.generation) {
                    messages.clear()
                    chatGeneration = batch.generation
                }
                val latest = batch.messages
                val incoming = latest.filter { it.senderCode != accountCode }
                if (hadLoadedMessages && incoming.any { !it.body.startsWith("📳 نكزة") }) onNewChatActivity()
                messages.addAll(latest.filter { incomingMessage -> messages.none { it.id == incomingMessage.id } })
                error = null
                loading = false
            } catch (e: Exception) {
                error = e.message ?: "تعذر تحميل الرسائل."
                loading = false
            }
            kotlinx.coroutines.delay(2500)
        }
    }

    ScreenShell("محادثة القناة $channelCode", onBack) {
        Card(Modifier.fillMaxWidth().weight(1f), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxSize().padding(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("رسائل نصية ورموز تعبيرية فقط", color = Muted, fontSize = 11.sp)
                    Text("${messages.size} رسالة", color = Mint, fontSize = 11.sp)
                }
                if (loading) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mint) }
                } else if (messages.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text("ابدأ المحادثة برسالة أو رمز تعبيري 👋", color = Muted, textAlign = TextAlign.Center)
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f), reverseLayout = false, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(messages, key = { it.id }) { item ->
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(if (item.senderCode == accountCode) Color(0xFF0B4C8C) else Panel2)
                                    .padding(horizontal = 11.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    item.displayName.ifBlank { "معرّف ${item.senderCode}" },
                                    color = chatSenderColor(item.senderCode),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(item.body, color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }
                }
                if (!error.isNullOrBlank()) Text(error!!, color = Color(0xFFFFB4AB), fontSize = 11.sp)
            }
        }
        if (showEmoji) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("😀","😂","❤️","👍","🙏","🔥","👋","🎉","😢","😍").forEach { emoji ->
                    Text(emoji, modifier = Modifier.clickable { draft += emoji }.padding(4.dp), fontSize = 22.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF0B4C8C)).pointerInput(Unit) {
                detectTapGestures(onPress = { onPressStart(); tryAwaitRelease(); onPressEnd() })
            }, contentAlignment = Alignment.Center) { Icon(Icons.Default.Mic, "اضغط باستمرار للتحدث", tint = Color.White) }
            IconButton(onClick = { showEmoji = !showEmoji }) { Icon(Icons.Default.EmojiEmotions, "الرموز التعبيرية", tint = Mint) }
            IconButton(onClick = {
                if (token.isNotBlank()) scope.launch {
                    runCatching { WadehApi.sendChannelMessage(token, channelCode, "📳 نكزة من $accountCode") }
                        .onSuccess { sent -> if (messages.none { it.id == sent.id }) messages.add(sent) }
                        .onFailure { error = it.message ?: "تعذر إرسال النكزة." }
                }
            }) { Icon(Icons.Default.Vibration, "إرسال نكزة اهتزازية", tint = Mint) }
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 1000) draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("اكتب رسالة...") },
                maxLines = 4,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    focusedBorderColor = Mint, unfocusedBorderColor = Color(0xFF4776A5),
                    cursorColor = Mint, focusedPlaceholderColor = Muted, unfocusedPlaceholderColor = Muted
                )
            )
            IconButton(
                enabled = draft.isNotBlank() && !sending && token.isNotBlank(),
                onClick = {
                    val message = draft.trim()
                    if (message.isNotEmpty()) {
                        sending = true
                        scope.launch {
                            try {
                                val sent = WadehApi.sendChannelMessage(token, channelCode, message)
                                if (messages.none { it.id == sent.id }) messages.add(sent)
                                draft = ""
                                showEmoji = false
                                error = null
                            } catch (e: Exception) {
                                error = e.message ?: "تعذر إرسال الرسالة."
                            } finally { sending = false }
                        }
                    }
                }
            ) { Icon(Icons.Default.Send, "إرسال", tint = if (draft.isNotBlank()) Mint else Muted) }
        }
            }
}


@Composable
private fun StatisticsScreen(onBack: () -> Unit) {
    ScreenShell("الإحصائيات", onBack) {
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("النداءات", "—", Modifier.weight(1f))
            StatCard("القنوات", "—", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("مدة التحدث", "—", Modifier.weight(1f))
            StatCard("المتواجدون", "—", Modifier.weight(1f))
        }
        Text("ستُعرض الإحصائيات الحقيقية بعد ربط التطبيق بالخادم وخدمة الصوت.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun StatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier.padding(bottom = 9.dp).height(104.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
            Text(title, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun AboutScreen(onBack: () -> Unit) {
    ScreenShell("حول التطبيق", onBack) {
        Spacer(Modifier.height(16.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel2), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, Color(0xFF258FE0))) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                WadehRadioMark(Modifier.size(104.dp))
                Spacer(Modifier.height(8.dp))
                Text("واضح", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Text("إذا نادى أحد، الكل يسمع ويستجيب", color = Color(0xFFD7E9FF), fontSize = 12.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(18.dp))
                Text("منصة نداء واستجابة عبر القنوات، صُممت لتسهيل التواصل السريع بين الأفراد والفرق.", color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Divider(color = Color(0xFF2C5F9C))
                Spacer(Modifier.height(12.dp))
                Text("الإصدار 1.1.0", color = Color(0xFFB9DFFF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("ملاحظة: الاتصال الصوتي مدمج برمجياً، ويتطلب تفعيل مفاتيح Agora على الخادم واختباره بين جهازين قبل اعتماده.", color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ActivityScreen(onBack: () -> Unit) {
    ScreenShell("سجل النشاط", onBack) {
        Spacer(Modifier.height(12.dp))
        EmptyState(Icons.Default.History, "لا يوجد سجل بعد", "سيظهر هنا سجل النداءات والانضمام والمغادرة بعد تفعيل الخدمة.")
    }
}

@Composable
private fun NotificationsScreen(onBack: () -> Unit) {
    ScreenShell("الإشعارات", onBack) {
        Spacer(Modifier.height(12.dp))
        EmptyState(Icons.Default.NotificationsNone, "لا توجد إشعارات", "ستظهر هنا تنبيهات الدعوات والقنوات والنداءات.")
    }
}

@Composable
private fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = Mint, modifier = Modifier.size(48.dp))
            Text(title, color = Color.White, fontWeight = FontWeight.Bold)
            Text(detail, color = Muted, textAlign = TextAlign.Center, fontSize = 11.sp)
        }
    }
}


@Composable
private fun OnlineUsersScreen(users: List<WadehOnlineUser>, error: String?, onBack: () -> Unit) {
    ScreenShell("المتواجدون في التطبيق", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Groups, null, tint = Mint, modifier = Modifier.size(34.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("المتواجدون الآن", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("يتم تحديث القائمة تلقائياً", color = Muted, fontSize = 10.sp)
                }
                Text(users.size.toString(), color = Mint, fontSize = 27.sp, fontWeight = FontWeight.Black)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (!error.isNullOrBlank() && users.isEmpty()) {
            Text(error, color = Color(0xFFFFB4AB), fontSize = 12.sp)
        } else if (users.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("لا يوجد مستخدمون متصلون حالياً.", color = Muted, textAlign = TextAlign.Center)
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(users, key = { it.userCode }) { user ->
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF42E69B)))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(user.displayName.ifBlank { "مستخدم" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("متصل الآن", color = Color(0xFF42E69B), fontSize = 10.sp)
                            }
                            Text(user.userCode, color = Mint, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black, fontSize = 18.sp)
                        }
                    }
                }
            }
        }
    }
}