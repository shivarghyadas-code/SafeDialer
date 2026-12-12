package com.safedialer

import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * Add / edit contact form inside Safe Dialer (no need for the Contacts app).
 * New contacts go to the chosen Google account, so they are backed up to Gmail.
 */
object ContactEditor {

    private val TYPE_LABELS = arrayOf("Mobile", "Home", "Work", "Other")
    private val TYPE_VALUES = intArrayOf(Phone.TYPE_MOBILE, Phone.TYPE_HOME, Phone.TYPE_WORK, Phone.TYPE_OTHER)

    /**
     * @param existing contact to edit, or null to add a new one
     * @param prefillNumber number to put in the first field when adding (from Recents / keypad)
     */
    fun show(
        act: AppCompatActivity,
        existing: ContactItem?,
        prefillNumber: String? = null,
        onDone: () -> Unit
    ) {
        val d = act.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val form = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        fun label(text: String) = TextView(act).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(0xFF78909C.toInt())
            setPadding(0, dp(14), 0, dp(2))
        }

        // ---- where to save ----
        val accounts = if (existing == null) ContactWriter.accounts(act) else emptyList()
        var accountSpinner: Spinner? = null
        if (existing == null) {
            form.addView(label("Save to"))
            accountSpinner = Spinner(act).apply {
                adapter = ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, accounts.map { it.label })
                setSelection(accounts.indexOf(ContactWriter.defaultAccount(act, accounts)).coerceAtLeast(0))
            }
            form.addView(accountSpinner)
            if (accounts.none { it.isGoogle }) {
                form.addView(TextView(act).apply {
                    text = "No Google account found on this phone. Add one in Settings › Accounts to back up contacts to Gmail."
                    setTextColor(0xFFE53935.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                })
            }
        } else {
            form.addView(label("Saved in"))
            form.addView(TextView(act).apply {
                text = ContactWriter.savedIn(act, existing.id)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            })
        }

        // ---- name ----
        form.addView(label("Name"))
        val etName = EditText(act).apply {
            hint = "Full name"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setText(existing?.name ?: "")
        }
        form.addView(etName)

        // ---- phone numbers (as many as needed) ----
        form.addView(label("Phone numbers"))
        val phoneBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        form.addView(phoneBox)
        data class PhoneRow(val view: View, val number: EditText, val type: Spinner)
        val phoneRows = mutableListOf<PhoneRow>()

        fun addPhoneRow(number: String, type: Int) {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val et = EditText(act).apply {
                hint = "Number"
                inputType = InputType.TYPE_CLASS_PHONE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setText(number)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val sp = Spinner(act).apply {
                adapter = ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, TYPE_LABELS)
                setSelection(TYPE_VALUES.indexOf(type).let { if (it < 0) 3 else it })
            }
            val remove = Button(act, null, android.R.attr.borderlessButtonStyle).apply { text = "✕" }
            row.addView(et); row.addView(sp); row.addView(remove)
            val pr = PhoneRow(row, et, sp)
            remove.setOnClickListener {
                if (phoneRows.size > 1) { phoneRows.remove(pr); phoneBox.removeView(row) }
                else et.setText("")
            }
            phoneRows += pr
            phoneBox.addView(row)
        }

        if (existing != null && existing.numbers.isNotEmpty()) {
            existing.numbers.forEach { addPhoneRow(it.number, it.type) }
        } else {
            addPhoneRow(prefillNumber ?: "", Phone.TYPE_MOBILE)
        }
        form.addView(Button(act, null, android.R.attr.borderlessButtonStyle).apply {
            text = "➕ Add another number"
            setOnClickListener { addPhoneRow("", Phone.TYPE_MOBILE) }
        })

        // ---- emails ----
        form.addView(label("Email (optional)"))
        val emailBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        form.addView(emailBox)
        val emailFields = mutableListOf<EditText>()
        fun addEmail(text: String) {
            val et = EditText(act).apply {
                hint = "name@example.com"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                setText(text)
            }
            emailFields += et
            emailBox.addView(et)
        }
        if (existing != null && existing.emails.isNotEmpty()) existing.emails.forEach { addEmail(it) }
        else addEmail("")
        form.addView(Button(act, null, android.R.attr.borderlessButtonStyle).apply {
            text = "➕ Add another email"
            setOnClickListener { addEmail("") }
        })

        // ---- favourite (new contacts only; existing use the ★ button) ----
        val cbFav = CheckBox(act).apply {
            text = "★ Add to Favourites"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }
        if (existing == null) form.addView(cbFav)

        val dialog = AlertDialog.Builder(act)
            .setTitle(if (existing == null) "New contact" else "Edit contact")
            .setView(ScrollView(act).apply { addView(form) })
            .setPositiveButton("Save", null) // set below so we can keep the dialog open on errors
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = etName.text.toString().trim()
                val phones = phoneRows.mapNotNull { r ->
                    val n = r.number.text.toString().trim()
                    if (n.isEmpty()) null else EditPhone(n, TYPE_VALUES[r.type.selectedItemPosition])
                }
                val emails = emailFields.map { it.text.toString().trim() }.filter { it.isNotEmpty() }

                if (name.isEmpty()) { etName.error = "Enter a name"; return@setOnClickListener }
                if (phones.isEmpty()) {
                    phoneRows.first().number.error = "Enter at least one number"
                    return@setOnClickListener
                }
                val bad = emails.firstOrNull { !android.util.Patterns.EMAIL_ADDRESS.matcher(it).matches() }
                if (bad != null) {
                    Toast.makeText(act, "Check the email: $bad", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                val error = if (existing == null) {
                    val acc = accounts[accountSpinner?.selectedItemPosition ?: 0]
                    ContactWriter.create(act, acc, name, phones, emails, cbFav.isChecked)
                } else {
                    ContactWriter.update(act, existing.id, name, phones, emails)
                }
                if (error == null) {
                    Toast.makeText(act, if (existing == null) "Contact saved" else "Contact updated", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    onDone()
                } else {
                    AlertDialog.Builder(act).setTitle("Not saved").setMessage(error)
                        .setPositiveButton("OK", null).show()
                }
            }
        }
        dialog.show()
    }

    /** Asks for confirmation, then deletes the contact. */
    fun confirmDelete(act: AppCompatActivity, c: ContactItem, onDone: () -> Unit) {
        AlertDialog.Builder(act)
            .setTitle("Delete ${c.name}?")
            .setMessage(
                "This removes the contact from this phone and from the Google account.\n\n" +
                    "If it was saved in Google, you can restore it within 30 days at " +
                    "contacts.google.com › Trash."
            )
            .setPositiveButton("Delete") { _, _ ->
                val error = ContactWriter.delete(act, c.id)
                if (error == null) {
                    Toast.makeText(act, "Contact deleted", Toast.LENGTH_SHORT).show()
                    onDone()
                } else {
                    Toast.makeText(act, "Could not delete: $error", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
