package com.p2pcall.p2p

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/**
 * Owns the Android audio session for a call: communication mode, speaker routing and audio focus.
 * Focus loss (phone call, alarm, another app) is reported through [onInterruption].
 */
@Suppress("DEPRECATION")
class AudioRouter(
    context: Context,
    private val onInterruption: (active: Boolean, reason: String) -> Unit
) {
    private val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var prevMode = AudioManager.MODE_NORMAL
    private var prevSpeaker = false
    private var focusRequest: AudioFocusRequest? = null
    private var started = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> onInterruption(true, "focus-loss")
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onInterruption(true, "focus-loss-transient")
            AudioManager.AUDIOFOCUS_GAIN -> onInterruption(false, "focus-gain")
            else -> Unit // ducking is not an interruption for a voice call
        }
    }

    fun start() {
        if (started) return
        started = true
        prevMode = am.mode
        prevSpeaker = am.isSpeakerphoneOn
        requestFocus()
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        am.isSpeakerphoneOn = true
    }

    /** Returns true when focus is held. Safe to call repeatedly (e.g. when returning to foreground). */
    fun requestFocus(): Boolean {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { focusRequest = it }
            am.requestAudioFocus(req)
        } else {
            am.requestAudioFocus(focusListener, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN)
        }
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun setSpeaker(on: Boolean) {
        am.isSpeakerphoneOn = on
    }

    fun stop() {
        if (!started) return
        started = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            am.abandonAudioFocus(focusListener)
        }
        am.isSpeakerphoneOn = prevSpeaker
        am.mode = prevMode
    }
}
