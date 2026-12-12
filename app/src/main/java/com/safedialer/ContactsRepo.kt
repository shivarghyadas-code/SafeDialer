package com.safedialer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.core.content.ContextCompat

/** One phone number of a contact. */
data class PhoneEntry(
    val number: String,
    val label: String,                  // Mobile, Home, Work, …
    val type: Int = Phone.TYPE_MOBILE,  // Phone.TYPE_* (for editing)
    var whatsAppChatId: Long? = null,   // Data row ids WhatsApp registers for this number
    var whatsAppVoiceId: Long? = null,
    var whatsAppVideoId: Long? = null,
    var whatsAppPackage: String? = null // com.whatsapp or com.whatsapp.w4b (Business)
) {
    val hasWhatsApp get() = whatsAppChatId != null || whatsAppVoiceId != null
}

data class ContactItem(
    val id: Long,
    val lookupKey: String?,
    val name: String,
    val numbers: MutableList<PhoneEntry> = mutableListOf(),
    val emails: MutableList<String> = mutableListOf(),
    var starred: Boolean = false
) {
    /** Section letter: A–Z, or # for names starting with a digit / symbol / other script. */
    val section: String
        get() {
            val c = name.trim().firstOrNull()?.uppercaseChar() ?: '#'
            return if (c in 'A'..'Z') c.toString() else "#"
        }
    val hasWhatsApp get() = numbers.any { it.hasWhatsApp }
}

private data class WaRow(
    val contactId: Long, val dataId: Long, val jid: String, val pkg: String, val kind: String
)

/** Reads the phone's address book (the same contacts Samsung Contacts shows). */
object ContactsRepo {

    private const val WA = "com.whatsapp"
    private const val WA_BIZ = "com.whatsapp.w4b"
    private val WA_MIMES = mapOf(
        "vnd.android.cursor.item/vnd.com.whatsapp.profile" to (WA to "chat"),
        "vnd.android.cursor.item/vnd.com.whatsapp.voip.call" to (WA to "voice"),
        "vnd.android.cursor.item/vnd.com.whatsapp.video.call" to (WA to "video"),
        "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile" to (WA_BIZ to "chat"),
        "vnd.android.cursor.item/vnd.com.whatsapp.w4b.voip.call" to (WA_BIZ to "voice"),
        "vnd.android.cursor.item/vnd.com.whatsapp.w4b.video.call" to (WA_BIZ to "video")
    )

    private fun key(n: String) = n.filter { it.isDigit() }.takeLast(10)

    fun load(ctx: Context): List<ContactItem> {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) return emptyList()

        val byId = LinkedHashMap<Long, ContactItem>()
        val cr = ctx.contentResolver
        val mimes = listOf(Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE) + WA_MIMES.keys
        val selection = "${ContactsContract.Data.MIMETYPE} IN (${mimes.joinToString { "?" }})"

        try {
            cr.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data._ID,
                    ContactsContract.Data.CONTACT_ID,
                    ContactsContract.Data.LOOKUP_KEY,
                    ContactsContract.Data.DISPLAY_NAME_PRIMARY,
                    ContactsContract.Data.STARRED,
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.Data.DATA1,   // number / email / WhatsApp id
                    ContactsContract.Data.DATA2,   // phone type
                    ContactsContract.Data.DATA3    // custom label
                ),
                selection, mimes.toTypedArray(), null
            )?.use { c ->
                // WhatsApp rows are matched to numbers after all numbers are read.
                val waRows = mutableListOf<WaRow>()

                while (c.moveToNext()) {
                    val dataId = c.getLong(0)
                    val contactId = c.getLong(1)
                    val name = c.getString(3)?.takeIf { it.isNotBlank() } ?: continue
                    val item = byId.getOrPut(contactId) {
                        ContactItem(contactId, c.getString(2), name)
                    }
                    if (c.getInt(4) == 1) item.starred = true
                    val mime = c.getString(5) ?: continue
                    val data1 = c.getString(6) ?: continue

                    when (mime) {
                        Phone.CONTENT_ITEM_TYPE -> {
                            // Same number saved twice (e.g. SIM + Google) → show once.
                            if (item.numbers.none { key(it.number) == key(data1) && key(data1).isNotEmpty() }) {
                                val label = Phone.getTypeLabel(
                                    ctx.resources, c.getInt(7), c.getString(8) ?: ""
                                ).toString()
                                item.numbers += PhoneEntry(data1, label, c.getInt(7))
                            }
                        }
                        Email.CONTENT_ITEM_TYPE ->
                            if (data1 !in item.emails) item.emails += data1
                        else -> WA_MIMES[mime]?.let { (pkg, kind) ->
                            waRows += WaRow(contactId, dataId, data1, pkg, kind)
                        }
                    }
                }

                for (w in waRows) {
                    val item = byId[w.contactId] ?: continue
                    val k = key(w.jid.substringBefore('@'))
                    val entry = item.numbers.firstOrNull { key(it.number) == k } ?: continue
                    // Prefer normal WhatsApp over WhatsApp Business if both exist.
                    if (entry.whatsAppPackage == WA && w.pkg == WA_BIZ) continue
                    entry.whatsAppPackage = w.pkg
                    when (w.kind) {
                        "chat" -> entry.whatsAppChatId = w.dataId
                        "voice" -> entry.whatsAppVoiceId = w.dataId
                        "video" -> entry.whatsAppVideoId = w.dataId
                    }
                }
            }
        } catch (_: Exception) {
        }

        return byId.values
            .filter { it.numbers.isNotEmpty() }
            .sortedWith(
                compareBy<ContactItem> { if (it.section == "#") 1 else 0 }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            )
    }
}
