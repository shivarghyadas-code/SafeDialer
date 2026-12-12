package com.safedialer

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.telecom.TelecomManager
import android.view.KeyEvent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.GridLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** Full-screen call screen: incoming, outgoing and ongoing calls. */
class InCallActivity : AppCompatActivity() {

    companion object {
        const val ACTION_ANSWER = "com.safedialer.ANSWER"
        private const val MIN_TONE_MS = 200L
    }

    private lateinit var tvName: TextView
    private lateinit var tvNumber: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvBadges: TextView
    private lateinit var tvOther: TextView
    private lateinit var gridControls: GridLayout
    private lateinit var gridDtmf: GridLayout
    private lateinit var tvDtmf: TextView

    // ---- in-call keypad (DTMF) ----
    private val dtmfDigits = StringBuilder()
    private var dtmfForCall: Call? = null   // digits shown belong to this call
    private var toneCall: Call? = null      // call that is playing a tone right now
    private var toneStartedAt = 0L
    private var pressedByTouch = false
    private val stopTone = Runnable {
        try { toneCall?.stopDtmfTone() } catch (_: Exception) { }
        toneCall = null
    }
    private lateinit var rowIncoming: View
    private lateinit var btnEnd: Button
    private lateinit var btnMute: Button
    private lateinit var btnKeypad: Button
    private lateinit var btnSpeaker: Button
    private lateinit var btnHold: Button
    private lateinit var btnRecord: Button
    private lateinit var btnNoise: Button
    private lateinit var btnAddCall: Button
    private lateinit var btnMerge: Button
    private lateinit var btnSwap: Button
    private lateinit var btnBluetooth: Button
    private lateinit var rowSwipe: View
    private lateinit var rowLocked: View
    private lateinit var swipeAnswer: SwipeUpButton
    private lateinit var swipeDecline: SwipeUpButton
    private lateinit var slideAnswer: SlideToAnswerView

    private var lastRinging: Call? = null
    private var volumePresses = 0
    private var showNumber = false

    private val handler = Handler(Looper.getMainLooper())
    private val listener: () -> Unit = { render() }
    private val ticker = object : Runnable {
        override fun run() { updateStatus(); handler.postDelayed(this, 1000) }
    }
    private var finishing = false

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startRecording()
            else toast("Microphone permission is needed to record.")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_in_call)

        tvName = findViewById(R.id.tvName)
        tvNumber = findViewById(R.id.tvNumber)
        tvStatus = findViewById(R.id.tvStatus)
        tvBadges = findViewById(R.id.tvBadges)
        tvOther = findViewById(R.id.tvOther)
        gridControls = findViewById(R.id.gridControls)
        gridDtmf = findViewById(R.id.gridDtmf)
        rowIncoming = findViewById(R.id.rowIncoming)
        btnEnd = findViewById(R.id.btnEnd)
        btnMute = findViewById(R.id.btnMute)
        btnKeypad = findViewById(R.id.btnKeypad)
        btnSpeaker = findViewById(R.id.btnSpeaker)
        btnHold = findViewById(R.id.btnHold)
        btnRecord = findViewById(R.id.btnRecord)
        btnNoise = findViewById(R.id.btnNoise)
        btnAddCall = findViewById(R.id.btnAddCall)
        btnMerge = findViewById(R.id.btnMerge)
        btnSwap = findViewById(R.id.btnSwap)
        btnBluetooth = findViewById(R.id.btnBluetooth)

        tvDtmf = findViewById(R.id.tvDtmf)
        Keypad.build(
            gridDtmf, 64,
            ContextCompat.getColor(this, R.color.ctrl_off), 0xFFFFFFFF.toInt(),
            // A click with no finger-down before it (e.g. TalkBack) still sends a short tone.
            onKey = { c ->
                if (pressedByTouch) {
                    pressedByTouch = false
                } else {
                    dtmfDown(c); dtmfUp()
                }
            },
            onPress = { c -> pressedByTouch = true; dtmfDown(c) },
            onRelease = { _ -> dtmfUp() }
        )

        // ---- incoming: swipe up (unlocked) / slide to answer (locked) ----
        rowSwipe = findViewById(R.id.rowSwipe)
        rowLocked = findViewById(R.id.rowLocked)
        swipeAnswer = findViewById(R.id.swipeAnswer)
        swipeDecline = findViewById(R.id.swipeDecline)
        slideAnswer = findViewById(R.id.slideAnswer)
        swipeAnswer.apply {
            label = "Answer"; icon = "📞"
            circleColor = ContextCompat.getColor(this@InCallActivity, R.color.green)
            onSwiped = { answerRinging() }
        }
        swipeDecline.apply {
            label = "Decline"; icon = "✕"
            circleColor = ContextCompat.getColor(this@InCallActivity, R.color.red)
            onSwiped = { declineRinging() }
        }
        slideAnswer.onAnswered = { answerRinging() }

        // Tap the caller name to reveal / hide the number behind a caller-ID name.
        tvName.setOnClickListener { showNumber = !showNumber; render() }

        findViewById<Button>(R.id.btnBlockDecline).setOnClickListener {
            val call = CallManager.ringing ?: return@setOnClickListener
            val number = CallManager.numberOf(call)
            if (number.isNotBlank()) BlockRules.blockNumber(this, number)
            call.reject(false, null)
            toast("Number blocked. It will not ring again.")
        }

        // ---- ongoing ----
        btnEnd.setOnClickListener { CallManager.primary()?.disconnect() }
        btnMute.setOnClickListener { CallManager.setMuted(!CallManager.isMuted) }
        btnSpeaker.setOnClickListener {
            CallManager.setRoute(
                if (CallManager.route == CallAudioState.ROUTE_SPEAKER)
                    CallAudioState.ROUTE_WIRED_OR_EARPIECE
                else CallAudioState.ROUTE_SPEAKER
            )
        }
        btnBluetooth.setOnClickListener {
            CallManager.setRoute(
                if (CallManager.route == CallAudioState.ROUTE_BLUETOOTH)
                    CallAudioState.ROUTE_WIRED_OR_EARPIECE
                else CallAudioState.ROUTE_BLUETOOTH
            )
        }
        btnKeypad.setOnClickListener {
            gridDtmf.visibility = if (gridDtmf.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            render()
        }
        btnHold.setOnClickListener {
            val call = CallManager.primary() ?: return@setOnClickListener
            if (CallManager.stateOf(call) == Call.STATE_HOLDING) call.unhold() else call.hold()
        }
        btnRecord.setOnClickListener {
            if (RecordingService.isRecording) {
                RecordingService.stopRecording()
                handler.postDelayed({ toast(RecordingService.lastMessage) }, 400)
            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
            ) startRecording()
            else micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        btnNoise.setOnClickListener {
            val on = !NoiseControl.enabled
            NoiseControl.set(this, on)
            if (on) {
                AlertDialog.Builder(this)
                    .setTitle("Noise cancellation ON")
                    .setMessage(
                        "Extra noise suppression is switched on for this call.\n\n" +
                            "Tip for Samsung: for even stronger noise cancellation, swipe " +
                            "down from the top of the screen during the call, tap " +
                            "\"Mic mode\" and choose \"Voice focus\"."
                    )
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
        btnAddCall.setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_ADD_CALL, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        btnMerge.setOnClickListener {
            val active = CallManager.active
            val other = CallManager.held.firstOrNull()
            when {
                active != null && other != null -> active.conference(other)
                active != null -> active.mergeConference()
            }
        }
        btnSwap.setOnClickListener {
            val active = CallManager.active
            val other = CallManager.held.firstOrNull() ?: return@setOnClickListener
            active?.hold()
            other.unhold()
        }

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == ACTION_ANSWER) answerRinging()
    }

    private fun answerRinging() {
        CallManager.ringing?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    private fun declineRinging() {
        CallManager.ringing?.reject(false, null)
    }

    private fun isLocked(): Boolean =
        getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /**
     * Volume buttons while ringing (like iPhone):
     * 1st press = silence the ringtone, 2nd press = decline the call.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val isVolume = keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (isVolume && CallManager.ringing != null) {
            if (event.repeatCount == 0) {
                volumePresses++
                if (volumePresses == 1) {
                    try {
                        getSystemService(TelecomManager::class.java).silenceRinger()
                    } catch (_: Exception) {
                    }
                    toast("Silenced. Press again to decline.")
                } else {
                    declineRinging()
                }
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStart() {
        super.onStart()
        CallManager.addListener(listener)
        render()
        handler.post(ticker)
    }

    override fun onStop() {
        CallManager.removeListener(listener)
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(stopTone)
        stopTone.run()
        super.onStop()
    }

    private fun startRecording() {
        val call = CallManager.primary() ?: return
        RecordingService.start(this, CallManager.numberOf(call))
        handler.postDelayed({ toast(RecordingService.lastMessage); render() }, 700)
    }

    /**
     * Finger down on a key: send the tone to the other person and show the digit.
     * The tone keeps playing until the finger is lifted (like Samsung's dialer),
     * so the network always gets a long-enough tone. Only one tone at a time:
     * a new key first stops the previous tone, so fast typing never loses a digit.
     */
    private fun dtmfDown(c: Char) {
        val call = CallManager.active ?: CallManager.primary() ?: return
        handler.removeCallbacks(stopTone)
        if (toneCall != null) stopTone.run()

        try {
            call.playDtmfTone(c)
            toneCall = call
            toneStartedAt = SystemClock.uptimeMillis()
        } catch (_: Exception) {
        }
        // Safety: never leave a tone stuck on if the finger-up is lost.
        handler.postDelayed(stopTone, 5000)

        if (dtmfForCall !== call) { dtmfDigits.clear(); dtmfForCall = call }
        dtmfDigits.append(c)
        tvDtmf.text = dtmfDigits.toString()
        gridDtmf.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** Finger up: stop the tone, but let it last at least MIN_TONE_MS in total. */
    private fun dtmfUp() {
        if (toneCall == null) return
        handler.removeCallbacks(stopTone)
        val played = SystemClock.uptimeMillis() - toneStartedAt
        handler.postDelayed(stopTone, (MIN_TONE_MS - played).coerceAtLeast(0))
    }

    private fun setOn(b: Button, on: Boolean) {
        b.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (on) R.color.ctrl_on else R.color.ctrl_off)
        )
    }

    private fun render() {
        val call = CallManager.primary()
        if (call == null || CallManager.calls.isEmpty()) {
            tvStatus.text = "Call ended"
            if (!finishing) {
                finishing = true
                handler.postDelayed({ if (CallManager.calls.isEmpty()) finishAndRemoveTask() else finishing = false }, 1200)
            }
            return
        }
        finishing = false

        val number = CallManager.numberOf(call)
        val contact = BlockRules.contactName(this, number)
        // Unknown number → show the name it is registered to (network caller ID).
        val registered = if (contact == null) CallerId.nameFor(this, call) else null
        when {
            call.details.hasProperty(Call.Details.PROPERTY_CONFERENCE) -> {
                tvName.text = "Conference call"; tvNumber.text = ""
            }
            contact != null -> {
                tvName.text = contact; tvNumber.text = number
            }
            registered != null -> {
                tvName.text = registered
                tvNumber.text = if (showNumber) "$number  ·  not in contacts"
                else "Registered name  ·  tap name to see number"
            }
            number.isNotEmpty() -> { tvName.text = number; tvNumber.text = "Not in contacts" }
            else -> { tvName.text = "Private number"; tvNumber.text = "" }
        }
        updateStatus()

        val badges = mutableListOf<String>()
        if (RecordingService.isRecording) badges += "⏺ Recording"
        if (NoiseControl.enabled) badges += "🎧 Noise cancel on"
        if (CallManager.isMuted) badges += "🔇 Muted"
        tvBadges.text = badges.joinToString("   ")

        val other = CallManager.secondary()
        tvOther.text = other?.let {
            val n = CallManager.numberOf(it)
            "On hold: " + (BlockRules.contactName(this, n) ?: CallerId.nameFor(this, it) ?: n)
        } ?: ""

        val state = CallManager.stateOf(call)
        val ringing = state == Call.STATE_RINGING
        rowIncoming.visibility = if (ringing) View.VISIBLE else View.GONE
        if (ringing) {
            if (lastRinging !== call) {
                // New incoming call → fresh gestures, volume count reset.
                lastRinging = call
                volumePresses = 0
                showNumber = false
                swipeAnswer.reset(); swipeDecline.reset(); slideAnswer.reset()
            }
            updateLockUi()
        } else {
            lastRinging = null
        }
        btnEnd.visibility = if (ringing) View.GONE else View.VISIBLE
        gridControls.visibility = if (ringing) View.GONE else View.VISIBLE
        if (ringing) gridDtmf.visibility = View.GONE

        val canHold = call.details.can(Call.Details.CAPABILITY_HOLD) ||
            call.details.can(Call.Details.CAPABILITY_SUPPORT_HOLD) ||
            state == Call.STATE_HOLDING
        btnHold.isEnabled = canHold
        btnHold.text = if (state == Call.STATE_HOLDING) "▶\nResume" else "⏸\nHold"
        setOn(btnHold, state == Call.STATE_HOLDING)

        setOn(btnMute, CallManager.isMuted)
        setOn(btnSpeaker, CallManager.route == CallAudioState.ROUTE_SPEAKER)
        setOn(btnBluetooth, CallManager.route == CallAudioState.ROUTE_BLUETOOTH)
        btnBluetooth.visibility = if (CallManager.hasBluetooth) View.VISIBLE else View.GONE
        setOn(btnKeypad, gridDtmf.visibility == View.VISIBLE)
        setOn(btnRecord, RecordingService.isRecording)
        btnRecord.text = if (RecordingService.isRecording) "⏹\nStop rec" else "⏺\nRecord"
        setOn(btnNoise, NoiseControl.enabled)

        val two = other != null
        btnMerge.isEnabled = two || call.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE)
        btnSwap.isEnabled = two && CallManager.held.isNotEmpty()
        // Hide the big grid while the DTMF keypad is open, to keep it simple.
        gridControls.visibility =
            if (ringing || gridDtmf.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        // Digits typed on the keypad show above it while it is open.
        if (dtmfForCall != null && dtmfForCall !== CallManager.active && dtmfForCall !== call) {
            dtmfDigits.clear(); dtmfForCall = null   // that call is over → start fresh
        }
        tvDtmf.text = dtmfDigits.toString()
        tvDtmf.visibility = if (gridDtmf.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        if (gridDtmf.visibility == View.VISIBLE) {
            btnEnd.text = "Hide keypad"
            btnEnd.setOnClickListener { gridDtmf.visibility = View.GONE; render() }
        } else {
            btnEnd.text = "End call"
            btnEnd.setOnClickListener { CallManager.primary()?.disconnect() }
        }
    }

    /** Locked → slide to answer. Unlocked → swipe-up Answer / Decline. */
    private fun updateLockUi() {
        val locked = isLocked()
        rowLocked.visibility = if (locked) View.VISIBLE else View.GONE
        rowSwipe.visibility = if (locked) View.GONE else View.VISIBLE
    }

    private fun updateStatus() {
        val call = CallManager.primary() ?: return
        // The phone may be unlocked while it rings: switch the answer style live.
        if (CallManager.stateOf(call) == Call.STATE_RINGING) updateLockUi()
        tvStatus.text = when (CallManager.stateOf(call)) {
            Call.STATE_RINGING -> "Incoming call…"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"
            Call.STATE_HOLDING -> "On hold"
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Call ended"
            Call.STATE_ACTIVE -> {
                val start = call.details.connectTimeMillis
                if (start > 0) {
                    val secs = (System.currentTimeMillis() - start) / 1000
                    String.format("%02d:%02d", secs / 60, secs % 60)
                } else "Connected"
            }
            else -> ""
        }
    }

    private fun toast(msg: String) {
        if (msg.isNotBlank()) Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }
}
