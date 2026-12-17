package app.glassdrive.phone

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import app.glassdrive.util.L

/**
 * Phone calls for the car screen (Paul 17.12.: "mach es möglich zu telefonieren"): the call itself
 * runs in the phone's dialer (audio over Bluetooth to the car), GlassDrive starts, answers and ends
 * it and shows who calls. Never logs numbers or names.
 */
object CallState {
    enum class Phase { IDLE, RINGING, ACTIVE }

    @Volatile var phase = Phase.IDLE; private set
    /** Contact name or number of the current call ("" = unknown). RAM only. */
    @Volatile var who = ""; private set
    @Volatile var since = 0L; private set
    private val listeners = ArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var ctx: Context? = null
    private var started = false
    @Suppress("DEPRECATION") private var listener: PhoneStateListener? = null

    /** Safety net while a call shows: the real state, in case an event got lost. */
    @Suppress("DEPRECATION")
    fun poll() {
        val tm = ctx?.getSystemService(TelephonyManager::class.java) ?: return
        runCatching { tm.callState }.getOrNull()?.let { update(it, null) }
    }

    fun observe(l: () -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    @Suppress("DEPRECATION")
    fun start(c: Context) {
        if (started) return
        ctx = c.applicationContext
        val tm = c.getSystemService(TelephonyManager::class.java) ?: return
        runCatching {
            // the old listener still hands over the number (with READ_CALL_LOG); the new callback does not
            // held here: telephony keeps only a weak reference, a collected listener misses the call's end
            listener = object : PhoneStateListener(java.util.concurrent.Executor { main.post(it) }) {
                override fun onCallStateChanged(state: Int, number: String?) = update(state, number)
            }
            tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            started = true
        }.onFailure { L.w("call", "no call state: ${it.javaClass.simpleName}") }
    }

    private fun update(state: Int, number: String?) {
        val p = when (state) {
            TelephonyManager.CALL_STATE_RINGING -> Phase.RINGING
            TelephonyManager.CALL_STATE_OFFHOOK -> Phase.ACTIVE
            else -> Phase.IDLE
        }
        if (p == phase && number.isNullOrEmpty()) return
        if (p != phase) since = SystemClock.elapsedRealtime()
        phase = p
        if (!number.isNullOrEmpty()) who = nameOf(number) ?: number
        if (p == Phase.IDLE) who = ""
        L.i("call", "phase $p")
        listeners.toList().forEach { it() }
    }

    private fun nameOf(number: String): String? = runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        ctx!!.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    @SuppressLint("MissingPermission")
    fun call(c: Context, number: String) {
        runCatching { c.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), null) }
            .onFailure { L.w("call", "call failed: ${it.javaClass.simpleName}") }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun answer(c: Context) = runCatching { c.getSystemService(TelecomManager::class.java).acceptRingingCall() }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun hangUp(c: Context) = runCatching { c.getSystemService(TelecomManager::class.java).endCall() }

    fun muted(c: Context) = c.getSystemService(AudioManager::class.java).isMicrophoneMute
    fun toggleMute(c: Context) { val am = c.getSystemService(AudioManager::class.java); am.isMicrophoneMute = !am.isMicrophoneMute }
}
