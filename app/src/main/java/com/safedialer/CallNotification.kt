package com.safedialer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.Call
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Incoming-call (full screen) and ongoing-call notifications. */
object CallNotification {
    private const val CH_INCOMING = "incoming_calls"
    private const val CH_ONGOING = "ongoing_calls"
    private const val ID = 1001

    private fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val incoming = NotificationChannel(
            CH_INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH
        ).apply { setSound(null, null) } // Android itself plays the ringtone
        val ongoing = NotificationChannel(
            CH_ONGOING, "Ongoing calls", NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(incoming)
        nm.createNotificationChannel(ongoing)
    }

    fun update(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val call = CallManager.primary()
        if (call == null || CallManager.stateOf(call) == Call.STATE_DISCONNECTED) {
            nm.cancel(ID); return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        ensureChannels(ctx)
        val ringing = CallManager.stateOf(call) == Call.STATE_RINGING
        val number = CallManager.numberOf(call)
        val who = BlockRules.contactName(ctx, number)
            ?: CallerId.nameFor(ctx, call)
            ?: number.ifEmpty { "Private number" }

        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags
        )

        val b = NotificationCompat.Builder(ctx, if (ringing) CH_INCOMING else CH_ONGOING)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(if (ringing) "Incoming call" else "Ongoing call")
            .setContentText(who)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(open)
            .setPriority(if (ringing) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)

        if (ringing) {
            b.setFullScreenIntent(open, true)
            val answer = PendingIntent.getActivity(
                ctx, 1,
                Intent(ctx, InCallActivity::class.java)
                    .setAction(InCallActivity.ACTION_ANSWER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                flags
            )
            b.addAction(0, "Decline", CallActionReceiver.pending(ctx, CallActionReceiver.ACTION_DECLINE))
            b.addAction(0, "Answer", answer)
        } else {
            b.addAction(0, "Hang up", CallActionReceiver.pending(ctx, CallActionReceiver.ACTION_HANGUP))
        }
        nm.notify(ID, b.build())
    }
}
