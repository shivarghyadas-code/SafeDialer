package com.safedialer

import android.annotation.SuppressLint
import android.content.Context
import android.telecom.TelecomManager
import android.telephony.TelephonyManager

/**
 * Keypad special codes, like the Samsung Phone app:
 *  - *#06#              → shows IMEI
 *  - *#*#1234#*#*       → hidden service/test menus
 *  - *123#, *121# …     → USSD (balance, offers, etc.) – sent as a normal call
 *  - other *# codes     → handed to the phone system
 *
 * Call FORWARDING codes are deliberately refused (also protects against the
 * well-known scam where fraudsters ask you to dial *401*… or **21*… so they
 * receive your OTP calls).
 */
object SpecialCodes {

    sealed class Result {
        object NotSpecial : Result()
        data class Handled(val message: String?) : Result()
        data class Refused(val message: String) : Result()
        /** USSD code – the caller should place it as a call. */
        object PlaceAsCall : Result()
        /** USSD code like *123# – send with TelephonyManager.sendUssdRequest. */
        data class Ussd(val code: String) : Result()
        /** *#06# – IMEI list, or empty if Android does not let this app read it. */
        data class Imei(val lines: List<String>) : Result()
    }

    /**
     * Reads IMEI(s) for every SIM slot. Android 10+ only lets built-in / privileged
     * apps read the IMEI, so this may return an empty list; the caller then opens
     * Settings > About phone, where Samsung shows the IMEI.
     */
    @SuppressLint("MissingPermission", "HardwareIds")
    fun readImeis(ctx: Context): List<String> {
        val tel = ctx.getSystemService(TelephonyManager::class.java) ?: return emptyList()
        val slots = try {
            if (android.os.Build.VERSION.SDK_INT >= 30) tel.activeModemCount
            else @Suppress("DEPRECATION") tel.phoneCount
        } catch (e: Exception) { 1 }
        val out = mutableListOf<String>()
        for (slot in 0 until slots.coerceAtLeast(1)) {
            try {
                val imei = tel.getImei(slot)
                if (!imei.isNullOrBlank()) {
                    out += if (slots > 1) "IMEI ${slot + 1}:  $imei" else "IMEI:  $imei"
                }
            } catch (_: Exception) {
                return emptyList() // SecurityException: not allowed for this app
            }
        }
        return out
    }

    // GSM service codes for call forwarding / divert:
    // 21 unconditional, 61 no answer, 62 unreachable, 67 busy, 002 all, 004 all conditional.
    // 401/402/403/405/409/411 are operator forwarding codes used in India (Jio etc.).
    private val FORWARDING = setOf(
        "21", "61", "62", "67", "002", "004",
        "401", "402", "403", "405", "409", "411"
    )

    fun isMmi(s: String) = s.contains('*') || s.contains('#')

    /** Is this a call-forwarding code (activate, deactivate, register, erase or query)? */
    fun isForwarding(code: String): Boolean {
        val c = code.trim()
        // strip the procedure prefix: **, ##, *#, *, #
        val body = c.removePrefix("**").removePrefix("##").removePrefix("*#")
            .removePrefix("*").removePrefix("#")
        val serviceCode = body.takeWhile { it.isDigit() }
        return serviceCode in FORWARDING
    }

    /** Codes that should run instantly as soon as the last '#' is typed. */
    fun isInstant(s: String) =
        s == "*#06#" || (s.startsWith("*#*#") && s.endsWith("#*#*") && s.length > 8)

    @SuppressLint("MissingPermission")
    fun run(ctx: Context, input: String): Result {
        val s = input.trim()
        if (!isMmi(s)) return Result.NotSpecial

        if (isForwarding(s)) {
            return Result.Refused(
                "Call forwarding codes are turned off in Safe Dialer for safety.\n\n" +
                    "Never dial a code someone gives you on the phone — fraudsters use " +
                    "forwarding codes to steal OTP calls."
            )
        }

        // *#06# is handled by the phone app itself (never sent to the network).
        if (s == "*#06#") return Result.Imei(readImeis(ctx))

        val telecom = ctx.getSystemService(TelecomManager::class.java)
        val tel = ctx.getSystemService(TelephonyManager::class.java)

        // *#*#code#*#*  → Android secret code (works when we are the default Phone app)
        if (s.startsWith("*#*#") && s.endsWith("#*#*")) {
            val code = s.removePrefix("*#*#").removeSuffix("#*#*")
            return try {
                tel.sendDialerSpecialCode(code)
                Result.Handled(null)
            } catch (e: Exception) {
                Result.Refused("Make Safe Dialer the default Phone app to use service codes.")
            }
        }

        // *#06# IMEI and other phone-system codes (e.g. *#07# SAR, *#0*# Samsung test menu)
        if (s.startsWith("*#") && s.endsWith("#")) {
            return try {
                if (telecom.handleMmi(s)) Result.Handled(null)
                else Result.PlaceAsCall
            } catch (e: Exception) {
                Result.Refused("Make Safe Dialer the default Phone app to use this code.")
            }
        }

        // Anything else ending in '#' (e.g. *123#, *121#, *333#) is USSD.
        if (s.endsWith("#")) return Result.Ussd(s)
        return Result.PlaceAsCall
    }
}
