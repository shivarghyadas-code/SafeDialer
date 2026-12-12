package com.safedialer

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState

/** Holds the live calls and lets the screens listen for changes. */
object CallManager {
    val calls = mutableListOf<Call>()
    var service: CallService? = null
    var audioState: CallAudioState? = null

    private val listeners = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun changed() { main.post { listeners.toList().forEach { it() } } }

    fun stateOf(call: Call): Int =
        if (Build.VERSION.SDK_INT >= 31) call.details.state
        else @Suppress("DEPRECATION") call.state

    fun numberOf(call: Call): String = call.details.handle?.schemeSpecificPart ?: ""

    val ringing: Call? get() = calls.firstOrNull { stateOf(it) == Call.STATE_RINGING }
    val active: Call? get() = calls.firstOrNull { stateOf(it) == Call.STATE_ACTIVE }
    val held: List<Call> get() = calls.filter { stateOf(it) == Call.STATE_HOLDING }

    /** The call the screen should focus on. */
    fun primary(): Call? =
        ringing
            ?: calls.firstOrNull {
                stateOf(it) in setOf(
                    Call.STATE_DIALING, Call.STATE_CONNECTING,
                    Call.STATE_SELECT_PHONE_ACCOUNT, Call.STATE_ACTIVE
                )
            }
            ?: held.firstOrNull()
            ?: calls.lastOrNull()

    /** Another call besides the primary (e.g. one on hold). */
    fun secondary(): Call? {
        val p = primary()
        return calls.firstOrNull { it != p && stateOf(it) != Call.STATE_DISCONNECTED }
    }

    // ---- audio controls (go through the InCallService) ----
    val isMuted get() = audioState?.isMuted == true
    val route get() = audioState?.route ?: CallAudioState.ROUTE_EARPIECE
    val hasBluetooth get() =
        ((audioState?.supportedRouteMask ?: 0) and CallAudioState.ROUTE_BLUETOOTH) != 0

    fun setMuted(on: Boolean) { service?.setMuted(on) }

    @Suppress("DEPRECATION")
    fun setRoute(route: Int) { service?.setAudioRoute(route) }
}
