package app.glassdrive

import android.content.Context
import android.content.SharedPreferences

/** All user settings in one place (SharedPreferences "gd"). Listeners get the changed key. */
class Settings(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("gd", Context.MODE_PRIVATE)
    private val listeners = mutableListOf<(String) -> Unit>()
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key != null) listeners.toList().forEach { it(key) } }

    init { p.registerOnSharedPreferenceChangeListener(prefListener) }

    fun observe(l: (String) -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    /** Pairing code shown by the radio (12 chars, normalised), empty = not paired. */
    var pairCode: String
        get() = p.getString(K_CODE, "") ?: ""
        set(v) = p.edit().putString(K_CODE, v).apply()

    /** Accent colour (Paul 17.12.: "Aussehen mehr einstellbar"): blue | teal | green | purple | orange | pink */
    var accent: String
        get() = p.getString("accent", "blue") ?: "blue"
        set(v) = p.edit().putString("accent", v).apply()

    /** Rail top: clock size big | small, weather on/off, date on/off. */
    var clockBig: Boolean
        get() = p.getBoolean("clockBig", true)
        set(v) = p.edit().putBoolean("clockBig", v).apply()
    var showWeather: Boolean
        get() = p.getBoolean("showWeather", true)
        set(v) = p.edit().putBoolean("showWeather", v).apply()
    var showDate: Boolean
        get() = p.getBoolean("showDate", true)
        set(v) = p.edit().putBoolean("showDate", v).apply()

    /** Voice assistant on the mic button: google (Google app / Gemini) | claude (Claude voice, beside the map). */
    var assistant: String
        get() = p.getString("assistant", "google") ?: "google"
        set(v) = p.edit().putString("assistant", v).apply()

    /** Music card beside the map on the start page: on | off (nav button toggles it too). */
    var homeCard: String
        get() = p.getString("homeCard", "on") ?: "on"
        set(v) = p.edit().putString("homeCard", v).apply()

    /** auto | p2p | lan | usb */
    var transport: String
        get() = p.getString(K_TRANSPORT, "auto") ?: "auto"
        set(v) = p.edit().putString(K_TRANSPORT, v).apply()

    /** Radio address for the WLAN transport (radio hotspot, same WLAN, or 127.0.0.1 via adb). */
    var lanHost: String
        get() = p.getString(K_LAN_HOST, "") ?: ""
        set(v) = p.edit().putString(K_LAN_HOST, v).apply()

    var lanPort: Int
        get() = p.getInt(K_LAN_PORT, 47800)
        set(v) = p.edit().putInt(K_LAN_PORT, v).apply()

    /** Start the link by itself (radio in range, boot). */
    var autoStart: Boolean
        get() = p.getBoolean(K_AUTOSTART, true)
        set(v) = p.edit().putBoolean(K_AUTOSTART, v).apply()

    /** auto | off | reduced | full */
    var effects: String
        get() = p.getString(K_EFFECTS, "auto") ?: "auto"
        set(v) = p.edit().putString(K_EFFECTS, v).apply()

    /** auto | light | dark */
    var theme: String
        get() = p.getString(K_THEME, "auto") ?: "auto"
        set(v) = p.edit().putString(K_THEME, v).apply()

    /** Notification content for apps without their own setting: none | sender | full. Default sender (app + sender). */
    var notifyDefault: String
        get() = p.getString(K_NOTIFY_DEFAULT, "sender") ?: "sender"
        set(v) = p.edit().putString(K_NOTIFY_DEFAULT, v).apply()

    /** Where the side column (media card on the start page) sits: right | left. */
    var mediaSide: String
        get() = p.getString(K_MEDIA_SIDE, "right") ?: "right"
        set(v) = p.edit().putString(K_MEDIA_SIDE, v).apply()

    /** Side column width: s | m | l (Paul 17.12.: more to customise). */
    var sideSize: String
        get() = p.getString(K_SIDE_SIZE, "m") ?: "m"
        set(v) = p.edit().putString(K_SIDE_SIZE, v).apply()

    /** Phone apps on the car screen: next to the map (split) or full width (full). */
    var appLayout: String
        get() = p.getString(K_APP_LAYOUT, "split") ?: "split"
        set(v) = p.edit().putString(K_APP_LAYOUT, v).apply()

    /** Tap on the music card: open the music app next to the map (split) or GlassDrive's music page (page). */
    /** The navigation app in the map's place (Google Maps, Blitzer.de, Waze ...): Paul 17.12. */
    var navApp: String
        get() = p.getString(K_NAV_APP, "com.google.android.apps.maps") ?: "com.google.android.apps.maps"
        set(v) = p.edit().putString(K_NAV_APP, v).apply()

    /** Apps last opened on the car screen, newest first (rail, Paul 17.12.). */
    /** The nav app used before [navApp] (rail swap button). */
    var prevNavApp: String
        get() = p.getString("prevNavApp", "") ?: ""
        set(v) = p.edit().putString("prevNavApp", v).apply()

    var recentApps: List<String>
        get() = p.getString(K_RECENT_APPS, "")!!.split(",").filter { it.isNotBlank() }
        set(v) = p.edit().putString(K_RECENT_APPS, v.joinToString(",")).apply()

    var musicTap: String
        get() = p.getString(K_MUSIC_TAP, "split") ?: "split"
        set(v) = p.edit().putString(K_MUSIC_TAP, v).apply()

    /** Per-app notification content: none | sender | full; falls back to [notifyDefault]. */
    fun notifyLevel(pkg: String): String = p.getString("notify.$pkg", null) ?: notifyDefault
    fun setNotifyLevel(pkg: String, level: String) = p.edit().putString("notify.$pkg", level).apply()

    /** Show message text even while driving (explicit opt-in, default off). */
    var textWhileDriving: Boolean
        get() = p.getBoolean(K_TEXT_DRIVING, false)
        set(v) = p.edit().putBoolean(K_TEXT_DRIVING, v).apply()

    /** Connect over the Carlinkit dongle at the radio (Handy → Dongle → Radio), replacing wireless
     *  Android Auto. Google's Android Auto must be off while it is on — the guard switches it
     *  through Shizuku when available (Issue #34, Paul 17.12.). */
    var dongleMode: Boolean
        get() = p.getBoolean(K_DONGLE, false)
        set(v) = p.edit().putBoolean(K_DONGLE, v).apply()

    /** Home grid: favourites in order, hidden entries (entry ids). */
    var favorites: List<String>
        get() = (p.getString(K_FAVS, null) ?: DEFAULT_FAVS).split(',').filter { it.isNotEmpty() }
        set(v) = p.edit().putString(K_FAVS, v.joinToString(",")).apply()

    var hidden: Set<String>
        get() = (p.getString(K_HIDDEN, "") ?: "").split(',').filter { it.isNotEmpty() }.toSet()
        set(v) = p.edit().putString(K_HIDDEN, v.joinToString(",")).apply()

    /** Own icon for a grid entry: name of a gd_* drawable (without prefix), empty = the app's icon. */
    fun customIcon(id: String): String = p.getString("icon.$id", "") ?: ""
    fun setCustomIcon(id: String, name: String) = p.edit().apply { if (name.isEmpty()) remove("icon.$id") else putString("icon.$id", name) }.apply()

    /** Media app GlassDrive last controlled (to resume it). */
    var lastMediaPackage: String
        get() = p.getString(K_LAST_MEDIA, "") ?: ""
        set(v) = p.edit().putString(K_LAST_MEDIA, v).apply()

    /** Apps that ever had the active media session: the music apps Paul really uses (music card). */
    var playedMedia: Set<String>
        get() = p.getStringSet("playedMedia", emptySet())?.toSet() ?: emptySet()
        set(v) = p.edit().putStringSet("playedMedia", v).apply()

    /** Bluetooth MAC of the radio registered as companion device (auto start), empty = none. */
    var companionMac: String
        get() = p.getString(K_COMPANION, "") ?: ""
        set(v) = p.edit().putString(K_COMPANION, v).apply()

    companion object {
        const val K_CODE = "pairCode"; const val K_TRANSPORT = "transport"; const val K_LAN_HOST = "lanHost"
        const val K_LAN_PORT = "lanPort"; const val K_AUTOSTART = "autoStart"; const val K_EFFECTS = "effects"
        const val K_THEME = "theme"; const val K_TEXT_DRIVING = "textWhileDriving"; const val K_FAVS = "favorites"
        const val K_HIDDEN = "hidden"; const val K_LAST_MEDIA = "lastMedia"; const val K_COMPANION = "companionMac"
        const val K_NOTIFY_DEFAULT = "notifyDefault"; const val K_MEDIA_SIDE = "mediaSide"; const val K_DONGLE = "dongleMode"
        const val K_SIDE_SIZE = "sideSize"; const val K_APP_LAYOUT = "appLayout"; const val K_MUSIC_TAP = "musicTap"; const val K_NAV_APP = "navApp"; const val K_RECENT_APPS = "recentApps"
        val LAYOUT_KEYS = setOf(K_MEDIA_SIDE, K_SIDE_SIZE, K_APP_LAYOUT)
        const val DEFAULT_FAVS = "module:music,module:messages,module:assistant,module:settings"
    }
}
