package com.safedialer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call

/** Handles Decline / Hang up buttons on the notification. */
class CallActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_DECLINE = "com.safedialer.DECLINE"
        const val ACTION_HANGUP = "com.safedialer.HANGUP"

        fun pending(ctx: Context, action: String): PendingIntent =
            PendingIntent.getBroadcast(
                ctx, action.hashCode(),
                Intent(ctx, CallActionReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        val call = CallManager.primary() ?: return
        when (intent.action) {
            ACTION_DECLINE ->
                if (CallManager.stateOf(call) == Call.STATE_RINGING) call.reject(false, null)
                else call.disconnect()
            ACTION_HANGUP -> call.disconnect()
        }
    }
}
