package com.safedialer

import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager

/**
 * Android calls this BEFORE the phone rings. Spam / loan / fraud calls are
 * rejected silently: no ring, no notification, not written to the call log,
 * so the number is never shown.
 */
class SpamScreeningService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        val allow = CallResponse.Builder().build()

        if (details.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(details, allow)
            return
        }

        val number = details.handle?.schemeSpecificPart
        val hidden = details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED

        val registeredName = CallerId.networkName(details)
        if (registeredName != null && !number.isNullOrBlank()) {
            CallerId.remember(this, number, registeredName)
        }

        val reason = try {
            BlockRules.decide(this, number, hidden, registeredName)
        } catch (e: Exception) {
            null // never block by accident if something goes wrong
        }

        if (reason == null) {
            respondToCall(details, allow)
            return
        }

        BlockRules.recordBlocked(this, reason)
        respondToCall(
            details,
            CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipCallLog(true)
                .setSkipNotification(true)
                .build()
        )
    }
}
