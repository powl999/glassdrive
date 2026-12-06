package app.glassdrive.car

import app.glassdrive.R
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.MediaHub
import app.glassdrive.notify.NotificationHub

/**
 * Voice: the phone's speech recognizer (German) with a listening sheet on the car screen.
 * [command] understands navigation, music, messages and screen switching; [dictate] returns raw text.
 */
object Voice {
    private var recognizer: SpeechRecognizer? = null
    private var sheet: View? = null

    fun command(shell: CarShell) = listen(shell, "Was möchtest du tun?") { text -> handle(shell, text) }

    fun dictate(shell: CarShell, onText: (String) -> Unit) = listen(shell, "Diktiere deine Antwort") { text ->
        onText(text); Speech.say(shell.ctx, "Gesendet: $text")
    }

    /** What a spoken phrase resolves to, before any side effect. Pure, so the grammar is testable. */
    sealed interface Command {
        data class Navigate(val dest: String) : Command
        data class Play(val query: String) : Command
        data class Reply(val text: String) : Command
        object ReadMessages : Command
        object Pause : Command
        object Next : Command
        object Previous : Command
        data class Open(val screen: CarShell.Screen) : Command
        data class Unknown(val raw: String) : Command
    }

    /** Pure parser: spoken text -> [Command]. No side effects, no Android. */
    fun parse(raw: String): Command {
        val t = raw.trim()
        val l = t.lowercase()
        fun after(vararg keys: String) = keys.firstNotNullOfOrNull { k -> Regex("^$k\\s+(.+)$").find(l)?.groupValues?.get(1) }
        after("navigiere (?:zu|nach)", "fahre (?:zu|nach)", "navigation (?:zu|nach)", "route (?:zu|nach)")?.let { return Command.Navigate(it) }
        after("spiele", "spiel")?.let { return Command.Play(it) }
        if (l.contains("nachrichten") && (l.contains("lies") || l.contains("vorlesen"))) return Command.ReadMessages
        after("antworte")?.let { return Command.Reply(it) }
        if (l.contains("pause") || l.contains("stopp")) return Command.Pause
        if (l.contains("nächste") || l.contains("weiter")) return Command.Next
        if (l.contains("vorherige") || l.contains("voriger") || l.contains("zurück")) return Command.Previous
        CarShell.Screen.entries.firstOrNull { l.contains(it.label.lowercase()) }?.let { return Command.Open(it) }
        return Command.Unknown(t)
    }

    /** Parses [raw], runs the command, speaks and returns a short confirmation. */
    fun handle(shell: CarShell, raw: String): String {
        val result = when (val c = parse(raw)) {
            is Command.Navigate -> { shell.navigate(c.dest); "Navigation nach ${c.dest}" }
            is Command.Play -> { MediaHub.playFromSearch(c.query); shell.show(CarShell.Screen.MUSIC); "Spiele ${c.query}" }
            is Command.ReadMessages -> {
                val msgs = NotificationHub.messages().take(3)
                Speech.say(shell.ctx, if (msgs.isEmpty()) "Keine neuen Nachrichten" else msgs.joinToString(". ") { "${it.title}: ${it.text}" })
                "Nachrichten vorgelesen"
            }
            is Command.Reply -> {
                val m = NotificationHub.messages().firstOrNull { it.canReply }
                val ok = m != null && NotificationHub.reply(shell.ctx, m, c.text)
                if (ok) "Antwort an ${m!!.title} gesendet" else "Keine Unterhaltung zum Antworten"
            }
            Command.Pause -> { MediaHub.playPause(); "Pause" }
            Command.Next -> { MediaHub.next(); "Nächster Titel" }
            Command.Previous -> { MediaHub.previous(); "Vorheriger Titel" }
            is Command.Open -> { shell.show(c.screen); "Öffne ${c.screen.label}" }
            is Command.Unknown -> "Nicht verstanden: ${c.raw}"
        }
        shell.log("voice: '${raw.trim()}' -> $result")
        Speech.say(shell.ctx, result)
        return result
    }

    private fun listen(shell: CarShell, prompt: String, onText: (String) -> Unit) {
        val ctx = shell.ctx
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { Speech.say(ctx, "Spracherkennung nicht verfügbar"); return }
        val label = Glass.text(ctx, prompt, 22f, light = true).apply { gravity = Gravity.CENTER }
        showSheet(shell, label)
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(ctx.applicationContext).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onPartialResults(b: Bundle) { b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { label.text = it } }
                override fun onResults(b: Bundle) {
                    hideSheet(shell)
                    b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onText)
                }
                override fun onError(error: Int) { hideSheet(shell); shell.log("voice error $error") }
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rms: Float) { sheet?.findViewWithTag<View>("orb")?.let { val s = 1f + (rms.coerceIn(0f, 10f) / 25f); it.scaleX = s; it.scaleY = s } }
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        }
    }

    private fun showSheet(shell: CarShell, label: View) {
        hideSheet(shell)
        val ctx = shell.ctx
        val s = Glass.vbox(ctx, Gravity.CENTER).apply {
            background = Glass.overlay(ctx, 36)
            setPadding(ctx.dp(30), ctx.dp(26), ctx.dp(30), ctx.dp(26))
            addView(Glass.icon(ctx, R.drawable.ic_mic, 54f, Glass.BLUE).apply { tag = "orb" })
            addView(label, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(14) })
            setOnClickListener { recognizer?.stopListening(); hideSheet(shell) }
        }
        sheet = s
        shell.root.addView(s, FrameLayout.LayoutParams(ctx.dp(560), Glass.WRAP, Gravity.CENTER))
    }

    private fun hideSheet(shell: CarShell) { sheet?.let { shell.root.removeView(it) }; sheet = null }

    fun mapsIntent(dest: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)))
        .setPackage("com.google.android.apps.maps").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
