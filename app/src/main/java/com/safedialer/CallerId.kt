package com.safedialer

import android.content.Context
import android.telecom.Call
import android.telecom.TelecomManager

/**
 * Shows the REGISTERED NAME of an unknown caller instead of the bare number.
 *
 * Source: the name the mobile network sends with the call (CNAP — "Calling Name
 * Presentation"). In India this is the name the SIM is registered to (KYC name),
 * being rolled out by Jio / Airtel / Vi / BSNL. If the network sends no name,
 * the number is shown as usual.
 *
 * Names are remembered so they also appear later in Recents.
 */
object CallerId {
    private const val PREFS = "caller_id_names"

    /** Name sent by the network for this call, if any. */
    fun networkName(details: Call.Details): String? {
        val name = details.callerDisplayName?.trim()
        if (name.isNullOrEmpty()) return null
        if (details.callerDisplayNamePresentation != TelecomManager.PRESENTATION_ALLOWED) return null
        // Some networks just echo the number back as the "name".
        if (name.all { it.isDigit() || it == '+' || it == ' ' || it == '-' }) return null
        return name
    }

    private fun key(number: String): String =
        BlockRules.clean(number).filter { it.isDigit() }.takeLast(10)

    fun remember(ctx: Context, number: String, name: String) {
        val k = key(number)
        if (k.isEmpty()) return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(k, name).apply()
    }

    /** Previously seen registered name for a number. */
    fun saved(ctx: Context, number: String?): String? {
        if (number.isNullOrBlank()) return null
        val k = key(number)
        if (k.isEmpty()) return null
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(k, null)
    }

    /** Best registered name for a live call (network name first, then remembered). */
    fun nameFor(ctx: Context, call: Call): String? {
        val number = call.details.handle?.schemeSpecificPart ?: ""
        val live = networkName(call.details)
        if (live != null) {
            if (number.isNotEmpty()) remember(ctx, number, live)
            return live
        }
        return saved(ctx, number)
    }

    /** Words in a registered name that mean a loan / sales company. */
    private val SPAM_WORDS = listOf(
        "loan", "finance", "fincorp", "finserv", "fintech", "credit",
        "insurance", "telemarket", "marketing", "promo"
    )

    fun looksLikeSalesCompany(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val n = name.lowercase()
        return SPAM_WORDS.any { n.contains(it) }
    }
}
