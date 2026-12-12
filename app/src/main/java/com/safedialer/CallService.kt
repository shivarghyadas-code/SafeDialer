package com.safedialer

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/** Android hands every call to this service when Safe Dialer is the default Phone app. */
class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            CallNotification.update(this@CallService)
            CallManager.changed()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            CallerId.nameFor(this@CallService, call) // remember registered name for Recents
            CallManager.changed()
        }
    }

    override fun onCreate() {
        super.onCreate()
        CallManager.service = this
    }

    override fun onDestroy() {
        if (CallManager.service === this) CallManager.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallManager.calls.add(call)
        call.registerCallback(callback)
        CallNotification.update(this)
        try {
            startActivity(
                Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            // If Android refuses (e.g. screen locked), the full-screen notification opens it.
        }
        CallManager.changed()
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callback)
        CallManager.calls.remove(call)
        if (CallManager.calls.isEmpty()) {
            RecordingService.stopRecording()
            NoiseControl.reset(this)
        }
        CallNotification.update(this)
        CallManager.changed()
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        CallManager.audioState = audioState
        CallManager.changed()
    }
}
