package app.glassdrive.phone

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as SysSettings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.widget.EditText
import android.widget.Toast
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.notify.NotifyListener
import app.glassdrive.ui.GlassDrawable
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import app.glassdrive.ui.dpf

/** One thing GlassDrive needs from the phone, with the reason shown to Paul and the way to fix it. */
class Perm(val icon: Int, val title: String, val why: String, val ok: Boolean, val fix: () -> Unit)

/** The permission checklist of the phone screen. Nothing here is needed for root, all is standard Android. */
object PhoneSetup {
    fun perms(a: Activity): List<Perm> {
        val l = ArrayList<Perm>()
        if (Build.VERSION.SDK_INT >= 33) l += Perm(R.drawable.gd_bell, "Status-Benachrichtigung",
            "Android verlangt sie für den Dienst, der das Bild ans Radio schickt.", granted(a, Manifest.permission.POST_NOTIFICATIONS)) {
            a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (Build.VERSION.SDK_INT >= 33) l += Perm(R.drawable.gd_wifi, "Geräte in der Nähe",
            "Für Wi-Fi Direct: Das Handy tritt dem Funknetz des Radios bei, ohne dein WLAN zu verlassen.", granted(a, Manifest.permission.NEARBY_WIFI_DEVICES)) {
            a.requestPermissions(arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES), 2)
        }
        l += Perm(R.drawable.gd_messages, "Benachrichtigungszugriff",
            "Damit Nachrichten als Banner im Auto erscheinen und Musik-Apps (z. B. Melo) gesteuert werden können. Nichts verlässt Handy und Radio.",
            listenerGranted(a)) { openListenerSettings(a) }
        l += Perm(R.drawable.gd_battery, "Akku-Optimierung aus",
            "Sonst kann Android die Verbindung während der Fahrt beenden.", ignoringBattery(a)) {
            runCatching { a.startActivity(Intent(SysSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${a.packageName}"))) }
                .onFailure { a.startActivity(Intent(SysSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        l += Perm(R.drawable.gd_mic, "Über anderen Apps einblenden",
            "Erlaubt GlassDrive, den Sprachassistenten zu starten, während das Handy in der Hosentasche liegt. Ohne diese Erlaubnis blockiert Android den Start aus dem Hintergrund (getestet: BAL_BLOCK).",
            SysSettings.canDrawOverlays(a)) { openOverlaySettings(a) }
        return l
    }

    fun allOk(a: Activity) = perms(a).all { it.ok }

    private fun granted(a: Activity, p: String) = a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun listenerGranted(a: Activity): Boolean =
        a.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(ComponentName(a, NotifyListener::class.java))

    private fun openListenerSettings(a: Activity) {
        val cn = ComponentName(a, NotifyListener::class.java).flattenToString()
        val detail = Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(SysSettings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn)
        runCatching { a.startActivity(detail) }.onFailure { a.startActivity(Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        Toast.makeText(a, "„GlassDrive“ einschalten. Android warnt allgemein vor diesem Zugriff; GlassDrive zeigt Nachrichten nur im Auto.", Toast.LENGTH_LONG).show()
    }

    private fun openOverlaySettings(a: Activity) {
        runCatching { a.startActivity(Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${a.packageName}"))) }
            .onFailure { a.startActivity(Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
        Toast.makeText(a, "„Über anderen Apps einblenden“ für GlassDrive erlauben — ohne diese Erlaubnis kann Android den Assistenten nicht aus dem Hintergrund starten.", Toast.LENGTH_LONG).show()
    }

    private fun ignoringBattery(a: Activity) = a.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(a.packageName)

    /** Text field on phone glass. */
    fun field(a: Activity, value: String, hint: String, type: Int = InputType.TYPE_CLASS_TEXT, changed: (String) -> Unit): EditText = EditText(a).apply {
        setText(value)
        this.hint = hint
        inputType = type
        isSingleLine = true
        setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.Type.BODY.sizeSp)
        typeface = Theme.font(context, 500)
        val p = Theme.palette(context)
        setTextColor(p.textPrimary); setHintTextColor(p.textTertiary)
        minHeight = a.dp(Tokens.Touch.MIN)
        setPadding(a.dp(Space.M), 0, a.dp(Space.M), 0)
        background = GlassDrawable(a.dpf(Tokens.Radius.M), resources.displayMetrics.density, GlassDrawable.Tone.STRONG, car = false)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { changed(s?.toString() ?: "") }
        })
    }
}
