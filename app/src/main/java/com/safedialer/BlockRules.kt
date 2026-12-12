package com.safedialer

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.BlockedNumberContract
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/** Why a call was blocked. */
enum class BlockReason(val label: String) {
    MY_LIST("Your blocked numbers"),
    HIDDEN("Hidden / private numbers"),
    TELEMARKETING("Loan / sales telemarketing (140…)"),
    INTERNATIONAL("International unknown numbers"),
    PREFIX("Your blocked prefixes"),
    NOT_CONTACT("Not in contacts (strict mode)")
}

/** All blocking rules + settings. Pure logic, used by [SpamScreeningService]. */
object BlockRules {
    private const val PREFS = "block_rules"
    const val KEY_TELEMARKETING = "block_telemarketing"
    const val KEY_INTERNATIONAL = "block_international"
    const val KEY_HIDDEN = "block_hidden"
    const val KEY_CONTACTS_ONLY = "contacts_only"
    private const val KEY_COUNTRY = "country_code"
    private const val KEY_PREFIXES = "prefixes"
    private const val KEY_NUMBERS = "numbers"
    private const val KEY_TOTAL = "blocked_total"

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Defaults: everything ON except strict contacts-only mode. */
    fun isOn(ctx: Context, key: String): Boolean =
        prefs(ctx).getBoolean(key, key != KEY_CONTACTS_ONLY)

    fun setOn(ctx: Context, key: String, on: Boolean) =
        prefs(ctx).edit().putBoolean(key, on).apply()

    fun countryCode(ctx: Context): String = prefs(ctx).getString(KEY_COUNTRY, "91") ?: "91"
    fun setCountryCode(ctx: Context, cc: String) =
        prefs(ctx).edit().putString(KEY_COUNTRY, cc.filter { it.isDigit() }.ifEmpty { "91" }).apply()

    // ---------------- number helpers ----------------

    /** Keep digits and a leading '+'. */
    fun clean(n: String): String {
        val t = n.trim()
        val sb = StringBuilder()
        t.forEachIndexed { i, c -> if (c.isDigit() || (c == '+' && i == 0)) sb.append(c) }
        return sb.toString()
    }

    /** National part of a number, or null if it is a foreign (international) number. */
    fun national(n: String, cc: String): String? {
        val c = clean(n)
        return when {
            c.startsWith("+$cc") -> c.removePrefix("+$cc")
            c.startsWith("00$cc") -> c.removePrefix("00$cc")
            c.startsWith("+") || c.startsWith("00") -> null
            c.startsWith("0") -> c.removePrefix("0")
            else -> c
        }
    }

    fun sameNumber(a: String, b: String): Boolean {
        val x = clean(a).filter { it.isDigit() }
        val y = clean(b).filter { it.isDigit() }
        if (x.length >= 10 && y.length >= 10) return x.takeLast(10) == y.takeLast(10)
        return x == y
    }

    // ---------------- contacts ----------------

    fun contactName(ctx: Context, number: String?): String? {
        if (number.isNullOrBlank()) return null
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) return null
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)
            )
            ctx.contentResolver.query(
                uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: Exception) {
            null
        }
    }

    // ---------------- user lists ----------------

    fun prefixes(ctx: Context): List<String> =
        (prefs(ctx).getStringSet(KEY_PREFIXES, emptySet()) ?: emptySet()).sorted()

    fun addPrefix(ctx: Context, p: String) {
        val c = clean(p); if (c.isEmpty()) return
        prefs(ctx).edit().putStringSet(KEY_PREFIXES, prefixes(ctx).toSet() + c).apply()
    }

    fun removePrefix(ctx: Context, p: String) =
        prefs(ctx).edit().putStringSet(KEY_PREFIXES, prefixes(ctx).toSet() - p).apply()

    fun numbers(ctx: Context): List<String> =
        (prefs(ctx).getStringSet(KEY_NUMBERS, emptySet()) ?: emptySet()).sorted()

    /** Blocks a number in this app AND in Android's own block list (when allowed). */
    fun blockNumber(ctx: Context, number: String) {
        val c = clean(number); if (c.isEmpty()) return
        prefs(ctx).edit().putStringSet(KEY_NUMBERS, numbers(ctx).toSet() + c).apply()
        try {
            val v = ContentValues()
            v.put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, c)
            ctx.contentResolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, v)
        } catch (_: Exception) {
            // Only the default Phone app may write the system list; our own list still works.
        }
    }

    fun unblockNumber(ctx: Context, number: String) {
        prefs(ctx).edit().putStringSet(KEY_NUMBERS, numbers(ctx).toSet() - number).apply()
        try {
            BlockedNumberContract.unblock(ctx, number)
        } catch (_: Exception) {
        }
    }

    // ---------------- stats ----------------

    fun recordBlocked(ctx: Context, reason: BlockReason) {
        val p = prefs(ctx)
        p.edit()
            .putInt(KEY_TOTAL, p.getInt(KEY_TOTAL, 0) + 1)
            .putInt("count_${reason.name}", p.getInt("count_${reason.name}", 0) + 1)
            .apply()
    }

    fun totalBlocked(ctx: Context) = prefs(ctx).getInt(KEY_TOTAL, 0)
    fun countFor(ctx: Context, r: BlockReason) = prefs(ctx).getInt("count_${r.name}", 0)

    // ---------------- the decision ----------------

    /**
     * Returns the reason to block, or null to let the call ring.
     * Saved contacts are never blocked.
     */
    fun decide(
        ctx: Context,
        number: String?,
        hidden: Boolean,
        registeredName: String? = null
    ): BlockReason? {
        if (number.isNullOrBlank() || hidden) {
            return if (isOn(ctx, KEY_HIDDEN)) BlockReason.HIDDEN else null
        }
        if (contactName(ctx, number) != null) return null

        if (numbers(ctx).any { sameNumber(it, number) }) return BlockReason.MY_LIST
        if (isOn(ctx, KEY_CONTACTS_ONLY)) return BlockReason.NOT_CONTACT

        val cc = countryCode(ctx)
        val c = clean(number)
        val nat = national(number, cc)

        if (prefixes(ctx).any { p -> c.startsWith(p) || (nat != null && nat.startsWith(p)) }) {
            return BlockReason.PREFIX
        }
        // India (TRAI): promotional / telemarketing calls must use the 140xxxxxxx series.
        // Loan, credit-card and insurance sales calls come from here.
        if (isOn(ctx, KEY_TELEMARKETING) && cc == "91" && nat != null && nat.startsWith("140")) {
            return BlockReason.TELEMARKETING
        }
        // Registered caller name looks like a loan / finance / insurance sales company.
        if (isOn(ctx, KEY_TELEMARKETING) && CallerId.looksLikeSalesCompany(registeredName)) {
            return BlockReason.TELEMARKETING
        }
        if (isOn(ctx, KEY_INTERNATIONAL) && nat == null) {
            return BlockReason.INTERNATIONAL
        }
        return null
    }
}
