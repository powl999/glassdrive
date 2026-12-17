package app.glassdrive.assist

import app.glassdrive.audio.AudioLink
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import app.glassdrive.util.L

/**
 * 12f Assistent: startet den Assistenten des Handys (Google Assistant/Gemini) per System-Intent,
 * senkt die Musik während er läuft (Audiofokus) und tracked die Phase für die ruhige Statusanzeige
 * in der Auto-Oberfläche. Alles läuft am Handy: Der Assistent hört mit dem Handy-Mikrofon und
 * antwortet über den Ton des Handys (zum Radio via Bluetooth/A2DP). Das Radio zeigt nur die Phase.
 *
 * Phasen-Tracking ohne Sonderrechte. Gemessen am Nothing A059P (Android 17), 15.12.2026:
 * Fokus-Callbacks traf nie ein (Nothing OS "HardeningEnforcer" verschluckt fremde Fokus-Änderungen)
 * und der AudioPlaybackCallback feuert nur bei Änderungen — eine stille Assistenten-Sitzung
 * (nur Mikrofon, kein Ton) erzeugt keine. Verlässlich sind deshalb **eigene Umfragen**:
 *  - activeRecordingConfigurations: läuft das Mikrofon → Assistent hört zu (LISTENING)
 *  - activePlaybackConfigurations: neue Nutzzwecke gegenüber der Start-Baseline → Assistent spricht (SPEAKING)
 * Fokus bleibt als zusätzliches Signal eingebaut (wird es doch zugestellt: LOSS → Übernahme,
 * GAIN → Ende). Ende, wenn nach dem letzten Signal [quietMs] lang ruhig war, oder wenn in 60 s
 * nichts Observables passiert ist. Details und Messwerte: docs/assistent.md.
 */
object Assist {
    enum class Phase { OFF, LISTENING, SPEAKING }

    /** Nach dieser Ruhe seit dem letzten Observablen wird die Sitzung beendet. */
    private const val QUIET_MS = 6_000L
    /** Wenn seit Start nie etwas Observables passiert: trotzdem beenden. */
    private const val SILENT_START_MS = 60_000L
    private const val POLL_MS = 400L

    @Volatile var phase = Phase.OFF
        private set
    private val listeners = mutableListOf<(Phase) -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var am: AudioManager? = null
    private var focusReq: AudioFocusRequest? = null
    private var playbackCb: AudioManager.AudioPlaybackCallback? = null
    /** Nutzzwecke (usage), die es vor dem Start gab — ein neuer ist der Assistent */
    private var baselineUsages = HashSet<Int>()
    private var assistantTookFocus = false
    private var sawSpeech = false
    private var sawRecording = false
    private var lastChange = 0L
    private var startMs = 0L
    private var poll: Runnable? = null
    private var overlay: View? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        main.post {
            L.i("assist", "focus $change (phase $phase)")
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { assistantTookFocus = true; lastChange = SystemClock.elapsedRealtime() }
                AudioManager.AUDIOFOCUS_GAIN -> if (assistantTookFocus) end("Fokus zurück → Assistent fertig")
            }
        }
    }

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            main.post { if (phase != Phase.OFF) scanPlayback() }
        }
    }

    fun observe(l: (Phase) -> Unit): () -> Unit { listeners += l; l(phase); return { listeners -= l } }

    /** Startet den Assistenten und senkt die Musik. Mehrfach aufrufen ist harmlos (läuft schon → neu mithören). */
    fun launch(ctx: Context) {
        reset() // hängende Phase (z. B. nach ROM-Eigenheiten) sauber zurücksetzen, dann neu starten
        val app = ctx.applicationContext
        val mgr = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am = mgr
        // 1. Musik während des Assistenten senken (das ist das Ducking).
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener(focusListener, main)
            .build()
        focusReq = req
        L.i("assist", "fokus request -> ${mgr.requestAudioFocus(req)}")
        // 2. Baseline der laufenden Player ( synchron, damit auch stille Sitzungen erkennbar sind).
        baselineUsages = playbackUsages(mgr)
        try {
            playbackCb = playbackCallback
            @Suppress("DEPRECATION")
            mgr.registerAudioPlaybackCallback(playbackCallback, main)
        } catch (e: Exception) { L.w("assist", "playback callback", e) }
        AudioLink.hold = true   // the mic must be free for the assistant
        // 3. Assistent starten. Zuerst das Overlay-Fenster: ohne BAL-Befreiung wird der Start blockiert.
        ensureOverlay(app)
        // Google app's VOICE_ASSIST entry (Gemini) records; VOICE_COMMAND opens the old hands-free screen,
        // which closes again without listening (17.12., A059P)
        val tries = listOf(Intent("android.intent.action.VOICE_ASSIST").setPackage("com.google.android.googlequicksearchbox"), Intent(Intent.ACTION_VOICE_COMMAND), Intent(Intent.ACTION_ASSIST))
        var started = false
        for (i in tries) {
            try {
                app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                started = true
                L.i("assist", "started ${i.action}")
                break
            } catch (e: Exception) { L.w("assist", "${i.action} not possible", e) }
        }
        if (!started) { end("kein Assistent zu starten"); return }
        setPhase(Phase.LISTENING)
        startMs = SystemClock.elapsedRealtime(); lastChange = startMs
        poll = Runnable { pollStep() }
        main.postDelayed(poll!!, POLL_MS)
    }

    private fun pollStep() {
        if (phase == Phase.OFF) return
        val now = SystemClock.elapsedRealtime()
        scanPlayback()
        val mgr = am ?: return
        // Mikrofon aktiv → der Assistent hört (LISTENING). Fremde Recorder wären ein Fehlalarm,
        // das Fenster ist klein und nur während der eigenen Sitzung aktiv — okay für privaten Gebrauch.
        val rec = runCatching { mgr.activeRecordingConfigurations.isNotEmpty() }.getOrDefault(false)
        if (rec) {
            sawRecording = true
            lastChange = now
            if (phase != Phase.LISTENING) setPhase(Phase.LISTENING)
        }
        // Ende-Kriterien
        val quiet = now - lastChange
        if ((sawSpeech || assistantTookFocus || sawRecording) && quiet > QUIET_MS) { end("ruhig seit ${quiet}ms"); return }
        if (now - startMs > SILENT_START_MS && !sawSpeech && !assistantTookFocus && !sawRecording) { end("60 s nichts Observables"); return }
        main.postDelayed(poll!!, POLL_MS)
    }

    private fun scanPlayback() {
        val usages = playbackUsages(am ?: return)
        val neu = usages - baselineUsages
        L.i("assist", "playback usages=${usages.sorted()} neu=${neu.sorted()}")
        if (neu.isNotEmpty()) {
            sawSpeech = true
            lastChange = SystemClock.elapsedRealtime()
            if (phase != Phase.SPEAKING) setPhase(Phase.SPEAKING)
        } else if (phase == Phase.SPEAKING) {
            // TTS verklungen: Assistent kann weiter zuhören oder schon vorbei sein — ruhig-Barometer läuft.
            lastChange = SystemClock.elapsedRealtime()
            setPhase(Phase.LISTENING)
        }
    }

    private fun playbackUsages(mgr: AudioManager): HashSet<Int> =
        runCatching { mgr.activePlaybackConfigurations.map { it.audioAttributes?.usage ?: -1 }.toHashSet() }
            .getOrDefault(HashSet())

    /**
     * 1x1 px transparentes Overlay-Fenster: bringt es für WindowManager zu einer „sichtbaren Window,
     * die nicht zur App gehört" und befreit damit die App von Androids Hintergrund-Start-Sperre
     * (BAL). Ohne die Erlaubnis „Über anderen Apps einblenden" wird der Assistenten-Start aus dem
     * Hintergrund blockiert (gemessen: ActivityTaskManager BAL_BLOCK, 15.12.2026). Docs: assistent.md.
     */
    private fun ensureOverlay(ctx: Context) {
        if (overlay != null) return
        if (!Settings.canDrawOverlays(ctx)) {
            L.w("assist", "keine Overlay-Erlaubnis — Assistent aus dem Hintergrund bleibt blockiert (PhoneSetup zeigt den Weg)")
            return
        }
        val v = View(ctx)
        val lp = WindowManager.LayoutParams(1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSPARENT)
        runCatching {
            (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(v, lp)
            overlay = v
            L.i("assist", "overlay window created (BAL-Befreiung)")
        }.onFailure { L.w("assist", "overlay", it) }
    }

    /** Beendet die Phase: Fokus los, Callbacks ab, Pollen stoppt. Idempotent. */
    fun end(reason: String = "") {
        main.removeCallbacksAndMessages(null)
        poll = null
        am?.let { mgr ->
            focusReq?.let { mgr.abandonAudioFocusRequest(it) }
            playbackCb?.let { @Suppress("DEPRECATION") mgr.unregisterAudioPlaybackCallback(it) }
        }
        focusReq = null; playbackCb = null
        AudioLink.hold = false
        baselineUsages.clear(); assistantTookFocus = false; sawSpeech = false; sawRecording = false
        val was = phase
        phase = Phase.OFF
        L.i("assist", "end ($reason), war $was")
        if (was != Phase.OFF) listeners.toList().forEach { it(Phase.OFF) }
    }

    private fun reset() {
        main.removeCallbacksAndMessages(null)
        poll = null
        baselineUsages.clear(); assistantTookFocus = false; sawSpeech = false; sawRecording = false
        phase = Phase.OFF
    }

    private fun setPhase(p: Phase) {
        if (phase == p) return
        phase = p
        L.i("assist", "phase $p")
        listeners.toList().forEach { it(p) }
    }
}