package app.glassdrive.phone

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import app.glassdrive.link.Status

/** Phone screen: setup and status. Full version in 12g. */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private var unobserve: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { textSize = 18f; setPadding(48, 160, 48, 48) }
        setContentView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(status) })
    }

    override fun onStart() {
        super.onStart()
        unobserve = Status.observe { render() }
        render()
    }

    override fun onStop() { unobserve?.invoke(); super.onStop() }

    private fun render() { status.text = "GlassDrive\n${Status.state}\n${Status.detail}" }
}
