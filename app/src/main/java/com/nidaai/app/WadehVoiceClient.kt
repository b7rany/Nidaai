package com.nidaai.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import io.agora.rtc2.ChannelMediaOptions
import io.agora.rtc2.Constants
import io.agora.rtc2.IRtcEngineEventHandler
import io.agora.rtc2.RtcEngine
import io.agora.rtc2.RtcEngineConfig

/**
 * Voice-only Agora client. The App Certificate never leaves the backend.
 * The local microphone starts disabled while idle and is enabled only during a held PTT press.
 */
class WadehVoiceClient(
    context: Context,
    private val onState: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var engine: RtcEngine? = null
    private var joined = false
    private var localUid = 0
    private var microphoneActive = false
    @Volatile private var speakerEnabled = true
    // Keep a remote caller visible through brief volume-indication gaps, then clear it.
    private var lastRemoteSpeakerUid = 0
    private val clearRemoteSpeaker = Runnable {
        if (lastRemoteSpeakerUid != 0) {
            lastRemoteSpeakerUid = 0
            report("active_speaker:0")
        }
    }

    private fun applySpeakerRoute() {
        // Keep Android in communication mode and explicitly select the physical output.
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        engine?.setEnableSpeakerphone(speakerEnabled)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val wantedType = if (speakerEnabled) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            } else {
                AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            }
            val target = audioManager.availableCommunicationDevices
                .firstOrNull { it.type == wantedType }
            if (target != null) {
                audioManager.setCommunicationDevice(target)
            } else {
                // Fallback for devices whose communication-device list is incomplete.
                audioManager.clearCommunicationDevice()
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = speakerEnabled
            }
        } else {
            @Suppress("DEPRECATION")
            run { audioManager.isSpeakerphoneOn = speakerEnabled }
        }
        engine?.setEnableSpeakerphone(speakerEnabled)
    }

    /**
     * Release Android's communication-device ownership while remaining in the
     * Agora channel. This lets other apps use the microphone between PTT turns.
     */
    private fun releaseCommunicationRoute() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
        }
        @Suppress("DEPRECATION")
        runCatching { audioManager.isSpeakerphoneOn = false }
        runCatching { audioManager.mode = AudioManager.MODE_NORMAL }
    }

    private fun report(value: String) {
        mainHandler.post { onState(value) }
    }

    private val eventHandler = object : IRtcEngineEventHandler() {
        override fun onJoinChannelSuccess(channel: String?, uid: Int, elapsed: Int) {
            joined = true
            // Keep the channel speaker route active while idle; local capture stays disabled.
            microphoneActive = false
            applySpeakerRoute()
            report("connected")
        }

        override fun onUserJoined(uid: Int, elapsed: Int) {
            report("participant_joined")
        }

        override fun onUserOffline(uid: Int, reason: Int) {
            report("participant_left")
            if (uid == lastRemoteSpeakerUid) {
                mainHandler.removeCallbacks(clearRemoteSpeaker)
                mainHandler.postDelayed(clearRemoteSpeaker, 1000)
            }
        }

        override fun onNetworkQuality(uid: Int, txQuality: Int, rxQuality: Int) {
            if (uid == localUid) report("network_quality:$txQuality:$rxQuality")
        }

        override fun onAudioVolumeIndication(speakers: Array<AudioVolumeInfo>?, totalVolume: Int) {
            val localVolume = speakers
                ?.firstOrNull { it.uid == 0 || it.uid == localUid }
                ?.volume ?: 0
            report("audio_level:$localVolume")

            // This screen is also used by listeners: only remote Agora UIDs may identify
            // the caller. UID 0 is Agora's local-user marker, never a remote account.
            val remoteSpeaker = speakers
                ?.asSequence()
                ?.filter { it.uid > 0 && it.uid != localUid && it.volume >= 6 }
                ?.maxByOrNull { it.volume }

            if (remoteSpeaker != null) {
                mainHandler.removeCallbacks(clearRemoteSpeaker)
                if (lastRemoteSpeakerUid != remoteSpeaker.uid) {
                    lastRemoteSpeakerUid = remoteSpeaker.uid
                    report("active_speaker:${remoteSpeaker.uid}")
                }
            } else if (lastRemoteSpeakerUid != 0) {
                // Do not flicker the caller ID during short gaps in Agora's volume frames.
                mainHandler.removeCallbacks(clearRemoteSpeaker)
                mainHandler.postDelayed(clearRemoteSpeaker, 1000)
            }
        }

        override fun onConnectionLost() {
            report("connection_lost")
        }

        override fun onTokenPrivilegeWillExpire(token: String?) {
            report("token_will_expire")
        }

        override fun onRequestToken() {
            report("token_expired")
        }

        override fun onConnectionStateChanged(state: Int, reason: Int) {
            if (state == Constants.CONNECTION_STATE_CONNECTED) {
                // Restore loudspeaker playback after reconnect, without enabling local capture.
                applySpeakerRoute()
                report("connected")
            } else if (state == Constants.CONNECTION_STATE_DISCONNECTED) {
                report("disconnected")
            } else if (state == Constants.CONNECTION_STATE_RECONNECTING) {
                report("reconnecting")
            }
        }

        override fun onError(err: Int) {
            report("error:$err")
        }
    }

    @Synchronized
    fun join(credentials: WadehRtcCredentials, speakerEnabled: Boolean): Int {
        if (credentials.appId.isBlank() || credentials.token.isBlank() ||
            credentials.channelName.isBlank() || credentials.uid <= 0
        ) return -1

        mainHandler.removeCallbacks(clearRemoteSpeaker)
        lastRemoteSpeakerUid = 0
        localUid = credentials.uid
        this.speakerEnabled = speakerEnabled
        val rtc = engine ?: run {
            val config = RtcEngineConfig().apply {
                mContext = appContext
                mAppId = credentials.appId
                mEventHandler = eventHandler
            }
            RtcEngine.create(config).also { engine = it }
        }

        rtc.setChannelProfile(Constants.CHANNEL_PROFILE_COMMUNICATION)
        rtc.enableAudio()
        rtc.enableAudioVolumeIndication(100, 3, true)
        // Do not reserve Android's communication route while joining muted.
        microphoneActive = false
        applySpeakerRoute()
        // Lift the remote playback gain above the default while keeping capture gain conservative.
        rtc.adjustPlaybackSignalVolume(200)
        rtc.adjustRecordingSignalVolume(150)
        rtc.muteLocalAudioStream(true)
        // Keep remote playback connected, but stop local capture until PTT is pressed.
        rtc.enableLocalAudio(false)

        val options = ChannelMediaOptions().apply {
            channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION
            clientRoleType = Constants.CLIENT_ROLE_BROADCASTER
            publishMicrophoneTrack = true
            autoSubscribeAudio = true
            autoSubscribeVideo = false
        }
        return rtc.joinChannel(credentials.token, credentials.channelName, credentials.uid, options)
    }

    @Synchronized
    fun renewToken(token: String): Int {
        if (token.isBlank()) return -1
        return engine?.renewToken(token) ?: -1
    }

    @Synchronized
    fun setMicrophoneEnabled(enabled: Boolean): Int {
        val rtc = engine ?: return -1
        if (!joined) return -1
        if (enabled) {
            // Acquire the route and start local capture only while the PTT button is held.
            applySpeakerRoute()
            val captureResult = rtc.enableLocalAudio(true)
            if (captureResult != 0) {
                microphoneActive = false
                releaseCommunicationRoute()
                return captureResult
            }
            val result = rtc.muteLocalAudioStream(false)
            if (result == 0) {
                microphoneActive = true
            } else {
                microphoneActive = false
                rtc.enableLocalAudio(false)
                releaseCommunicationRoute()
            }
            return result
        }

        // Stop publishing and stop local capture before releasing the Android audio route.
        val muteResult = rtc.muteLocalAudioStream(true)
        val captureResult = rtc.enableLocalAudio(false)
        microphoneActive = false
        // Keep Agora's remote playback on the external loudspeaker while idle.
        applySpeakerRoute()
        return if (muteResult != 0) muteResult else captureResult
    }

    @Synchronized
    fun setSpeakerEnabled(enabled: Boolean): Int {
        speakerEnabled = enabled
        applySpeakerRoute()
        return 0
    }

    @Synchronized
    fun setPlaybackVolume(percent: Int): Int {
        val volume = (percent.coerceIn(0, 100) * 4).coerceIn(0, 400)
        return engine?.adjustPlaybackSignalVolume(volume) ?: -1
    }

    @Synchronized
    fun setMicrophoneSensitivity(percent: Int): Int {
        val volume = (percent.coerceIn(0, 100) * 4).coerceIn(0, 400)
        return engine?.adjustRecordingSignalVolume(volume) ?: -1
    }

    @Synchronized
    fun setDataSaver(enabled: Boolean): Int {
        val profile = if (enabled) 6 /* Agora AUDIO_PROFILE_IOT */ else Constants.AUDIO_PROFILE_DEFAULT
        return engine?.setAudioProfile(profile) ?: -1
    }

    @Synchronized
    fun leave() {
        mainHandler.removeCallbacks(clearRemoteSpeaker)
        lastRemoteSpeakerUid = 0
        val rtc = engine
        joined = false
        microphoneActive = false
        try {
            rtc?.muteLocalAudioStream(true)
            rtc?.enableLocalAudio(false)
            rtc?.leaveChannel()
        } finally {
            // Always release Android audio routing, even when Agora is already gone.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { audioManager.clearCommunicationDevice() }
            }
            @Suppress("DEPRECATION")
            runCatching { audioManager.isSpeakerphoneOn = false }
            runCatching { audioManager.mode = AudioManager.MODE_NORMAL }
            if (rtc != null) {
                runCatching { RtcEngine.destroy() }
            }
            engine = null
            report("disconnected")
        }
    }
}
