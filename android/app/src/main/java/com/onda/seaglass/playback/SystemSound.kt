package com.onda.seaglass.playback

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.HapticGenerator
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.onda.seaglass.data.Prefs

/**
 * The phone's own effects on Seaglass's players: "Effetti audio del telefono" (the equalizer or the sound
 * app the phone's maker put in, Dolby Atmos and the like) and "Vibrazione a tempo" (Android's
 * HapticGenerator, which makes the phone vibrate with the music). Both work on a player's audio session,
 * and are off until the user turns them on. Main thread only.
 */
object SystemSound {
    /** Whether this phone can turn music into vibration. */
    val hapticsAvailable: Boolean by lazy {
        Build.VERSION.SDK_INT >= 31 && runCatching { HapticGenerator.isAvailable() }.getOrDefault(false)
    }

    /** The players' audio sessions that are open now. */
    private val sessions = LinkedHashSet<Int>()
    private val announced = HashSet<Int>()
    private val haptics = HashMap<Int, HapticGenerator>()

    /** How the players say what they play; for the vibration Android wants to be told that it's wanted. */
    @OptIn(UnstableApi::class)
    fun attributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setHapticChannelsMuted(!(Prefs.musicHaptics.value && hapticsAvailable))
        .build()

    /** A player is there, with its audio session. */
    fun opened(context: Context, session: Int) {
        if (session == 0 || !sessions.add(session)) return
        apply(context)
    }

    /** The players are gone. */
    fun closed(context: Context) {
        sessions.clear()
        apply(context)
    }

    /** Makes the effects what the settings say. */
    fun apply(context: Context) {
        val effects = if (Prefs.systemEffects.value) sessions.toSet() else emptySet()
        for (session in announced - effects) announce(context, AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, session)
        for (session in effects - announced) announce(context, AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION, session)
        announced.clear()
        announced += effects
        if (Build.VERSION.SDK_INT < 31) return
        val vibrating = if (Prefs.musicHaptics.value && hapticsAvailable) sessions.toSet() else emptySet()
        for (session in haptics.keys - vibrating) haptics.remove(session)?.let { runCatching { it.close() } }
        for (session in vibrating - haptics.keys) {
            runCatching { HapticGenerator.create(session).apply { enabled = true } }
                .onSuccess { haptics[session] = it }
                .onFailure { Log.w("SystemSound", "No vibration with the music", it) }
        }
    }

    private fun announce(context: Context, action: String, session: Int) = context.sendBroadcast(
        Intent(action)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session)
            .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC),
    )

    /** The phone's page for its effects; its own app opens it for the main player's session. */
    fun panel(context: Context): Intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
        .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessions.firstOrNull() ?: 0)
        .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
}
