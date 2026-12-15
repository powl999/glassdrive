package app.glassdrive.phone

import android.app.Activity
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.os.Build
import app.glassdrive.GdApp
import app.glassdrive.util.L

/**
 * Auto start without root: the radio (its Bluetooth, which the phone connects to in the car
 * anyway) is registered once as a companion device. Then the system tells GlassDrive when it comes
 * into range or connects, and lets it start its foreground service from the background
 * ([app.glassdrive.link.RadioPresenceService]).
 */
object RadioPairing {
    const val REQUEST = 41

    private fun cdm(ctx: Context) = ctx.getSystemService(CompanionDeviceManager::class.java)

    fun current(ctx: Context): AssociationInfo? = runCatching { cdm(ctx)?.myAssociations?.firstOrNull() }.getOrNull()

    /** Shows the system picker of nearby Bluetooth devices; Paul picks the car radio. */
    fun associate(act: Activity, done: (String?) -> Unit) {
        val m = cdm(act) ?: return done(null)
        val req = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().build())
            .setSingleDevice(false)
            .build()
        m.associate(req, act.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) {
                runCatching { act.startIntentSenderForResult(intentSender, REQUEST, null, 0, 0, 0) }
                    .onFailure { L.w("pairing", "picker failed", it); done(null) }
            }

            override fun onAssociationCreated(info: AssociationInfo) {
                val mac = info.deviceMacAddress?.toString()?.uppercase() ?: ""
                GdApp.of(act).settings.companionMac = mac
                observe(act, info)
                L.i("pairing", "radio registered (${info.displayName ?: "?"})")
                done(info.displayName?.toString() ?: mac)
            }

            override fun onFailure(error: CharSequence?) {
                L.w("pairing", "association failed: $error")
                done(null)
            }
        })
    }

    /** Asks the system to report presence (Bluetooth connected / in range) of the radio. */
    fun observe(ctx: Context, info: AssociationInfo) {
        val m = cdm(ctx) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 36) m.startObservingDevicePresence(ObservingDevicePresenceRequest.Builder().setAssociationId(info.id).build())
            else @Suppress("DEPRECATION") m.startObservingDevicePresence(info.deviceMacAddress.toString())
        }.onFailure { L.w("pairing", "presence observation failed", it) }
    }

    fun forget(ctx: Context) {
        val m = cdm(ctx) ?: return
        for (a in m.myAssociations) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 36) m.stopObservingDevicePresence(ObservingDevicePresenceRequest.Builder().setAssociationId(a.id).build())
                else @Suppress("DEPRECATION") m.stopObservingDevicePresence(a.deviceMacAddress.toString())
            }
            runCatching { m.disassociate(a.id) }
        }
        GdApp.of(ctx).settings.companionMac = ""
    }
}
