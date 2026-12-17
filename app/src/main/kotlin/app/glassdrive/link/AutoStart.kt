package app.glassdrive.link

import android.app.Activity
import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import app.glassdrive.GdApp
import app.glassdrive.util.L

/** The radio opened us as USB accessory (AOA): start the link over USB. */
class AccessoryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L.i("autostart", "USB accessory attached")
        StreamService.start(this, "usb")
        finish()
    }
}

/**
 * The radio (registered once as companion device over Bluetooth) came into range: the system
 * wakes this service, and companion apps may start a foreground service from the background.
 */
class RadioPresenceService : CompanionDeviceService() {
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        L.i("autostart", "radio presence event ${event.event}")
        when (event.event) {
            DevicePresenceEvent.EVENT_BLE_APPEARED, DevicePresenceEvent.EVENT_BT_CONNECTED -> appeared()
            DevicePresenceEvent.EVENT_BLE_DISAPPEARED, DevicePresenceEvent.EVENT_BT_DISCONNECTED -> disappeared()
        }
    }

    @Deprecated("before Android 16")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT < 36) disappeared()
    }

    /** Car left (ignition off): stop retrying, unless a link is actually running (e.g. over USB). */
    private fun disappeared() {
        L.i("autostart", "radio gone")
        if (Status.state != Status.State.STREAMING) runCatching { StreamService.stop(this) }
    }

    @Deprecated("before Android 16")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT < 36) { L.i("autostart", "radio appeared"); appeared() }
    }

    private fun appeared() {
        if (!GdApp.of(this).settings.autoStart) return
        runCatching { StreamService.start(this, "radio in range") }.onFailure { L.w("autostart", "could not start", it) }
    }
}

/** After a reboot or an update: start the link if auto start is on and a radio is set up. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val s = GdApp.of(ctx).settings
        L.i("autostart", "${intent.action}")
        // Dongle mode starts on its own too: the dongle is always in the car (Issue #34).
        if (s.dongleMode || (s.autoStart && (s.pairCode.isNotEmpty() || s.lanHost.isNotEmpty())))
            runCatching { StreamService.start(ctx, "boot") }.onFailure { L.w("autostart", "boot start refused", it) }
    }
}
