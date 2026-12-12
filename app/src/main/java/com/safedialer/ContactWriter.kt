package com.safedialer

import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts

/** Where a contact is stored. name/type null = local phone storage. */
data class ContactAccount(val name: String?, val type: String?, val label: String) {
    val isGoogle get() = type == GOOGLE
    companion object {
        const val GOOGLE = "com.google"
        const val SAMSUNG_PHONE = "vnd.sec.contact.phone"
    }
}

/** One phone number in the editor. */
data class EditPhone(val number: String, val type: Int)

/**
 * Adds, edits and deletes contacts directly in Android's contacts database.
 * Contacts saved to a Google account are synced by Google to the Gmail account
 * (contacts.google.com) automatically — no other app needed.
 */
object ContactWriter {

    private const val PREFS = "contact_writer"
    private const val KEY_ACCOUNT = "default_account"

    /** Account types this app may change (never WhatsApp, Telegram, etc.). */
    private val EDITABLE_TYPES = setOf(
        null, ContactAccount.GOOGLE, ContactAccount.SAMSUNG_PHONE,
        "vnd.sec.contact.sim", "vnd.sec.contact.sim2", "com.android.localphone"
    )

    /** Google accounts first, then "this phone only". */
    fun accounts(ctx: Context): List<ContactAccount> {
        val google = LinkedHashSet<String>()
        var samsungLocalSeen = false
        try {
            AccountManager.get(ctx).getAccountsByType(ContactAccount.GOOGLE).forEach { google += it.name }
        } catch (_: Exception) {
        }
        // Accounts that already hold contacts or groups (visible with contacts permission).
        for (uri in listOf(RawContacts.CONTENT_URI, ContactsContract.Groups.CONTENT_URI)) {
            try {
                ctx.contentResolver.query(
                    uri, arrayOf(RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE), null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val n = c.getString(0); val t = c.getString(1)
                        if (t == ContactAccount.GOOGLE && !n.isNullOrBlank()) google += n
                        if (t == ContactAccount.SAMSUNG_PHONE) samsungLocalSeen = true
                    }
                }
            } catch (_: Exception) {
            }
        }
        val list = google.map { ContactAccount(it, ContactAccount.GOOGLE, "Google  ·  $it") }.toMutableList()
        list += if (samsungLocalSeen)
            ContactAccount(ContactAccount.SAMSUNG_PHONE, ContactAccount.SAMSUNG_PHONE, "Phone only (not backed up)")
        else
            ContactAccount(null, null, "Phone only (not backed up)")
        return list
    }

    fun defaultAccount(ctx: Context, list: List<ContactAccount>): ContactAccount {
        val saved = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACCOUNT, null)
        return list.firstOrNull { "${it.type}|${it.name}" == saved }
            ?: list.firstOrNull { it.isGoogle }
            ?: list.first()
    }

    fun rememberAccount(ctx: Context, a: ContactAccount) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACCOUNT, "${a.type}|${a.name}").apply()
    }

    private fun phoneOps(rawIdRef: Int?, rawId: Long?, phones: List<EditPhone>, emails: List<String>, name: String) =
        buildList {
            fun base(): ContentProviderOperation.Builder {
                val b = ContentProviderOperation.newInsert(Data.CONTENT_URI)
                if (rawIdRef != null) b.withValueBackReference(Data.RAW_CONTACT_ID, rawIdRef)
                else b.withValue(Data.RAW_CONTACT_ID, rawId)
                return b
            }
            add(
                base().withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.DISPLAY_NAME, name).build()
            )
            for (p in phones) {
                add(
                    base().withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                        .withValue(Phone.NUMBER, p.number)
                        .withValue(Phone.TYPE, p.type).build()
                )
            }
            for (e in emails) {
                add(
                    base().withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                        .withValue(Email.ADDRESS, e)
                        .withValue(Email.TYPE, Email.TYPE_HOME).build()
                )
            }
        }

    /** Creates a new contact. Returns null on success, or an error message. */
    fun create(
        ctx: Context, account: ContactAccount, name: String,
        phones: List<EditPhone>, emails: List<String>, starred: Boolean
    ): String? = try {
        val ops = ArrayList<ContentProviderOperation>()
        ops += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
            .withValue(RawContacts.ACCOUNT_TYPE, account.type)
            .withValue(RawContacts.ACCOUNT_NAME, account.name)
            .withValue(RawContacts.STARRED, if (starred) 1 else 0)
            .build()
        ops += phoneOps(0, null, phones, emails, name)
        ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        rememberAccount(ctx, account)
        null
    } catch (e: Exception) {
        e.message ?: "Could not save contact"
    }

    private data class Raw(val id: Long, val type: String?)

    private fun rawContacts(ctx: Context, contactId: Long): List<Raw> {
        val out = mutableListOf<Raw>()
        ctx.contentResolver.query(
            RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE),
            "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0",
            arrayOf(contactId.toString()), null
        )?.use { c -> while (c.moveToNext()) out += Raw(c.getLong(0), c.getString(1)) }
        return out
    }

    /**
     * Replaces name, numbers and emails of an existing contact.
     * The Google copy is changed (so Gmail gets the update); app-managed copies
     * such as WhatsApp are left alone.
     */
    fun update(
        ctx: Context, contactId: Long, name: String,
        phones: List<EditPhone>, emails: List<String>
    ): String? = try {
        val raws = rawContacts(ctx, contactId).filter { it.type in EDITABLE_TYPES }
        val primary = raws.firstOrNull { it.type == ContactAccount.GOOGLE } ?: raws.firstOrNull()
            ?: return "This contact is managed by another app and can't be edited here."

        val ops = ArrayList<ContentProviderOperation>()
        val mimes = arrayOf(StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE)
        for (r in raws) {
            ops += ContentProviderOperation.newDelete(Data.CONTENT_URI)
                .withSelection(
                    "${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE} IN (?,?,?)",
                    arrayOf(r.id.toString()) + mimes
                ).build()
        }
        ops += phoneOps(null, primary.id, phones, emails, name)
        ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        null
    } catch (e: Exception) {
        e.message ?: "Could not update contact"
    }

    /** Deletes the contact everywhere (Google moves it to its Trash for 30 days). */
    fun delete(ctx: Context, contactId: Long): String? = try {
        val n = ctx.contentResolver.delete(
            ContactsContract.Contacts.CONTENT_URI,
            "${ContactsContract.Contacts._ID}=?", arrayOf(contactId.toString())
        )
        if (n > 0) null else "Contact not found"
    } catch (e: Exception) {
        e.message ?: "Could not delete contact"
    }

    fun setStarred(ctx: Context, contactId: Long, starred: Boolean): String? = try {
        val v = ContentValues().apply { put(ContactsContract.Contacts.STARRED, if (starred) 1 else 0) }
        ctx.contentResolver.update(
            ContactsContract.Contacts.CONTENT_URI, v,
            "${ContactsContract.Contacts._ID}=?", arrayOf(contactId.toString())
        )
        null
    } catch (e: Exception) {
        e.message ?: "Could not change favourite"
    }

    /** Where an existing contact is saved, for showing in the editor. */
    fun savedIn(ctx: Context, contactId: Long): String {
        val raws = try { rawContacts(ctx, contactId) } catch (_: Exception) { emptyList() }
        return when {
            raws.any { it.type == ContactAccount.GOOGLE } -> "Google account (backed up to Gmail)"
            raws.any { it.type == null || it.type == ContactAccount.SAMSUNG_PHONE } -> "Phone only"
            raws.any { it.type?.startsWith("vnd.sec.contact.sim") == true } -> "SIM card"
            else -> "Another app"
        }
    }
}
