package com.example.tourguide

import android.annotation.SuppressLint
import android.media.MediaPlayer
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.util.Log
import kotlin.math.log10

/**
 * Evens out the music: quiet passages come up and loud ones go down, like an automatic volume control.
 * It uses Android's built-in dynamics effect (Android 9 and newer; on older versions it does nothing),
 * attached to each song's player. [strength] runs from 0 (off) to 1 (strong).
 *
 * The effect sits after the player's own volume, so it would undo fades and the dip while a translation
 * is spoken. That is why, while it is active, all volume changes go through the effect's final gain
 * ([setGain]) and the player itself stays at full volume.
 */
@SuppressLint("NewApi") // every use of the effect is guarded by the version check in [available]
class MusicLeveler {
    private val effects = HashMap<MediaPlayer, DynamicsProcessing>()
    private val gains = HashMap<MediaPlayer, Float>() // linear gain last set for each player
    private var strength = 0f

    private val available get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    /** Switches the effect on for [player] (or updates it), with the given strength; 0 switches it off for all players. */
    fun attach(player: MediaPlayer, newStrength: Float) {
        if (!available) return
        strength = newStrength.coerceIn(0f, 1f)
        if (strength <= 0f) {
            detachAll()
            return
        }
        try {
            val existing = effects[player]
            if (existing != null) {
                configure(existing, player)
            } else {
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                    false, 0, true, 1, false, 0, true
                ).build()
                val dp = DynamicsProcessing(0, player.audioSessionId, config)
                configure(dp, player)
                dp.enabled = true
                effects[player] = dp
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not switch on the music leveling: ${e.message}")
            detach(player)
        }
    }

    /** Removes the effect from [player]; call before releasing it. */
    fun detach(player: MediaPlayer) {
        gains.remove(player)
        effects.remove(player)?.let { try { it.release() } catch (_: Exception) { /* already stopped or released: nothing to do */ } }
    }

    fun detachAll() {
        for (dp in effects.values) try { dp.release() } catch (_: Exception) { /* already stopped or released: nothing to do */ }
        effects.clear()
        gains.clear()
    }

    /**
     * Sets the final volume of [player] (linear, 0..1) inside the effect. Returns false if the effect is not
     * active for this player, in which case the caller sets the player's own volume instead.
     */
    fun setGain(player: MediaPlayer, gain: Float): Boolean {
        if (!available || strength <= 0f) return false
        val dp = effects[player] ?: return false
        gains[player] = gain
        return try {
            applyLimiter(dp, gain)
            true
        } catch (e: Exception) {
            detach(player)
            false
        }
    }

    private fun configure(dp: DynamicsProcessing, player: MediaPlayer) {
        // Stronger setting: lower threshold, higher ratio, and more make-up gain to bring the quiet parts up.
        val threshold = -12f - 18f * strength
        val ratio = 1f + 5f * strength
        val makeUp = -threshold * (1f - 1f / ratio) * 0.45f
        val band = DynamicsProcessing.MbcBand(
            true, 20000f,
            15f, 250f, // attack, release in ms
            ratio, threshold, 6f,
            -90f, 1f, // noise gate and expander: off
            0f, makeUp
        )
        dp.setMbcBandAllChannelsTo(0, band)
        applyLimiter(dp, gains[player] ?: 1f)
    }

    /** The limiter keeps the made-up peaks from clipping; its post-gain carries the volume. */
    private fun applyLimiter(dp: DynamicsProcessing, gain: Float) {
        val db = (20f * log10(gain.coerceAtLeast(0.0001f))).coerceIn(-80f, 0f)
        dp.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 80f, 20f, -1.5f, db))
    }

    private companion object {
        const val TAG = "MusicLeveler"
    }
}
