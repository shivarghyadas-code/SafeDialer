package com.safedialer

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.provider.ContactsContract
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton

/**
 * Contact details: every number (Mobile / Home / Work …), which numbers have
 * WhatsApp, emails, and one-tap Call / Message / WhatsApp chat / WhatsApp call.
 */
object ContactSheet {

    private const val WHATSAPP_GREEN = 0xFF25D366.toInt()

    fun show(
        act: AppCompatActivity,
        c: ContactItem,
        placeCall: (String) -> Unit,
        onChanged: () -> Unit = {}
    ) {
        val d = act.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val dialog = BottomSheetDialog(act)
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }

        // ---- header: initial + name ----
        root.addView(TextView(act).apply {
            text = c.name.trim().firstOrNull()?.uppercase() ?: "#"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.circle)
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        })
        root.addView(TextView(act).apply {
            text = if (c.starred) "★ ${c.name}" else c.name
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(2))
        })
        root.addView(TextView(act).apply {
            val n = c.numbers.size
            text = buildString {
                append(if (n == 1) "1 phone number" else "$n phone numbers")
                if (c.hasWhatsApp) append("  ·  on WhatsApp")
            }
            setTextColor(0xFF78909C.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        })

        // ---- one card per number ----
        for (p in c.numbers) {
            val card = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(10))
                setBackgroundResource(R.drawable.card)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }
            card.addView(TextView(act).apply {
                text = p.number
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTypeface(typeface, Typeface.BOLD)
                setOnLongClickListener { numberMenu(act, p.number); true }
            })
            card.addView(TextView(act).apply {
                text = buildString {
                    append(p.label)
                    if (p.hasWhatsApp) {
                        append("  ·  🟢 WhatsApp")
                        if (p.whatsAppPackage == "com.whatsapp.w4b") append(" Business")
                    }
                    append("   (long-press number to copy / block)")
                }
                setTextColor(0xFF78909C.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            })

            val row1 = buttonRow(act)
            row1.addView(actionButton(act, "📞 Call", 0xFF1DB954.toInt()) {
                dialog.dismiss(); placeCall(p.number)
            })
            row1.addView(actionButton(act, "💬 Message", 0xFF1E88E5.toInt()) {
                start(act, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(p.number))))
            })
            card.addView(row1)

            if (p.hasWhatsApp) {
                val row2 = buttonRow(act)
                row2.addView(actionButton(act, "WhatsApp", WHATSAPP_GREEN) { whatsAppChat(act, p) })
                p.whatsAppVoiceId?.let { id ->
                    row2.addView(actionButton(act, "WA call", WHATSAPP_GREEN) {
                        whatsAppCall(act, p, id, video = false)
                    })
                }
                p.whatsAppVideoId?.let { id ->
                    row2.addView(actionButton(act, "WA video", WHATSAPP_GREEN) {
                        whatsAppCall(act, p, id, video = true)
                    })
                }
                card.addView(row2)
            }
            root.addView(card)
        }

        // ---- emails ----
        for (e in c.emails) {
            root.addView(TextView(act).apply {
                text = "✉  $e"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener {
                    start(act, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(e))))
                }
            })
        }

        // ---- edit / favourite / delete — all inside Safe Dialer ----
        val manage = buttonRow(act).apply { setPadding(0, dp(10), 0, 0) }
        manage.addView(actionButton(act, "✏ Edit", 0xFF546E7A.toInt()) {
            dialog.dismiss()
            ContactEditor.show(act, c, onDone = onChanged)
        })
        manage.addView(actionButton(
            act, if (c.starred) "☆ Unfavourite" else "★ Favourite", 0xFFFB8C00.toInt()
        ) {
            val err = ContactWriter.setStarred(act, c.id, !c.starred)
            Toast.makeText(
                act,
                err ?: if (c.starred) "Removed from Favourites" else "Added to Favourites",
                Toast.LENGTH_SHORT
            ).show()
            dialog.dismiss()
            onChanged()
        })
        manage.addView(actionButton(act, "🗑 Delete", 0xFFE53935.toInt()) {
            dialog.dismiss()
            ContactEditor.confirmDelete(act, c, onChanged)
        })
        root.addView(manage)

        dialog.setContentView(ScrollView(act).apply { addView(root) })
        dialog.behavior.peekHeight = (act.resources.displayMetrics.heightPixels * 0.75).toInt()
        dialog.show()
    }

    private fun buttonRow(act: AppCompatActivity) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, (6 * act.resources.displayMetrics.density).toInt(), 0, 0)
    }

    private fun actionButton(
        act: AppCompatActivity, label: String, color: Int, onClick: () -> Unit
    ): View = MaterialButton(act).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        backgroundTintList = ColorStateList.valueOf(color)
        setTextColor(0xFFFFFFFF.toInt())
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = (6 * act.resources.displayMetrics.density).toInt()
        }
        setOnClickListener { onClick() }
    }

    private fun numberMenu(act: AppCompatActivity, number: String) {
        AlertDialog.Builder(act)
            .setTitle(number)
            .setItems(arrayOf("📋 Copy number", "🚫 Block this number")) { _, which ->
                if (which == 0) {
                    act.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("number", number))
                    Toast.makeText(act, "Copied", Toast.LENGTH_SHORT).show()
                } else {
                    BlockRules.blockNumber(act, number)
                    Toast.makeText(act, "Blocked", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    /** Number in international digits for wa.me (adds the home country code). */
    private fun waDigits(act: AppCompatActivity, number: String): String {
        val clean = BlockRules.clean(number)
        val cc = BlockRules.countryCode(act)
        return when {
            clean.startsWith("+") -> clean.drop(1)
            clean.startsWith("00") -> clean.drop(2)
            clean.startsWith("0") -> cc + clean.drop(1)
            clean.length == 10 -> cc + clean
            else -> clean
        }
    }

    private fun whatsAppChat(act: AppCompatActivity, p: PhoneEntry) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + waDigits(act, p.number)))
        p.whatsAppPackage?.let { i.setPackage(it) }
        start(act, i)
    }

    private fun whatsAppCall(act: AppCompatActivity, p: PhoneEntry, dataId: Long, video: Boolean) {
        val biz = p.whatsAppPackage == "com.whatsapp.w4b"
        val mime = "vnd.android.cursor.item/vnd.com.whatsapp." +
            (if (biz) "w4b." else "") + (if (video) "video.call" else "voip.call")
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataId), mime)
            .setPackage(p.whatsAppPackage ?: "com.whatsapp")
        start(act, i)
    }

    private fun start(act: AppCompatActivity, i: Intent) {
        try {
            act.startActivity(i)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(act, "No app found to open this.", Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(act, "Not allowed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
