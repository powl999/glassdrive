package app.glassdrive.link

import android.os.Handler
import android.os.Looper
import app.glassdrive.screen.CarScreen

/** Link status for the phone UI and diagnostics. Listeners run on the main thread. */
object Status {
    enum class State { IDLE, CONNECTING, HANDSHAKE, STREAMING, WAITING }

    @Volatile var state = State.IDLE; private set
    @Volatile var detail = ""; private set
    @Volatile var connectMs = 0L
    @Volatile var p2pJoinMs = 0L
    @Volatile var retryInMs = 0L
    @Volatile var session: PhoneSession? = null
    @Volatile var screen: CarScreen? = null

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()

    fun set(s: State, d: String) {
        state = s; detail = d
        main.post { listeners.toList().forEach { it() } }
    }

    fun observe(l: () -> Unit): () -> Unit {
        listeners += l
        return { listeners -= l }
    }
}
