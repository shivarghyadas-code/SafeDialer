package com.safedialer

import android.Manifest
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.telecom.TelecomManager
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ADD_CALL = "add_call"
    }

    private lateinit var tvNumber: TextView
    private lateinit var tvMatch: TextView
    private lateinit var tvShield: TextView
    private lateinit var pageKeypad: View
    private lateinit var pageRecents: View
    private lateinit var pageBlocking: View
    private lateinit var tvRecentsEmpty: TextView
    private lateinit var recentsAdapter: RecentsAdapter
    private lateinit var pageContacts: View
    private lateinit var contactsAdapter: ContactsAdapter
    private lateinit var etSearch: EditText
    private lateinit var tvContactsInfo: TextView
    private lateinit var rvContacts: RecyclerView
    private var allContacts: List<ContactItem> = emptyList()

    private var number = StringBuilder()

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshAll() }
    private val roleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshAll() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvNumber = findViewById(R.id.tvNumber)
        tvMatch = findViewById(R.id.tvMatch)
        tvShield = findViewById(R.id.tvShield)
        pageKeypad = findViewById(R.id.pageKeypad)
        pageRecents = findViewById(R.id.pageRecents)
        pageBlocking = findViewById(R.id.pageBlocking)
        tvRecentsEmpty = findViewById(R.id.tvRecentsEmpty)
        pageContacts = findViewById(R.id.pageContacts)

        setupKeypad()
        setupRecents()
        setupContacts()
        setupBlocking()

        findViewById<Button>(R.id.tabKeypad).setOnClickListener { show(pageKeypad) }
        findViewById<Button>(R.id.tabRecents).setOnClickListener { show(pageRecents); loadRecents() }
        findViewById<Button>(R.id.tabContacts).setOnClickListener { show(pageContacts); loadContacts() }
        findViewById<Button>(R.id.tabBlocking).setOnClickListener { show(pageBlocking); refreshBlocking() }

        handleIntent(intent)
        askPermissions()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
    }

    private fun handleIntent(i: Intent?) {
        val data = i?.data
        if (data?.scheme == "tel") {
            setNumber(data.schemeSpecificPart ?: "")
            show(pageKeypad)
        }
        if (i?.getBooleanExtra(EXTRA_ADD_CALL, false) == true) {
            setNumber("")
            show(pageKeypad)
            toast("Dial the second number. The first call will be put on hold.")
        }
    }

    private fun show(page: View) {
        for (p in listOf(pageKeypad, pageRecents, pageContacts, pageBlocking)) {
            p.visibility = if (p == page) View.VISIBLE else View.GONE
        }
    }

    private fun refreshAll() {
        updateShield()
        if (pageRecents.visibility == View.VISIBLE) loadRecents()
        if (pageContacts.visibility == View.VISIBLE) loadContacts()
        if (pageBlocking.visibility == View.VISIBLE) refreshBlocking()
    }

    // ======================= permissions / roles =======================

    private fun askPermissions() {
        val perms = mutableListOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.GET_ACCOUNTS,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
        else if (!isDefaultDialer() && !isScreener()) {
            show(pageBlocking)
            refreshBlocking()
        }
    }

    private fun roleManager() = getSystemService(RoleManager::class.java)
    private fun isDefaultDialer() = roleManager().isRoleHeld(RoleManager.ROLE_DIALER)
    private fun isScreener() = roleManager().isRoleHeld(RoleManager.ROLE_CALL_SCREENING)

    private fun requestRole(role: String) {
        val rm = roleManager()
        if (rm.isRoleAvailable(role) && !rm.isRoleHeld(role)) {
            roleLauncher.launch(rm.createRequestRoleIntent(role))
        }
    }

    private fun updateShield() {
        tvShield.text = when {
            isDefaultDialer() -> "🛡 Spam protection ON  ·  ${BlockRules.totalBlocked(this)} calls blocked"
            isScreener() -> "🛡 Spam protection ON (blocker mode)  ·  ${BlockRules.totalBlocked(this)} blocked"
            else -> "⚠ Spam protection OFF — open the Blocking tab"
        }
    }

    // ======================= keypad =======================

    private fun setupKeypad() {
        Keypad.build(
            findViewById<GridLayout>(R.id.gridKeypad), 72,
            ContextCompat.getColor(this, R.color.key_bg), 0xFF263238.toInt(),
            onKey = { c -> append(c) },
            onLongKey = { c -> if (c == '0') { append('+'); true } else false }
        )
        findViewById<Button>(R.id.btnBackspace).apply {
            setOnClickListener { if (number.isNotEmpty()) setNumber(number.dropLast(1).toString()) }
            setOnLongClickListener { setNumber(""); true }
        }
        findViewById<Button>(R.id.btnCall).setOnClickListener { callTyped() }
    }

    private fun append(c: Char) {
        setNumber(number.toString() + c)
        val s = number.toString()
        // Like Samsung: *#06# and *#*#…#*#* work instantly without pressing Call.
        if (SpecialCodes.isInstant(s)) runSpecial(s)
    }

    private fun setNumber(s: String) {
        number = StringBuilder(s)
        tvNumber.text = s
        val contact = if (s.length >= 3 && !SpecialCodes.isMmi(s)) BlockRules.contactName(this, s) else null
        tvMatch.setOnClickListener(null)
        tvMatch.text = when {
            s.length < 3 || SpecialCodes.isMmi(s) -> ""
            contact != null -> contact
            else -> {
                // Unknown number: offer to save it right here.
                tvMatch.setOnClickListener { newContact(number.toString()) }
                (CallerId.saved(this, s)?.let { "$it (registered name)\n" } ?: "") + "➕ Add to contacts"
            }
        }
    }

    private fun callTyped() {
        val s = number.toString().trim()
        if (s.isEmpty()) {
            // Like most phones: empty Call button fills the last dialled number.
            lastOutgoing()?.let { setNumber(it) }
            return
        }
        if (SpecialCodes.isMmi(s)) runSpecial(s) else placeCall(s)
    }

    private fun runSpecial(s: String) {
        when (val r = SpecialCodes.run(this, s)) {
            is SpecialCodes.Result.Handled -> { setNumber(""); r.message?.let { toast(it) } }
            is SpecialCodes.Result.Refused -> {
                AlertDialog.Builder(this).setTitle("Not allowed").setMessage(r.message)
                    .setPositiveButton("OK", null).show()
                setNumber("")
            }
            is SpecialCodes.Result.Imei -> { setNumber(""); showImei(r.lines) }
            is SpecialCodes.Result.Ussd -> { setNumber(""); runUssd(r.code) }
            SpecialCodes.Result.PlaceAsCall -> { placeCall(s); setNumber("") }
            SpecialCodes.Result.NotSpecial -> placeCall(s)
        }
    }

    // ======================= USSD (*123#, *333# …) =======================

    /** Asks which SIM (if two are active), then sends the USSD code on that SIM. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun runUssd(code: String) {
        val needed = listOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            permLauncher.launch(needed.toTypedArray())
            toast("Allow the permissions, then type the code again.")
            return
        }
        val subs = try {
            getSystemService(android.telephony.SubscriptionManager::class.java)
                ?.activeSubscriptionInfoList.orEmpty()
        } catch (_: Exception) { emptyList() }

        if (subs.size > 1) {
            val labels = subs.map { "SIM ${it.simSlotIndex + 1}  ·  ${it.carrierName ?: it.displayName}" }
            AlertDialog.Builder(this)
                .setTitle("Send $code using")
                .setItems(labels.toTypedArray()) { _, which ->
                    sendUssd(code, subs[which].subscriptionId, labels[which])
                }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            val s = subs.firstOrNull()
            val label = s?.let { "SIM ${it.simSlotIndex + 1}  ·  ${it.carrierName ?: it.displayName}" } ?: "SIM"
            sendUssd(code, s?.subscriptionId ?: android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID, label)
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun sendUssd(code: String, subId: Int, simLabel: String) {
        val base = getSystemService(android.telephony.TelephonyManager::class.java)
        val tm = if (subId != android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID)
            base.createForSubscriptionId(subId) else base

        val waiting = AlertDialog.Builder(this)
            .setTitle(code)
            .setMessage("Sending on $simLabel…\nPlease wait for the operator's reply.")
            .setCancelable(true)
            .show()

        val callback = object : android.telephony.TelephonyManager.UssdResponseCallback() {
            override fun onReceiveUssdResponse(
                telephonyManager: android.telephony.TelephonyManager,
                request: String, response: CharSequence
            ) {
                waiting.dismiss()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("$code  ·  $simLabel")
                    .setMessage(response)
                    .setPositiveButton("OK", null)
                    .show()
            }

            override fun onReceiveUssdResponseFailed(
                telephonyManager: android.telephony.TelephonyManager,
                request: String, failureCode: Int
            ) {
                waiting.dismiss()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Operator did not accept $code")
                    .setMessage(
                        "$simLabel replied with an error.\n\n" +
                            "• Check the code is right for this SIM's operator:\n" +
                            "   Jio: *333#   Airtel: *123#   Vi: *199#   BSNL: *123#\n" +
                            "• Make sure the SIM has network signal (not airplane mode).\n" +
                            "• Menu-type codes (with options to choose) may need \"Try as call\"."
                    )
                    .setPositiveButton("OK", null)
                    .setNeutralButton("Try as call") { _, _ -> placeCall(code) }
                    .show()
            }
        }
        try {
            tm.sendUssdRequest(code, callback, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (e: Exception) {
            waiting.dismiss()
            toast("Could not send code: ${e.message}")
        }
    }

    /** *#06# result: show the IMEI(s), or open About phone where Samsung lists them. */
    private fun showImei(lines: List<String>) {
        val openAbout = {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS))
            } catch (_: Exception) {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            }
        }
        if (lines.isNotEmpty()) {
            val text = lines.joinToString("\n")
            AlertDialog.Builder(this)
                .setTitle("IMEI")
                .setMessage(text)
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy") { _, _ ->
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("IMEI", text))
                    toast("IMEI copied")
                }
                .show()
        } else {
            AlertDialog.Builder(this)
                .setTitle("IMEI")
                .setMessage(
                    "Android only lets the phone's built-in app read the IMEI directly.\n\n" +
                        "Tap \"Open About phone\" — the IMEI is shown there " +
                        "(Samsung: Settings › About phone › IMEI)."
                )
                .setPositiveButton("Open About phone") { _, _ -> openAbout() }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun placeCall(n: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE)); return
        }
        try {
            getSystemService(TelecomManager::class.java)
                .placeCall(Uri.fromParts("tel", n, null), Bundle())
        } catch (e: Exception) {
            toast("Could not place call: ${e.message}")
        }
    }

    private fun lastOutgoing(): String? = try {
        contentResolver.query(
            CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER),
            "${CallLog.Calls.TYPE} = ${CallLog.Calls.OUTGOING_TYPE}", null,
            "${CallLog.Calls.DATE} DESC"
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) { null }

    // ======================= recents =======================

    private fun setupRecents() {
        recentsAdapter = RecentsAdapter(
            onClick = { placeCall(it.number) },
            onLongClick = { c -> recentMenu(c) }
        )
        findViewById<RecyclerView>(R.id.rvRecents).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = recentsAdapter
        }
    }

    private fun recentMenu(c: RecentCall) {
        if (c.number.isBlank()) return
        val options = arrayOf(
            "📞 Call", "🚫 Block this number", "📋 Copy number", "✏ Edit before call",
            "➕ Save to contacts"
        )
        AlertDialog.Builder(this)
            .setTitle(c.name ?: c.number)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> placeCall(c.number)
                    1 -> {
                        BlockRules.blockNumber(this, c.number)
                        toast("Blocked. This number will not ring again.")
                    }
                    2 -> {
                        getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("number", c.number))
                        toast("Copied")
                    }
                    3 -> { setNumber(c.number); show(pageKeypad) }
                    4 -> newContact(c.number)
                }
            }
            .show()
    }

    private fun loadRecents() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG)
            != PackageManager.PERMISSION_GRANTED
        ) {
            recentsAdapter.items = emptyList()
            tvRecentsEmpty.visibility = View.VISIBLE
            return
        }
        val list = mutableListOf<RecentCall>()
        try {
            contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE,
                    CallLog.Calls.DATE, CallLog.Calls.DURATION
                ),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { cur ->
                while (cur.moveToNext() && list.size < 300) {
                    val num = cur.getString(0) ?: ""
                    list += RecentCall(
                        number = num,
                        // Contact name, or else the registered caller-ID name seen earlier.
                        name = cur.getString(1)?.takeIf { it.isNotBlank() }
                            ?: CallerId.saved(this, num),
                        type = cur.getInt(2),
                        date = cur.getLong(3),
                        duration = cur.getLong(4)
                    )
                }
            }
        } catch (_: Exception) {
        }
        recentsAdapter.items = list
        tvRecentsEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    // ======================= contacts (A–Z) =======================

    private val indexLetters = listOf("★") + ('A'..'Z').map { it.toString() } + listOf("#")

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupContacts() {
        etSearch = findViewById(R.id.etSearch)
        tvContactsInfo = findViewById(R.id.tvContactsInfo)
        rvContacts = findViewById(R.id.rvContacts)
        contactsAdapter = ContactsAdapter { c ->
            ContactSheet.show(this, c, placeCall = { placeCall(it) }, onChanged = { loadContacts() })
        }
        rvContacts.layoutManager = LinearLayoutManager(this)
        rvContacts.adapter = contactsAdapter

        etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { applyContactFilter() }
        })

        findViewById<Button>(R.id.btnAddContact).setOnClickListener { newContact(null) }

        // A–Z side bar: tap or drag a letter to jump to that section.
        val bar = findViewById<LinearLayout>(R.id.indexBar)
        val bubble = findViewById<TextView>(R.id.tvIndexBubble)
        for (l in indexLetters) {
            bar.addView(TextView(this).apply {
                text = l
                textSize = 11f
                gravity = android.view.Gravity.CENTER
                setTextColor(0xFF1E88E5.toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
                )
            })
        }
        bar.setOnTouchListener { v, e ->
            val inner = v.height - v.paddingTop - v.paddingBottom
            if (inner <= 0) return@setOnTouchListener false
            val i = (((e.y - v.paddingTop) / inner) * indexLetters.size).toInt()
                .coerceIn(0, indexLetters.size - 1)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> {
                    bubble.text = indexLetters[i]
                    bubble.visibility = View.VISIBLE
                    jumpToSection(i)
                }
                else -> bubble.visibility = View.GONE
            }
            true
        }
    }

    /** Opens the in-app "New contact" form (asks for contacts permission first). */
    private fun newContact(number: String?) {
        val needed = listOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.GET_ACCOUNTS
        ).filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            permLauncher.launch(needed.toTypedArray())
            toast("Allow Contacts permission, then tap again.")
            return
        }
        ContactEditor.show(this, null, prefillNumber = number) {
            loadContacts()
            setNumber(tvNumber.text.toString()) // refresh the name shown under the keypad
            if (pageRecents.visibility == View.VISIBLE) loadRecents()
        }
    }

    /** Scrolls to the chosen letter, or the next letter that has contacts. */
    private fun jumpToSection(index: Int) {
        val pos = contactsAdapter.sectionPositions
        for (i in index until indexLetters.size) {
            val p = pos[indexLetters[i]] ?: continue
            (rvContacts.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(p, 0)
            return
        }
    }

    private fun loadContacts() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            tvContactsInfo.text = "Allow Contacts permission to see your contacts."
            permLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            return
        }
        tvContactsInfo.text = "Loading…"
        Thread {
            val list = ContactsRepo.load(applicationContext)
            runOnUiThread {
                allContacts = list
                applyContactFilter()
            }
        }.start()
    }

    private fun applyContactFilter() {
        val q = etSearch.text.toString().trim()
        val digits = q.filter { it.isDigit() }
        val shown = if (q.isEmpty()) allContacts else allContacts.filter { c ->
            c.name.contains(q, ignoreCase = true) ||
                (digits.length >= 3 && c.numbers.any { it.number.filter { ch -> ch.isDigit() }.contains(digits) })
        }
        contactsAdapter.submit(shown, showFavourites = q.isEmpty())
        val wa = shown.count { it.hasWhatsApp }
        tvContactsInfo.text = when {
            allContacts.isEmpty() -> "No contacts with phone numbers."
            q.isEmpty() -> "${allContacts.size} contacts  ·  $wa on WhatsApp"
            else -> "${shown.size} found"
        }
    }

    // ======================= blocking settings =======================

    private fun setupBlocking() {
        findViewById<Button>(R.id.btnMakeDefault).setOnClickListener {
            requestRole(RoleManager.ROLE_DIALER)
        }
        findViewById<Button>(R.id.btnScreenerOnly).setOnClickListener {
            requestRole(RoleManager.ROLE_CALL_SCREENING)
        }

        fun bindSwitch(id: Int, key: String) {
            val sw = findViewById<SwitchCompat>(id)
            sw.isChecked = BlockRules.isOn(this, key)
            sw.setOnCheckedChangeListener { _, on -> BlockRules.setOn(this, key, on) }
        }
        bindSwitch(R.id.swTelemarketing, BlockRules.KEY_TELEMARKETING)
        bindSwitch(R.id.swInternational, BlockRules.KEY_INTERNATIONAL)
        bindSwitch(R.id.swHidden, BlockRules.KEY_HIDDEN)
        bindSwitch(R.id.swContactsOnly, BlockRules.KEY_CONTACTS_ONLY)

        val etCountry = findViewById<EditText>(R.id.etCountry)
        etCountry.setText(BlockRules.countryCode(this))
        etCountry.setOnFocusChangeListener { _, has ->
            if (!has) BlockRules.setCountryCode(this, etCountry.text.toString())
        }

        val etPrefix = findViewById<EditText>(R.id.etPrefix)
        findViewById<Button>(R.id.btnAddPrefix).setOnClickListener {
            BlockRules.addPrefix(this, etPrefix.text.toString())
            etPrefix.setText("")
            refreshBlocking()
        }
        val etNum = findViewById<EditText>(R.id.etBlockNumber)
        findViewById<Button>(R.id.btnAddNumber).setOnClickListener {
            BlockRules.blockNumber(this, etNum.text.toString())
            etNum.setText("")
            refreshBlocking()
        }
    }

    private fun refreshBlocking() {
        val status = findViewById<TextView>(R.id.tvRoleStatus)
        status.text = when {
            isDefaultDialer() -> "✅ Safe Dialer is your Phone app. Blocking, recording, hold and noise cancel are active."
            isScreener() -> "✅ Blocker mode: Samsung Phone is still used for calls; Safe Dialer silently blocks spam (only numbers not in contacts are checked)."
            else -> "⚠ Not active yet. Tap one of the buttons below."
        }
        findViewById<Button>(R.id.btnMakeDefault).visibility =
            if (isDefaultDialer()) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.btnScreenerOnly).visibility =
            if (isDefaultDialer() || isScreener()) View.GONE else View.VISIBLE

        val sb = StringBuilder("Calls blocked so far: ${BlockRules.totalBlocked(this)}")
        for (r in BlockReason.values()) {
            val n = BlockRules.countFor(this, r)
            if (n > 0) sb.append("\n   • ${r.label}: $n")
        }
        findViewById<TextView>(R.id.tvBlockedCount).text = sb

        fillList(findViewById(R.id.listPrefixes), BlockRules.prefixes(this)) {
            BlockRules.removePrefix(this, it); refreshBlocking()
        }
        fillList(findViewById(R.id.listNumbers), BlockRules.numbers(this)) {
            BlockRules.unblockNumber(this, it); refreshBlocking()
        }
        updateShield()
    }

    private fun fillList(container: LinearLayout, items: List<String>, onRemove: (String) -> Unit) {
        container.removeAllViews()
        for (item in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val tv = TextView(this).apply {
                text = item; textSize = 17f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val btn = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = "Remove"
                setOnClickListener { onRemove(item) }
            }
            row.addView(tv); row.addView(btn)
            container.addView(row)
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
