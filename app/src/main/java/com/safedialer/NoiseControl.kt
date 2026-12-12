package com.safedialer

import android.content.Context
import android.media.AudioManager

/**
 * Noise-cancellation button.
 *
 * Asks the phone's audio system to turn on extra noise suppression for the call
 * (the standard "noise_suppression" audio parameter). How strong the effect is
 * depends on the phone's audio chip. Samsung's own "Voice focus" lives in
 * Quick Panel > Mic mode during calls, and only Samsung can switch that.
 */
object NoiseControl {
    var enabled = false
        private set

    fun set(ctx: Context, on: Boolean) {
        val am = ctx.getSystemService(AudioManager::class.java)
        try {
            am.setParameters("noise_suppression=" + if (on) "on" else "off")
        } catch (_: Exception) {
        }
        enabled = on
        CallManager.changed()
    }

    /** Called when all calls end; puts the phone back to normal. */
    fun reset(ctx: Context) {
        if (enabled) set(ctx, false)
    }
}
