package com.nidaai.app

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

private val Night = Color(0xFF031B55)
private val Panel = Color(0xFF06285F)
private val Panel2 = Color(0xFF0A397B)
private val Mint = Color(0xFF35D7FF)
private val MintDark = Color(0xFF0874E8)
private val Blue = Color(0xFF1689D8)
private val Red = Color(0xFFE53935)
private val Paper = Color(0xFFEAF4FF)
private val Ink = Color(0xFF102B49)
private val Muted = Color(0xFFA9C7E8)

private enum class WadehPage { Home, Channels, Conversation, Statistics, Members, Profile, Settings, AudioSettings, About, CreateChannel, Invite, ChannelDetails, EditProfile, Help, Login, Register, JoinChannel, RedeemInvite, ManageChannel, Activity, Notifications, Recover, Admin, ChangePassword, RecoverySetup }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = darkColorScheme(
                    primary = Blue, secondary = Mint, background = Night, surface = Panel,
                    onPrimary = Color.White, onSecondary = Color.White, onBackground = Color.White, onSurface = Color.White
                )) { WadehApp() }
            }
        }
    }
}

@Composable
private fun WadehApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(WadehPage.Home) }
    var selectedChannel by remember { mutableStateOf("القناة العامة") }
    var selectedCode by remember { mutableStateOf("101") }
    var channelType by remember { mutableStateOf("عامة") }
    var isTransmitting by remember { mutableStateOf(false) }
    var voiceJoined by remember { mutableStateOf(false) }
    var voiceConnecting by remember { mutableStateOf(false) }
    var activeVoiceCode by remember { mutableStateOf("") }
    var voiceClient by remember { mutableStateOf<WadehVoiceClient?>(null) }
    var notifications by remember { mutableStateOf(true) }
    var speaker by remember { mutableStateOf(true) }
    var channelName by remember { mutableStateOf("") }
    var profileName by remember { mutableStateOf(WadehSession.displayName(context).ifBlank { "اسم المستخدم" }) }
    var profileId by remember { mutableStateOf(WadehSession.publicId(context)) }
    var profileRole by remember { mutableStateOf(WadehSession.accountRole(context)) }
    var sessionToken by remember { mutableStateOf(WadehSession.token(context)) }
    var signedIn by remember { mutableStateOf(sessionToken.isNotBlank()) }
    var accountBusy by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }
    var securityQuestions by remember { mutableStateOf<List<WadehSecurityQuestion>>(emptyList()) }
    var securityQuestionsError by remember { mutableStateOf<String?>(null) }
    var channels by remember { mutableStateOf<List<WadehChannel>>(emptyList()) }
    var channelError by remember { mutableStateOf<String?>(null) }
    var inviteToken by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("سجّل الدخول وانضم إلى قناة لبدء الاتصال الصوتي.") }

    val go: (WadehPage) -> Unit = { page = it }

    val startVoice: () -> Unit = {
        if (sessionToken.isBlank()) {
            notice = "سجّل الدخول أولاً لبدء النداء."
            go(WadehPage.Login)
        } else if (!voiceConnecting && !voiceJoined) {
            voiceConnecting = true
            notice = "جارٍ تجهيز الاتصال الصوتي..."
            val connectingToken = sessionToken
            val connectingCode = selectedCode
            scope.launch {
                try {
                    if (connectingCode == "101") {
                        WadehApi.joinPublicChannel(connectingToken, connectingCode)
                    }
                    val credentials = WadehApi.rtcToken(connectingToken, connectingCode)
                    val client = WadehVoiceClient(context) { event ->
                        when (event) {
                            "connected" -> {
                                voiceJoined = true
                                voiceConnecting = false
                                activeVoiceCode = connectingCode
                                scope.launch { try { WadehApi.voicePresence(connectingToken, connectingCode, "join") } catch (_: Exception) { } }
                                notice = "اتصلت بالقناة. اضغط زر النداء لبدء التحدث."
                            }
                            "disconnected", "connection_lost" -> {
                                scope.launch { try { WadehApi.voicePresence(connectingToken, connectingCode, "leave") } catch (_: Exception) { } }
                                voiceJoined = false
                                voiceConnecting = false
                                activeVoiceCode = ""
                                isTransmitting = false
                                notice = "انقطع الاتصال الصوتي. حاول الانضمام مجدداً."
                            }
                            "token_will_expire", "token_expired" -> {
                                scope.launch {
                                    try {
                                        val refreshed = WadehApi.rtcToken(connectingToken, connectingCode)
                                        val result = voiceClient?.renewToken(refreshed.token) ?: -1
                                        notice = if (result == 0) "تم تجديد صلاحية الاتصال الصوتي." else "تعذر تجديد رمز الاتصال الصوتي."
                                    } catch (error: Exception) {
                                        notice = error.message ?: "تعذر تجديد رمز الاتصال الصوتي."
                                    }
                                }
                            }
                            "reconnecting" -> notice = "جارٍ إعادة الاتصال الصوتي..."
                            "participant_joined" -> notice = "انضم مشارك جديد إلى القناة."
                            "participant_left" -> notice = "غادر أحد المشاركين القناة."
                            else -> if (event.startsWith("error:")) {
                                scope.launch { try { WadehApi.voicePresence(connectingToken, connectingCode, "leave") } catch (_: Exception) { } }
                                voiceJoined = false
                                voiceConnecting = false
                                activeVoiceCode = ""
                                isTransmitting = false
                                notice = "تعذر الاتصال الصوتي (" + event.substringAfter(':') + ")."
                            }
                        }
                    }
                    voiceClient = client
                    val result = client.join(credentials, speaker)
                    if (result != 0) {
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

    val microphonePermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoice()
        else notice = "يلزم السماح باستخدام الميكروفون حتى تتمكن من النداء."
    }

    LaunchedEffect(voiceJoined, sessionToken, activeVoiceCode) {
        if (voiceJoined && sessionToken.isNotBlank()) {
            while (true) {
                delay(15000)
                try { WadehApi.voicePresence(sessionToken, activeVoiceCode, "heartbeat") } catch (_: Exception) { }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (sessionToken.isNotBlank()) {
            try {
                val currentProfile = WadehApi.currentUser(sessionToken)
                profileName = currentProfile.displayName
                profileId = currentProfile.publicId
                profileRole = currentProfile.accountRole
                signedIn = true
                WadehSession.save(context, sessionToken, profileName, profileId, profileRole)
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
            securityQuestions = WadehApi.securityQuestions()
            securityQuestionsError = null
        } catch (error: Exception) {
            securityQuestionsError = error.message ?: "تعذر تحميل أسئلة الاستعادة."
        }
        try {
            channels = WadehApi.publicChannels()
            channelError = null
        } catch (error: Exception) {
            channelError = error.message ?: "تعذر تحميل القنوات من الخادم."
        }
    }
    val submitAccount: (Boolean, String, String, String, String, String) -> Unit = { register, name, publicId, password, questionId, answer ->
        accountBusy = true
        accountError = null
        scope.launch {
            try {
                val result = if (register) WadehApi.register(publicId, name, password, questionId, answer) else WadehApi.login(publicId, password)
                sessionToken = result.token
                profileName = result.displayName
                profileId = result.publicId
                profileRole = result.accountRole
                WadehSession.save(context, result.token, result.displayName, result.publicId, result.accountRole)
                signedIn = true
                notice = if (register) "تم إنشاء حسابك بنجاح. احفظ معرّفك: ${result.publicId}" else "مرحباً بعودتك. معرّفك: ${result.publicId}"
                go(WadehPage.Profile)
            } catch (error: Exception) {
                accountError = error.message ?: "تعذر الاتصال بالخادم."
            } finally {
                accountBusy = false
            }
        }
    }
    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = Night) {
        Column(Modifier.fillMaxSize()) {
            when (page) {
                WadehPage.Home -> HomeScreen(isTransmitting, notice, selectedChannel, selectedCode, onTransmit = {
                    if (!voiceJoined) {
                        if (voiceConnecting) {
                            notice = "انتظر حتى يكتمل الاتصال بالقناة."
                        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            startVoice()
                        } else {
                            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    } else {
                        val enable = !isTransmitting
                        val result = voiceClient?.setMicrophoneEnabled(enable) ?: -1
                        if (result == 0) {
                            isTransmitting = enable
                            scope.launch { try { WadehApi.voicePresence(sessionToken, activeVoiceCode, if (enable) "talk_start" else "talk_stop") } catch (_: Exception) { } }
                            notice = if (enable) "الميكروفون مفتوح — أنت تتحدث الآن." else "تم إيقاف إرسال صوتك. ما زلت تستمع إلى القناة."
                        } else {
                            notice = "تعذر تغيير حالة الميكروفون."
                        }
                    }
                }, onChannels = {
                    voiceClient?.leave()
                    voiceClient = null
                    voiceJoined = false
                    voiceConnecting = false
                    isTransmitting = false
                    go(WadehPage.Channels)
                })
                WadehPage.Channels -> ChannelsScreen(channels = channels, loadError = channelError, onBack = { go(WadehPage.Home) }, onCreate = { go(WadehPage.CreateChannel) }, onJoin = { go(WadehPage.JoinChannel) }, onRedeem = { go(WadehPage.RedeemInvite) }, onSelect = { name, code ->
                    selectedChannel = name; selectedCode = code; go(WadehPage.ChannelDetails)
                })
                WadehPage.Conversation -> ConversationScreen(sessionToken, selectedCode, selectedChannel, onBack = { go(WadehPage.Home) })
                WadehPage.Statistics -> StatisticsScreen(sessionToken, onBack = { go(WadehPage.Home) })
                WadehPage.Members -> MembersScreen(sessionToken, selectedCode, selectedChannel, onBack = { go(WadehPage.ChannelDetails) })
                WadehPage.Profile -> ProfileScreen(profileName, profileId, profileRole, onBack = { go(WadehPage.Home) }, onEdit = { go(WadehPage.EditProfile) }, onSettings = { go(WadehPage.Settings) }, onLogin = { go(WadehPage.Login) }, onAdmin = { go(WadehPage.Admin) }, onChangePassword = { go(WadehPage.ChangePassword) }, onRecoverySetup = { go(WadehPage.RecoverySetup) }, signedIn = signedIn, onLogout = {
                    scope.launch {
                        try {
                            voiceClient?.leave()
                            voiceClient = null
                            voiceJoined = false
                            voiceConnecting = false
                            isTransmitting = false
                            if (sessionToken.isNotBlank()) WadehApi.logout(sessionToken)
                        } catch (error: Exception) {
                            notice = error.message ?: "تعذر إنهاء الجلسة على الخادم."
                        } finally {
                            WadehSession.clear(context)
                            sessionToken = ""
                            signedIn = false
                            profileName = "اسم المستخدم"
                            profileId = ""
                            profileRole = "user"
                        }
                    }
                }, onActivity = { go(WadehPage.Activity) }, onNotifications = { go(WadehPage.Notifications) })
                WadehPage.Settings -> SettingsScreen(notifications, speaker, onBack = { go(WadehPage.Home) },
                    onNotifications = { notifications = it }, onSpeaker = { speaker = it; voiceClient?.setSpeakerEnabled(it) }, onAudio = { go(WadehPage.AudioSettings) }, onHelp = { go(WadehPage.Help) }, onAbout = { go(WadehPage.About) })
                WadehPage.AudioSettings -> AudioSettingsScreen(speaker, onBack = { go(WadehPage.Settings) }, onSpeaker = { speaker = it; voiceClient?.setSpeakerEnabled(it) })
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
                WadehPage.Invite -> InviteScreen(sessionToken, selectedChannel, selectedCode, onBack = { go(WadehPage.ChannelDetails) })
                WadehPage.ChannelDetails -> ChannelDetailsScreen(selectedChannel, selectedCode, onBack = { go(WadehPage.Channels) },
                    onMembers = { go(WadehPage.Members) }, onInvite = { go(WadehPage.Invite) }, onManage = { go(WadehPage.ManageChannel) },
                    onLeave = {
                        scope.launch {
                            try {
                                WadehApi.leaveChannel(sessionToken, selectedCode)
                                channels = channels.filterNot { it.code == selectedCode }
                                notice = "غادرت القناة بنجاح."
                                go(WadehPage.Channels)
                            } catch (error: Exception) {
                                notice = error.message ?: "تعذرت مغادرة القناة."
                            }
                        }
                    })
                WadehPage.EditProfile -> EditProfileScreen(profileName, onBack = { go(WadehPage.Profile) }, onSave = { newName ->
                    scope.launch {
                        try {
                            profileName = WadehApi.updateProfile(sessionToken, newName)
                            notice = "تم تحديث الاسم على حسابك."
                            go(WadehPage.Profile)
                        } catch (error: Exception) {
                            notice = error.message ?: "تعذر تحديث الاسم."
                        }
                    }
                })
                WadehPage.Help -> HelpScreen(onBack = { go(WadehPage.Settings) })
                WadehPage.Login -> AccountScreen(false, accountBusy, accountError, securityQuestions, securityQuestionsError,
                    onBack = { go(WadehPage.Profile) },
                    onSwitch = { accountError = null; go(WadehPage.Register) },
                    onRecover = { accountError = null; go(WadehPage.Recover) },
                    onSubmit = { name, publicId, password, questionId, answer -> submitAccount(false, name, publicId, password, questionId, answer) })
                WadehPage.Register -> AccountScreen(true, accountBusy, accountError, securityQuestions, securityQuestionsError,
                    onBack = { go(WadehPage.Profile) },
                    onSwitch = { accountError = null; go(WadehPage.Login) },
                    onRecover = { accountError = null; go(WadehPage.Recover) },
                    onSubmit = { name, publicId, password, questionId, answer -> submitAccount(true, name, publicId, password, questionId, answer) })
                WadehPage.Admin -> AdminScreen(sessionToken, profileRole, onBack = { go(WadehPage.Profile) })
                WadehPage.ChangePassword -> ChangePasswordScreen(accountBusy, accountError, onBack = { go(WadehPage.Profile) }, onSubmit = { oldPassword, newPassword ->
                    accountBusy = true
                    accountError = null
                    scope.launch {
                        try {
                            WadehApi.changePassword(sessionToken, oldPassword, newPassword)
                            notice = "تم تغيير كلمة المرور بنجاح."
                            go(WadehPage.Profile)
                        } catch (error: Exception) {
                            accountError = error.message ?: "تعذر تغيير كلمة المرور."
                        } finally {
                            accountBusy = false
                        }
                    }
                })
                WadehPage.RecoverySetup -> RecoverySetupScreen(securityQuestions, accountBusy, accountError, onBack = { go(WadehPage.Profile) }, onSubmit = { questionId, answer ->
                    accountBusy = true
                    accountError = null
                    scope.launch {
                        try {
                            WadehApi.setupRecovery(sessionToken, questionId, answer)
                            notice = "تم حفظ سؤال الاستعادة والإجابة السرية."
                            go(WadehPage.Profile)
                        } catch (error: Exception) {
                            accountError = error.message ?: "تعذر حفظ بيانات الاستعادة."
                        } finally {
                            accountBusy = false
                        }
                    }
                })
                WadehPage.Recover -> RecoverAccountScreen(accountBusy, accountError, onBack = { go(WadehPage.Login) }, onSubmit = { publicId, answer, newPassword ->
                    accountBusy = true
                    accountError = null
                    scope.launch {
                        try {
                            WadehApi.recoverAccount(publicId, answer, newPassword)
                            notice = "تم تحديث كلمة المرور. يمكنك تسجيل الدخول الآن."
                            go(WadehPage.Login)
                        } catch (error: Exception) {
                            accountError = error.message ?: "تعذرت استعادة الحساب."
                        } finally {
                            accountBusy = false
                        }
                    }
                })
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
                WadehPage.ManageChannel -> ManageChannelScreen(selectedChannel, onBack = { go(WadehPage.ChannelDetails) }, onMembers = { go(WadehPage.Members) }, onInvite = { go(WadehPage.Invite) })
                WadehPage.Activity -> ActivityScreen(sessionToken, { go(WadehPage.Home) })
                WadehPage.Notifications -> NotificationsScreen(sessionToken, { go(WadehPage.Home) })
            }
            if (page in listOf(WadehPage.Home, WadehPage.Channels, WadehPage.Conversation, WadehPage.Statistics, WadehPage.Settings)) {
                BottomBar(page, onSelect = go)
            }
        }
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
    onTransmit: () -> Unit,
    onChannels: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "call-button-pulse")
    val pulse = pulseTransition.animateFloat(initialValue = 1f, targetValue = 1.035f, animationSpec = infiniteRepeatable(animation = tween(950, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse), label = "call-button-scale")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 700.dp || maxWidth < 360.dp
        val horizontalPadding = if (maxWidth < 360.dp) 10.dp else 14.dp
        val tileHeight = if (compact) 88.dp else 108.dp
        val buttonSize = (if (compact) maxHeight * 0.29f else maxHeight * 0.34f)
            .coerceIn(164.dp, 244.dp)
        val titleSize = if (maxWidth < 360.dp) 11.sp else 13.sp

        Column(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF031B55), Color(0xFF006BE8), Color(0xFF02194D))))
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

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Card(
                        Modifier.weight(1f).height(tileHeight),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF05285F)),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(2.dp, Mint)
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                                repeat(5) { i ->
                                    Box(
                                        Modifier.width(6.dp).height((10 + i * 6).dp)
                                            .clip(RoundedCornerShape(2.dp)).background(Mint)
                                    )
                                }
                            }
                            Text("—", color = Mint, fontSize = if (compact) 18.sp else 21.sp, fontWeight = FontWeight.Black)
                            Text("الإشارة بعد الاتصال", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Card(
                        Modifier.weight(1f).height(tileHeight),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF05285F)),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(2.dp, Blue)
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.Groups, contentDescription = null, tint = Red, modifier = Modifier.size(if (compact) 23.dp else 27.dp))
                            Text("—", color = Color.White, fontSize = if (compact) 18.sp else 21.sp, fontWeight = FontWeight.Black)
                            Text("المتواجدون فعلياً", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Card(
                        Modifier.weight(1f).height(tileHeight),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF05285F)),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(2.dp, Blue)
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(if (compact) 22.dp else 25.dp))
                            Text("—", color = Color.White, fontSize = if (compact) 18.sp else 21.sp, fontWeight = FontWeight.Black)
                            Text("جودة الصوت بعد الربط", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
            Text(if (active) "وضع النداء" else "جاهز للاستجابة", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(if (compact) 8.dp else 12.dp))

            Box(
                Modifier.size(buttonSize).graphicsLayer { scaleX = if (active) pulse.value else 1f; scaleY = if (active) pulse.value else 1f }.clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFF20B9FF), Color(0xFF064BBA), Color(0xFF03143B))))
                    .clickable(onClick = onTransmit)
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
                            if (active) "إنهاء النداء" else "اضغط للنداء",
                            color = Color.White,
                            fontSize = if (compact) 18.sp else 22.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(23) { i ->
                    Box(
                        Modifier.width(4.dp).height((7 + ((i * 17) % 24)).dp)
                            .clip(CircleShape)
                            .background(if (active) Color(0xFF35D7FF) else Color(0xFF79BDF4))
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(if (active) "أنت تتحدث الآن عبر القناة" else "اضغط لبدء الإرسال الصوتي", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("استدعاء واستجابة عبر قناة واضح", color = Color(0xFFD7E9FF), fontSize = 11.sp)

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF05285F)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)
            ) {
                Text(notice, color = Color.White, fontSize = 10.sp, modifier = Modifier.padding(10.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("القناة الحالية: $channel • $code", color = Color.White, fontSize = 10.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onChannels) {
                    Text("تغيير القناة", color = Color(0xFFBDE7FF), fontSize = 11.sp)
                }
            }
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
    NavigationBar(containerColor = Color(0xFF001746), contentColor = Color.White) {
        val tabs = listOf(
            Triple(WadehPage.Home, "الرئيسية", Icons.Default.Home),
            Triple(WadehPage.Channels, "القنوات", Icons.Default.List),
            Triple(WadehPage.Conversation, "المحادثة", Icons.Default.Chat),
            Triple(WadehPage.Statistics, "الإحصائيات", Icons.Default.BarChart),
            Triple(WadehPage.Settings, "الإعدادات", Icons.Default.Settings)
        )
        tabs.forEach { (target, label, icon) ->
            NavigationBarItem(selected = current == target, onClick = { onSelect(target) }, icon = { Icon(icon, null) }, label = { Text(label, fontSize = 9.sp) },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.White, selectedTextColor = Color.White, indicatorColor = Color(0xFF0874E8), unselectedIconColor = Color(0xFF9CCEFF), unselectedTextColor = Color(0xFF9CCEFF)))
        }
    }
}

@Composable
private fun ScreenShell(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Night)) {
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
private fun ChannelDetailsScreen(name: String, code: String, onBack: () -> Unit, onMembers: () -> Unit, onInvite: () -> Unit, onManage: () -> Unit, onLeave: () -> Unit) {
    var confirmLeave by remember(code) { mutableStateOf(false) }
    ScreenShell("تفاصيل القناة", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Podcasts, null, tint = Blue, modifier = Modifier.size(54.dp))
                Text(name, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Black)
                Text("رقم القناة: $code", color = Ink, fontSize = 17.sp)
                Text("افتح قائمة الأعضاء لمعرفة عدد المتصلين صوتياً الآن", color = Color(0xFF69747A), fontSize = 11.sp, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(18.dp))
        ActionRow("أعضاء القناة", "قائمة الأعضاء وعدد المتصلين صوتياً الآن", Icons.Default.Groups, onMembers)
        ActionRow("دعوة أعضاء", "رابط دعوة أو رمز QR للقنوات الخاصة", Icons.Default.Share, onInvite)
        ActionRow("إدارة القناة", "صلاحيات المالك والمشرفين والأعضاء", Icons.Default.Tune, onManage)
        OutlinedButton(
            onClick = { confirmLeave = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFB4AB))
        ) { Text("مغادرة القناة") }
        if (confirmLeave) {
            AlertDialog(
                onDismissRequest = { confirmLeave = false },
                title = { Text("مغادرة القناة؟") },
                text = { Text("لن تتمكن من مشاهدة المحادثة أو الانضمام مجدداً إلى القناة الخاصة إلا بدعوة.") },
                confirmButton = {
                    TextButton(onClick = { confirmLeave = false; onLeave() }) { Text("مغادرة") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmLeave = false }) { Text("إلغاء") }
                }
            )
        }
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
private fun InviteScreen(token: String, channel: String, code: String, onBack: () -> Unit) {
    var invitation by remember(code) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    ScreenShell("دعوة إلى القناة", onBack) {
        Spacer(Modifier.height(18.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.QrCode2, null, tint = Blue, modifier = Modifier.size(72.dp))
                Text(channel, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text("رقم القناة: $code", color = Ink, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                Text("أنشئ رمز دعوة صالحاً لمدة 24 ساعة وبحد أقصى 10 استخدامات.", color = Color(0xFF667078), textAlign = TextAlign.Center, fontSize = 12.sp)
                if (invitation.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    Text("رمز الدعوة — انسخه وشاركه مع الأعضاء:", color = Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text(invitation, color = Blue, fontSize = 13.sp, textAlign = TextAlign.Center)
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Wadeh invitation", invitation))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.ContentCopy, null)
                        Spacer(Modifier.width(8.dp))
                        Text("نسخ رمز الدعوة")
                    }
                    Text("احتفظ بالرمز؛ لن يُعرض مرة أخرى بعد مغادرة هذه الشاشة.", color = Color(0xFF667078), fontSize = 10.sp, textAlign = TextAlign.Center)
                }
                error?.let { Text(it, color = Color(0xFFB3261E), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                invitation = WadehApi.createChannelInvitation(token, code)
                            } catch (exception: Exception) {
                                error = exception.message ?: "تعذر إنشاء رمز الدعوة."
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = token.isNotBlank() && !busy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Blue)
                ) {
                    Text(if (busy) "جارٍ إنشاء الدعوة..." else if (invitation.isBlank()) "إنشاء رمز دعوة" else "إنشاء رمز جديد")
                }
            }
        }
    }
}

@Composable
private fun MembersScreen(token: String, code: String, channel: String, onBack: () -> Unit) {
    var result by remember(code) { mutableStateOf<WadehChannelMembers?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var busyPublicId by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun refreshMembers() {
        loading = true
        try {
            result = WadehApi.channelMembers(token, code)
            error = null
        } catch (exception: Exception) {
            error = exception.message ?: "تعذر تحميل أعضاء القناة."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(token, code) {
        if (token.isBlank()) {
            error = "سجّل الدخول لعرض أعضاء القناة."
            loading = false
        } else {
            refreshMembers()
        }
    }

    ScreenShell("أعضاء القناة", onBack) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(channel, color = Mint, fontWeight = FontWeight.Bold)
                Text("القناة $code", color = Muted, fontSize = 11.sp)
            }
            IconButton(onClick = { scope.launch { refreshMembers() } }, enabled = !loading) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث الأعضاء", tint = Mint)
            }
        }
        Text(
            when (result?.myRole) {
                "owner" -> "أنت مالك القناة: يمكنك تعيين المشرفين وإزالة الأعضاء."
                "moderator" -> "أنت مشرف: يمكنك إزالة الأعضاء العاديين."
                else -> "قائمة أعضاء القناة وصلاحياتهم."
            },
            color = Muted,
            fontSize = 11.sp,
            modifier = Modifier.padding(bottom = 10.dp)
        )
        if (loading && result == null) {
            CircularProgressIndicator(color = Mint, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
        error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp)) }
        result?.let { data ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("عدد الأعضاء: ${data.members.size}", color = Color.White, fontWeight = FontWeight.Bold)
                Text("متصلون صوتياً: ${data.onlineCount}", color = Mint, fontWeight = FontWeight.Bold)
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(data.members, key = { it.publicId }) { member ->
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Panel),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (member.role == "owner") Icons.Default.VerifiedUser else if (member.role == "moderator") Icons.Default.Security else Icons.Default.Person,
                                    contentDescription = null,
                                    tint = Mint
                                )
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(member.displayName, color = Color.White, fontWeight = FontWeight.Bold)
                                    Text("#${member.publicId}", color = Muted, fontSize = 11.sp)
                                }
                                Text(
                                    when (member.role) {
                                        "owner" -> "المالك"
                                        "moderator" -> "مشرف"
                                        else -> "عضو"
                                    },
                                    color = if (member.role == "member") Muted else Mint,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (data.myRole == "owner" && member.role != "owner") {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            busyPublicId = member.publicId
                                            scope.launch {
                                                try {
                                                    WadehApi.updateChannelMemberRole(token, code, member.publicId, if (member.role == "moderator") "member" else "moderator")
                                                    refreshMembers()
                                                } catch (exception: Exception) {
                                                    error = exception.message ?: "تعذر تحديث صلاحية العضو."
                                                } finally {
                                                    busyPublicId = ""
                                                }
                                            }
                                        },
                                        enabled = busyPublicId.isBlank(),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (member.role == "moderator") "إلغاء الإشراف" else "تعيين مشرف")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            busyPublicId = member.publicId
                                            scope.launch {
                                                try {
                                                    WadehApi.removeChannelMember(token, code, member.publicId)
                                                    refreshMembers()
                                                } catch (exception: Exception) {
                                                    error = exception.message ?: "تعذر إزالة العضو."
                                                } finally {
                                                    busyPublicId = ""
                                                }
                                            }
                                        },
                                        enabled = busyPublicId.isBlank(),
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFB4AB))
                                    ) { Text("إزالة العضو") }
                                }
                            } else if (data.myRole == "moderator" && member.role == "member") {
                                OutlinedButton(
                                    onClick = {
                                        busyPublicId = member.publicId
                                        scope.launch {
                                            try {
                                                WadehApi.removeChannelMember(token, code, member.publicId)
                                                refreshMembers()
                                            } catch (exception: Exception) {
                                                error = exception.message ?: "تعذر إزالة العضو."
                                            } finally {
                                                busyPublicId = ""
                                            }
                                        }
                                    },
                                    enabled = busyPublicId.isBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFB4AB))
                                ) { Text("إزالة العضو") }
                            }
                        }
                    }
                }
            }
        }
        if (result?.members?.isEmpty() == true) {
            Text("لا يوجد أعضاء في هذه القناة حالياً.", color = Muted)
        }
    }
}

@Composable
private fun ProfileScreen(
    name: String,
    publicId: String,
    accountRole: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onSettings: () -> Unit,
    onLogin: () -> Unit,
    onAdmin: () -> Unit,
    onChangePassword: () -> Unit,
    onRecoverySetup: () -> Unit,
    signedIn: Boolean,
    onLogout: () -> Unit,
    onActivity: () -> Unit,
    onNotifications: () -> Unit
) {
    ScreenShell("حسابي", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.AccountCircle, null, tint = Blue, modifier = Modifier.size(86.dp))
                Text(name, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Black)
                if (signedIn && publicId.isNotBlank()) Text("معرّف الحساب: $publicId", color = Blue, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(if (signedIn) "الحساب متصل بالخادم" else "لم يتم تسجيل الدخول", color = Color(0xFF667078), fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                OutlinedButton(onClick = onLogin, Modifier.fillMaxWidth()) { Text(if (signedIn) "إعادة تسجيل الدخول" else "تسجيل الدخول أو إنشاء حساب") }
                if (signedIn) OutlinedButton(onClick = onLogout, Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }
                Button(onClick = onEdit, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Blue)) { Icon(Icons.Default.Edit, null); Spacer(Modifier.width(8.dp)); Text("تعديل الملف الشخصي") }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (signedIn) {
            ActionRow("تغيير كلمة المرور", "تعيين كلمة مرور رقمية من 4 إلى 10 أرقام", Icons.Default.Lock, onChangePassword)
            ActionRow("سؤال استعادة الحساب", "إعداد أو تحديث السؤال والإجابة السرية", Icons.Default.Security, onRecoverySetup)
            if (accountRole == "root_admin" || accountRole == "supervisor") {
                ActionRow("لوحة الإدارة", if (accountRole == "root_admin") "إدارة الحسابات وتفويض المشرف" else "إدارة الحسابات عند تفعيل التفويض", Icons.Default.AdminPanelSettings, onAdmin)
            }
        }
        ActionRow("الإعدادات", "الصوت والإشعارات والمظهر", Icons.Default.Settings, onSettings)
        ActionRow("سجل النشاط", "النداءات والقنوات السابقة", Icons.Default.History, onActivity)
        ActionRow("الإشعارات", "تنبيهات الدعوات والقنوات", Icons.Default.Notifications, onNotifications)
    }
}

@Composable
private fun ChangePasswordScreen(
    busy: Boolean,
    error: String?,
    onBack: () -> Unit,
    onSubmit: (String, String) -> Unit
) {
    var oldPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    ScreenShell("تغيير كلمة المرور", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(oldPassword, { oldPassword = it.take(128) }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور الحالية") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(newPassword, { if (it.all(Char::isDigit) && it.length <= 10) newPassword = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور الجديدة (4–10 أرقام)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(confirmation, { if (it.all(Char::isDigit) && it.length <= 10) confirmation = it }, Modifier.fillMaxWidth(), label = { Text("تأكيد كلمة المرور الجديدة") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (!error.isNullOrBlank()) Text(error, color = Red, fontSize = 12.sp)
                Button(onClick = { onSubmit(oldPassword, newPassword) }, Modifier.fillMaxWidth(), enabled = !busy && oldPassword.isNotBlank() && newPassword.length in 4..10 && newPassword == confirmation) {
                    Text(if (busy) "جارٍ الحفظ..." else "حفظ كلمة المرور")
                }
            }
        }
    }
}

@Composable
private fun RecoverySetupScreen(
    questions: List<WadehSecurityQuestion>,
    busy: Boolean,
    error: String?,
    onBack: () -> Unit,
    onSubmit: (String, String) -> Unit
) {
    var selectedQuestion by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    ScreenShell("إعداد سؤال الاستعادة", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("اختر سؤالاً سرياً وحدد إجابة لا يعرفها غيرك.", color = Ink, fontWeight = FontWeight.Bold)
                if (questions.isEmpty()) {
                    Text("لم تُضبط قائمة الأسئلة على الخادم بعد.", color = Red, fontSize = 12.sp)
                } else {
                    questions.forEach { question ->
                        Row(Modifier.fillMaxWidth().clickable { selectedQuestion = question.id }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = selectedQuestion == question.id, onClick = { selectedQuestion = question.id })
                            Text(question.label, color = Ink, fontSize = 12.sp)
                        }
                    }
                }
                OutlinedTextField(answer, { answer = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("الإجابة السرية") }, singleLine = true)
                if (!error.isNullOrBlank()) Text(error, color = Red, fontSize = 12.sp)
                Button(onClick = { onSubmit(selectedQuestion, answer) }, Modifier.fillMaxWidth(), enabled = !busy && selectedQuestion.isNotBlank() && answer.trim().length >= 2) {
                    Text(if (busy) "جارٍ الحفظ..." else "حفظ بيانات الاستعادة")
                }
            }
        }
    }
}

@Composable
private fun AdminScreen(token: String, role: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<WadehAdminUser>>(emptyList()) }
    var adminChannels by remember { mutableStateOf<List<WadehAdminChannel>>(emptyList()) }
    var newChannelCode by remember { mutableStateOf("") }
    var newChannelName by remember { mutableStateOf("") }
    var newChannelKind by remember { mutableStateOf("general") }
    var creatingChannel by remember { mutableStateOf(false) }
    var auditEntries by remember { mutableStateOf<List<WadehAuditEntry>>(emptyList()) }
    var delegationEnabled by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var busyId by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(token) {
        loading = true
        try {
            if (role == "root_admin") delegationEnabled = WadehApi.adminDelegationEnabled(token)
            users = WadehApi.adminUsers(token)
            adminChannels = WadehApi.adminChannels(token)
            auditEntries = WadehApi.adminAudit(token)
            error = null
        } catch (exception: Exception) {
            error = exception.message ?: "تعذر تحميل بيانات الإدارة."
        } finally {
            loading = false
        }
    }
    ScreenShell("لوحة الإدارة", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 18.dp)) {
            Spacer(Modifier.height(10.dp))
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel2), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(if (role == "root_admin") "المدير الرئيسي • 000" else "المشرف • 999", color = Color.White, fontWeight = FontWeight.Black, fontSize = 17.sp)
                    if (role == "root_admin") {
                        Text("تفويض صلاحيات الإدارة التشغيلية للمشرف", color = Muted, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (delegationEnabled) "المشرف مفوّض حالياً" else "التفويض متوقف", color = Color.White, modifier = Modifier.weight(1f))
                            Switch(checked = delegationEnabled, onCheckedChange = { enabled ->
                                scope.launch {
                                    try {
                                        WadehApi.setAdminDelegation(token, enabled)
                                        delegationEnabled = enabled
                                        error = null
                                    } catch (exception: Exception) {
                                        error = exception.message ?: "تعذر تغيير التفويض."
                                    }
                                }
                            })
                        }
                    } else {
                        Text("صلاحيات الإدارة متاحة لك فقط أثناء تفويض المدير الرئيسي.", color = Muted, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("إدارة حسابات المستخدمين", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            if (!error.isNullOrBlank()) Text(error!!, color = Color(0xFFFFC857), fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
            users.filter { it.accountRole == "user" }.forEach { user ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${user.displayName} • ${user.publicId}", color = Color.White, fontWeight = FontWeight.Bold)
                            Text(if (user.isActive) "الحساب نشط" else "الحساب موقوف", color = Muted, fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                busyId = user.publicId
                                scope.launch {
                                    try {
                                        WadehApi.updateAdminUser(token, user.publicId, !user.isActive)
                                        users = users.map { if (it.publicId == user.publicId) it.copy(isActive = !user.isActive) else it }
                                        error = null
                                    } catch (exception: Exception) {
                                        error = exception.message ?: "تعذر تحديث الحساب."
                                    } finally {
                                        busyId = ""
                                    }
                                }
                            },
                            enabled = busyId != user.publicId
                        ) { Text(if (user.isActive) "إيقاف" else "تفعيل") }
                    }
                }
            }
            if (!loading && users.none { it.accountRole == "user" }) {
                Text("لا توجد حسابات مستخدمين حتى الآن.", color = Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(18.dp))
            Text("إدارة القنوات", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            OutlinedTextField(
                value = newChannelCode,
                onValueChange = { value -> if (value.length <= 3 && value.all(Char::isDigit)) newChannelCode = value },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("رقم القناة (3 أرقام)") },
                singleLine = true
            )
            OutlinedTextField(
                value = newChannelName,
                onValueChange = { newChannelName = it.take(60) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("اسم القناة") },
                singleLine = true
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = newChannelKind == "general", onClick = { newChannelKind = "general" }, label = { Text("عامة") })
                FilterChip(selected = newChannelKind == "humanitarian", onClick = { newChannelKind = "humanitarian" }, label = { Text("إنسانية") })
            }
            Button(
                onClick = {
                    creatingChannel = true
                    scope.launch {
                        try {
                            WadehApi.createAdminChannel(token, newChannelCode, newChannelName, newChannelKind, "public")
                            adminChannels = WadehApi.adminChannels(token)
                            newChannelCode = ""
                            newChannelName = ""
                            error = null
                        } catch (exception: Exception) {
                            error = exception.message ?: "تعذر إنشاء القناة."
                        } finally {
                            creatingChannel = false
                        }
                    }
                },
                enabled = !creatingChannel && newChannelCode.length == 3 && newChannelName.trim().length >= 2,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (creatingChannel) "جارٍ إنشاء القناة..." else "إنشاء قناة عامة") }
            if (adminChannels.isEmpty() && !loading) {
                Text("لا توجد قنوات مسجلة.", color = Muted, fontSize = 12.sp)
            }
            adminChannels.forEach { channel ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("\${channel.name} • \${channel.code}", color = Color.White, fontWeight = FontWeight.Bold)
                            Text(if (channel.kind == "humanitarian") "قناة إنسانية" else "قناة عامة", color = Muted, fontSize = 11.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (channel.isActive) "نشطة" else "موقوفة", color = Muted, fontSize = 10.sp)
                            Switch(
                                checked = channel.isActive,
                                onCheckedChange = { active ->
                                    scope.launch {
                                        try {
                                            WadehApi.updateAdminChannel(token, channel.id, active = active)
                                            adminChannels = adminChannels.map { if (it.id == channel.id) it.copy(isActive = active) else it }
                                            error = null
                                        } catch (exception: Exception) {
                                            error = exception.message ?: "تعذر تحديث حالة القناة."
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("سجل التدقيق الإداري", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("آخر العمليات الإدارية المسجلة على الخادم", color = Muted, fontSize = 11.sp)
            if (auditEntries.isEmpty() && !loading) {
                Text("لا توجد عمليات مسجلة بعد.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
            }
            auditEntries.forEach { entry ->
                val actionLabel = when (entry.action) {
                    "user_account_updated" -> "تعديل حساب مستخدم"
                    "supervisor_delegation_enabled" -> "منح صلاحيات المشرف"
                    "supervisor_delegation_revoked" -> "سحب صلاحيات المشرف"
                    "channel_created" -> "إنشاء قناة"
                    "channel_updated" -> "تعديل قناة"
                    else -> entry.action
                }
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(actionLabel, color = Color.White, fontWeight = FontWeight.Bold)
                        Text("المنفذ: ${entry.actorName} • ${entry.actorPublicId}", color = Muted, fontSize = 11.sp)
                        if (entry.targetPublicId.isNotBlank()) Text("المستهدف: ${entry.targetPublicId}", color = Muted, fontSize = 11.sp)
                        Text(entry.createdAt, color = Muted, fontSize = 10.sp)
                    }
                }
            }
        }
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
private fun SettingsScreen(notifications: Boolean, speaker: Boolean, onBack: () -> Unit, onNotifications: (Boolean) -> Unit, onSpeaker: (Boolean) -> Unit, onAudio: () -> Unit, onHelp: () -> Unit, onAbout: () -> Unit) {
    ScreenShell("الإعدادات", onBack) {
        Spacer(Modifier.height(12.dp))
        SettingInfoRow("المظهر", "الواجهة الزرقاء الليلية المعتمدة", Icons.Default.DarkMode)
        SettingSwitch("الإشعارات", "تفضيل التنبيهات — يتطلب تفعيل خدمة الإشعارات", Icons.Default.Notifications, notifications, onNotifications)
        SettingSwitch("مكبر الصوت", "تفضيل تشغيل الصوت عبر مكبر الجهاز", Icons.Default.VolumeUp, speaker, onSpeaker)
        ActionRow("الصوت والنداء", "إعدادات الميكروفون ومكبر الصوت", Icons.Default.GraphicEq, onAudio)
        SettingInfoRow("اللغة", "العربية — اللغة المتاحة حالياً", Icons.Default.Language)
        ActionRow("المساعدة والدعم", "تعرف على طريقة استخدام واضح", Icons.Default.Help, onHelp)
        ActionRow("حول التطبيق", "معلومات عن واضح والإصدار", Icons.Default.Info, onAbout)
        Spacer(Modifier.height(10.dp))
        Text("واضح • تواصل أسرع واستجابة أوضح", color = Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun AudioSettingsScreen(speaker: Boolean, onBack: () -> Unit, onSpeaker: (Boolean) -> Unit) {
    ScreenShell("الصوت والنداء", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel2), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, Color(0xFF2E9FEA))) {
            Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                WadehRadioMark(Modifier.size(82.dp))
                Spacer(Modifier.height(8.dp))
                Text("إعدادات الاتصال الصوتي", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
                Text("يمكنك الاستماع إلى القناة بعد الاتصال، وفتح الميكروفون عند الضغط على زر النداء.", color = Color(0xFFD5E9FF), fontSize = 12.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CloudOff, null, tint = Color(0xFFFFD166))
                    Spacer(Modifier.width(7.dp))
                    Text("خدمة الصوت مهيأة — بانتظار مفاتيح Agora على الخادم", color = Color(0xFFFFD166), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        SettingSwitch("مكبر الصوت", "تفضيل إخراج الصوت عبر مكبر الجهاز", Icons.Default.VolumeUp, speaker, onSpeaker)
        SettingInfoRow("الميكروفون", "يتطلب السماح باستخدام الميكروفون", Icons.Default.Mic)
        SettingInfoRow("اختبار الاتصال", "يبدأ اختبار الاتصال عند الانضمام إلى قناة", Icons.Default.GraphicEq)
        Text("لن نعرض مؤشرات إشارة أو جودة صوت وهمية؛ ستظهر القيم الحقيقية بعد تفعيل الخدمة واختبارها.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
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
        listOf("اختر قناة عامة أو إنسانية للانضمام إليها.", "القنوات الخاصة لا يدخلها أحد إلا بدعوة من مالكها أو المشرف.", "اضغط زر النداء للتحدث، ثم أنهِ النداء عند الانتهاء.", "ستظهر حالة الاتصال وعدد المتواجدين الحقيقيين عند ربط الخادم.").forEachIndexed { i, item ->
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
private fun AccountScreen(
    register: Boolean,
    busy: Boolean,
    error: String?,
    questions: List<WadehSecurityQuestion>,
    questionsError: String?,
    onBack: () -> Unit,
    onSwitch: () -> Unit,
    onRecover: () -> Unit,
    onSubmit: (String, String, String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var publicId by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var selectedQuestion by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    ScreenShell(if (register) "إنشاء حساب" else "تسجيل الدخول", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(if (register) "مرحباً بك في واضح" else "العودة إلى واضح", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Black)
                if (register) {
                    OutlinedTextField(publicId, { value -> if (value.all(Char::isDigit) && value.length <= 3) publicId = value }, Modifier.fillMaxWidth(), label = { Text("اختر معرّفك (من 001 إلى 998)") }, singleLine = true)
                    OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("الاسم الظاهر") }, singleLine = true)
                } else {
                    OutlinedTextField(publicId, { value -> if (value.all(Char::isDigit) && value.length <= 3) publicId = value }, Modifier.fillMaxWidth(), label = { Text("معرّف الحساب (3 أرقام)") }, singleLine = true)
                }
                OutlinedTextField(password, { value -> if (register) { if (value.all(Char::isDigit) && value.length <= 10) password = value } else if (value.length <= 128) password = value }, Modifier.fillMaxWidth(), label = { Text(if (register) "كلمة المرور الرقمية" else "كلمة المرور") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (register) {
                    Text("اختر معرّفاً من ثلاثة أرقام بنفسك. إذا كان مستخدماً، سيطلب منك التطبيق اختيار معرّف آخر. ثم اختر سؤالاً سرياً لاستعادة الحساب.", color = Color(0xFF68757A), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                    if (questions.isEmpty()) {
                        Text(questionsError ?: "لم تُضبط أسئلة الاستعادة على الخادم بعد.", color = Color(0xFFB3261E), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                    } else {
                        questions.forEach { question ->
                            Row(Modifier.fillMaxWidth().clickable { selectedQuestion = question.id }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selectedQuestion == question.id, onClick = { selectedQuestion = question.id })
                                Text(question.label, color = Ink, fontSize = 12.sp)
                            }
                        }
                    }
                    OutlinedTextField(answer, { answer = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("الإجابة السرية") }, singleLine = true)
                } else {
                    Text("أدخل المعرّف الذي حصلت عليه عند إنشاء الحساب.", color = Color(0xFF68757A), fontSize = 11.sp)
                    TextButton(onClick = onRecover, Modifier.align(Alignment.End)) { Text("نسيت كلمة المرور؟") }
                }
                if (!error.isNullOrBlank()) Text(error, color = Color(0xFFB3261E), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                Button(
                    onClick = { onSubmit(name, publicId, password, selectedQuestion, answer) },
                    Modifier.fillMaxWidth(),
                    enabled = !busy && (if (register) publicId.length == 3 && (publicId.toIntOrNull()?.let { it in 1..998 } == true) && password.length in 4..10 && name.trim().length >= 2 && selectedQuestion.isNotBlank() && answer.trim().length >= 2 && questions.isNotEmpty() else publicId.length == 3 && password.isNotBlank())
                ) { Text(if (busy) "جارٍ الاتصال..." else if (register) "إنشاء الحساب" else "دخول") }
                TextButton(onClick = onSwitch, Modifier.align(Alignment.CenterHorizontally)) { Text(if (register) "لدي حساب بالفعل" else "إنشاء حساب جديد") }
            }
        }
    }
}

@Composable
private fun RecoverAccountScreen(
    busy: Boolean,
    error: String?,
    onBack: () -> Unit,
    onSubmit: (String, String, String) -> Unit
) {
    var publicId by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var recoveryQuestion by remember { mutableStateOf<WadehSecurityQuestion?>(null) }
    var questionError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(publicId) {
        recoveryQuestion = null
        questionError = null
        if (publicId.length == 3) {
            try {
                recoveryQuestion = WadehApi.recoveryQuestion(publicId)
            } catch (exception: Exception) {
                questionError = exception.message ?: "تعذر العثور على سؤال الاستعادة."
            }
        }
    }

    ScreenShell("استعادة الحساب", onBack) {
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("أدخل معرّفك والإجابة السرية", color = Ink, fontWeight = FontWeight.Bold)
                OutlinedTextField(publicId, { value -> if (value.all(Char::isDigit) && value.length <= 3) publicId = value }, Modifier.fillMaxWidth(), label = { Text("معرّف الحساب") }, singleLine = true)
                if (publicId.length == 3) {
                    recoveryQuestion?.let { question ->
                        Text("سؤال الاستعادة: " + question.label, color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                    }
                    questionError?.let { Text(it, color = Red, fontSize = 12.sp) }
                }
                OutlinedTextField(answer, { answer = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("الإجابة السرية") }, singleLine = true)
                OutlinedTextField(newPassword, { if (it.all(Char::isDigit) && it.length <= 10) newPassword = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور الجديدة") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (!error.isNullOrBlank()) Text(error, color = Red, fontSize = 12.sp)
                Button(onClick = { onSubmit(publicId, answer, newPassword) }, Modifier.fillMaxWidth(), enabled = !busy && recoveryQuestion != null && publicId.length == 3 && answer.trim().length >= 2 && newPassword.length in 4..10) {
                    Text(if (busy) "جارٍ التحقق..." else "تعيين كلمة المرور")
                }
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
private fun ManageChannelScreen(channel: String, onBack: () -> Unit, onMembers: () -> Unit, onInvite: () -> Unit) {
    ScreenShell("إدارة القناة", onBack) {
        Spacer(Modifier.height(10.dp))
        Text(channel, color = Mint, fontWeight = FontWeight.Bold)
        ActionRow("أعضاء القناة", "عرض الأعضاء وإدارة الأدوار وفق صلاحيتك", Icons.Default.Groups, onMembers)
        ActionRow("دعوة أعضاء", "إنشاء رمز دعوة للقنوات الخاصة", Icons.Default.VpnKey, onInvite)
        Text("تظهر عمليات الإدارة المتاحة حسب دورك في القناة؛ لا تظهر هنا أدوات غير مدعومة بعد.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun ConversationScreen(token: String, channelCode: String, channelName: String, onBack: () -> Unit) {
    var messages by remember(channelCode) { mutableStateOf<List<WadehMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(token, channelCode) {
        if (token.isBlank()) {
            error = "سجّل الدخول لعرض محادثات القنوات."
        } else {
            loading = true
            while (true) {
                try {
                    val latestId = messages.lastOrNull()?.id ?: 0L
                    val incoming = WadehApi.channelMessages(token, channelCode, latestId)
                    if (incoming.isNotEmpty()) messages = messages + incoming
                    error = null
                } catch (exception: Exception) {
                    error = exception.message ?: "تعذر تحميل رسائل القناة."
                } finally {
                    loading = false
                }
                delay(7000)
            }
        }
    }

    ScreenShell("المحادثة", onBack) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(channelName, color = Mint, fontWeight = FontWeight.Bold)
                Text("القناة $channelCode", color = Muted, fontSize = 11.sp)
            }
            Text("تحديث تلقائي", color = Muted, fontSize = 10.sp)
        }
        error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp)) }
        if (messages.isEmpty() && !loading && error == null) {
            EmptyState(Icons.Default.Chat, "لا توجد رسائل بعد", "ابدأ المحادثة برسالة قصيرة لأعضاء القناة.")
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 10.dp)
        ) {
            items(messages, key = { it.id }) { message ->
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(message.senderName, color = Mint, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            if (message.senderPublicId.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Text("#${message.senderPublicId}", color = Muted, fontSize = 10.sp)
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(message.body, color = Color.White, fontSize = 14.sp)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 2000) draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("اكتب رسالة لأعضاء القناة") },
                shape = RoundedCornerShape(14.dp),
                maxLines = 4
            )
            IconButton(
                enabled = token.isNotBlank() && draft.isNotBlank() && !sending,
                onClick = {
                    val textToSend = draft.trim()
                    if (textToSend.isNotEmpty()) {
                        sending = true
                        scope.launch {
                            try {
                                val sent = WadehApi.sendChannelMessage(token, channelCode, textToSend)
                                if (messages.none { it.id == sent.id }) messages = messages + sent
                                draft = ""
                                error = null
                            } catch (exception: Exception) {
                                error = exception.message ?: "تعذر إرسال الرسالة."
                            } finally {
                                sending = false
                            }
                        }
                    }
                }
            ) {
                Icon(Icons.Default.Send, contentDescription = "إرسال الرسالة", tint = if (draft.isNotBlank()) Mint else Muted)
            }
        }
    }
}

@Composable
private fun StatisticsScreen(token: String, onBack: () -> Unit) {
    var statistics by remember(token) { mutableStateOf<WadehStatistics?>(null) }
    var loading by remember(token) { mutableStateOf(true) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    LaunchedEffect(token, refreshKey) {
        if (token.isBlank()) {
            error = "سجّل الدخول لعرض الإحصائيات."
            loading = false
        } else {
            loading = true
            try {
                statistics = WadehApi.statistics(token)
                error = null
            } catch (exception: Exception) {
                error = exception.message ?: "تعذر تحميل الإحصائيات."
            } finally {
                loading = false
            }
        }
    }
    ScreenShell("الإحصائيات", onBack) {
        Spacer(Modifier.height(12.dp))
        if (loading) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        }
        if (!error.isNullOrBlank()) {
            Text(error!!, color = Color(0xFFFFB4AB), fontSize = 12.sp)
            OutlinedButton(onClick = { refreshKey++ }) { Text("إعادة المحاولة") }
        }
        statistics?.let { stats ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("الحسابات النشطة", stats.activeAccounts.toString(), Modifier.weight(1f))
                StatCard("القنوات النشطة", stats.activeChannels.toString(), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("الرسائل", stats.totalMessages.toString(), Modifier.weight(1f))
                StatCard("عضويات القنوات", stats.channelMemberships.toString(), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("المتصلون صوتياً الآن", stats.activeVoiceUsers.toString(), Modifier.weight(1f))
                StatCard("دقائق الاتصال المسجلة", stats.totalVoiceMinutes.toString(), Modifier.weight(1f))
            }
            Text("الإحصائيات من قاعدة البيانات. الحضور الصوتي يعتمد على نبضات اتصال دورية من التطبيق.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp))
            OutlinedButton(onClick = { refreshKey++ }, modifier = Modifier.fillMaxWidth()) { Text("تحديث الإحصائيات") }
        }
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
                Text("إصدار تجريبي 0.1.0", color = Color(0xFFB9DFFF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("إعداد وتصميم: طارق البحراني", color = Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("ملاحظة: الاتصال الصوتي مدمج برمجياً، ويتطلب تفعيل مفاتيح Agora على الخادم واختباره بين جهازين قبل اعتماده.", color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ActivityScreen(token: String, onBack: () -> Unit) {
    var entries by remember(token) { mutableStateOf<List<WadehActivityEntry>>(emptyList()) }
    var loading by remember(token) { mutableStateOf(true) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(token, refresh) {
        while (true) {
            if (entries.isEmpty()) loading = true
            try {
                entries = WadehApi.activity(token)
                error = null
            } catch (exception: Exception) {
                error = exception.message ?: "تعذر تحميل سجل النشاط."
            } finally {
                loading = false
            }
            delay(15000)
        }
    }
    ScreenShell("سجل النشاط", onBack) {
        Spacer(Modifier.height(10.dp))
        if (loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = Mint)
        error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp) }
        OutlinedButton(onClick = { refresh++ }, modifier = Modifier.fillMaxWidth()) { Text("تحديث السجل") }
        if (!loading && entries.isEmpty() && error == null) {
            EmptyState(Icons.Default.History, "لا يوجد نشاط بعد", "ستظهر هنا جلسات الاتصال والنداءات والرسائل المسجلة.")
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(entries, key = { it.id }) { entry ->
                val label = when (entry.eventType) {
                    "voice_joined" -> "انضمام إلى الاتصال الصوتي"
                    "voice_left" -> "مغادرة الاتصال الصوتي"
                    "push_to_talk_started" -> "بدء النداء"
                    "push_to_talk_stopped" -> "إنهاء النداء"
                    "channel_joined" -> "انضمام إلى قناة"
                    "channel_left" -> "مغادرة قناة"
                    "channel_member_role_changed" -> "تحديث صلاحية عضو"
                    "channel_member_removed" -> "إزالة عضو من قناة"
                    "message_sent" -> "إرسال رسالة"
                    else -> entry.eventType
                }
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(13.dp)) {
                    Column(Modifier.padding(13.dp)) {
                        Text(label, color = Color.White, fontWeight = FontWeight.Bold)
                        if (entry.channelName.isNotBlank() || entry.channelCode.isNotBlank()) Text("\${entry.channelName} • \${entry.channelCode}", color = Mint, fontSize = 11.sp)
                        Text(entry.createdAt, color = Muted, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationsScreen(token: String, onBack: () -> Unit) {
    var entries by remember(token) { mutableStateOf<List<WadehNotification>>(emptyList()) }
    var loading by remember(token) { mutableStateOf(true) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    var refresh by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(token, refresh) {
        while (true) {
            if (entries.isEmpty()) loading = true
            try {
                entries = WadehApi.notifications(token)
                error = null
            } catch (exception: Exception) {
                error = exception.message ?: "تعذر تحميل الإشعارات."
            } finally {
                loading = false
            }
            delay(15000)
        }
    }
    ScreenShell("الإشعارات", onBack) {
        Spacer(Modifier.height(10.dp))
        if (loading) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = Mint)
        error?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp) }
        OutlinedButton(onClick = { refresh++ }, modifier = Modifier.fillMaxWidth()) { Text("تحديث الإشعارات") }
        if (!loading && entries.isEmpty() && error == null) {
            EmptyState(Icons.Default.NotificationsNone, "لا توجد إشعارات", "ستظهر هنا تنبيهات الرسائل الجديدة في قنواتك.")
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(entries, key = { it.id }) { entry ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (entry.isRead) Panel else Panel2), shape = RoundedCornerShape(13.dp)) {
                    Column(Modifier.padding(13.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.title, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (!entry.isRead) Text("جديد", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(entry.body, color = Color(0xFFD5E9FF), fontSize = 12.sp)
                        Text(entry.createdAt, color = Muted, fontSize = 10.sp)
                        if (!entry.isRead) TextButton(onClick = {
                            scope.launch {
                                try {
                                    WadehApi.markNotificationRead(token, entry.id)
                                    entries = entries.map { if (it.id == entry.id) it.copy(isRead = true) else it }
                                } catch (exception: Exception) {
                                    error = exception.message ?: "تعذر تحديث الإشعار."
                                }
                            }
                        }) { Text("تحديد كمقروء") }
                    }
                }
            }
        }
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
