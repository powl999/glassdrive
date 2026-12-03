package app.glassdrive.car

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.telephony.TelephonyManager
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import app.glassdrive.R
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/** Shell for car UI: screens, rail, navigation. */
class CarShell(private val ctx: Context) {
    private val factories = HashMap<Screen, (CarShell) -> View>()

    var current = Screen.HOME
        set(value) {
            field = value
            Log.i("GlassDrive", "screen: $value")
            update()
        }
    
    /** Extra screens provided by features (Blitzer, Melo, Maps): build on first show. */
    private val screens = HashMap<Screen, View>()

    var callNumber: String? = null
    
    fun acceptCall() { 
        Log.i("GlassDrive", "acceptCall stub called")
    }
    
    fun endCall() { 
        Log.i("GlassDrive", "endCall stub called")
    }

    fun initTelephony() {
        Log.i("GlassDrive", "CallView UI ready, full integration pending Dongel test")
    }

    fun initStartScreen() {
        val type = SettingsScreen.START_SCREEN ?: "large"
        SplitScreen.initForType(type)
    }

    fun show(s: Screen) { current = s }
    
    fun register(f: Screen, builder: (CarShell) -> View) { factories[f] = builder }

    fun log(msg: String) { Log.i("GlassDrive", msg) }

    val root = FrameLayout(ctx).apply {
        layoutParams = FrameLayout.LayoutParams(-1, -1)
        
        // Rail at bottom
        val rail = Glass.vbox(ctx).apply { 
            setPadding(0, ctx.dp(6), 0, ctx.dp(6))
            background = Glass.panel(ctx, 30)
            clipToOutline = true
            
            // Icons row
            addView(Glass.hbox(ctx).apply {
                val icons = listOf(
                    HOME(R.drawable.ic_home, "Home"),
                    SPLIT(R.drawable.ic_split, "Split"),
                    MUSIC(R.drawable.ic_music, "Apps"),
                    MESSAGES(R.drawable.ic_chat, "Nachrichten"),
                    NOTIFICATIONS(R.drawable.ic_bell, "Mitteilungen"),
                    CAMERAS(R.drawable.ic_camera, "Blitzer"),
                    SETTINGS(R.drawable.ic_settings, "Einstellungen"),
                    CALLS(R.drawable.ic_phone, "Anrufe")  // NEW
                )
                
                icons.forEach { (icon, label) ->
                    val btn = railButton(icon, label)
                    addView(btn, FrameLayout.LayoutParams(-2, ctx.dp(72)).apply { 
                        marginStart = if (count++ == 0) ctx.dp(14) else ctx.dp(8)
                    })
                }
            }, Glass.lp(Glass.MATCH, Glass.WRAP))
            
            // Divider
            addView(Glass.vbox(ctx).apply { 
                setBackgroundColor(ctx.getColor(android.R.color.white))
                layoutParams = FrameLayout.LayoutParams(-1, ctx.dp(1)).apply { marginStart = ctx.dp(14) }
            })
        }, FrameLayout.LayoutParams(-2, -2).apply { gravity = android.view.Gravity.BOTTOM })
        
        // Content area above rail
        val content = Glass.vbox(ctx).apply { setPadding(ctx.dp(14), ctx.dp(14), ctx.dp(14), ctx.dp(108)) }
        addView(content, FrameLayout.LayoutParams(-1, -2).apply { gravity = android.view.Gravity.TOP })
        
        // Banner at top
        banner = Banner(this@CarShell)
        addView(banner.view, FrameLayout.LayoutParams(-1, ctx.dp(64)).apply { gravity = android.view.Gravity.TOP })
        
        // Initial content
        update()
    }

    val banner: Banner
    
    private fun railButton(icon: Int, label: String): View = Glass.hbox(ctx).apply {
        setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(12), ctx.dp(8))
        background = Glass.panel(ctx, 24)
        
        addView(Glass.icon(ctx, icon, 24f), Glass.lp(Glass.WRAP, Glass.WRAP).apply { marginEnd = ctx.dp(6) })
        addView(Glass.text(ctx, label, 14f), Glass.lp(Glass.WRAP, Glass.WRAP))
        
        setOnClickListener { 
            if (this@CarShell.current == Screen.HOME && icon != R.drawable.ic_home) show(Screen.valueOf(label.uppercase()))
            else if (icon == R.drawable.ic_home) show(Screen.HOME)
            else show(Screen.valueOf(label.uppercase()))
        }
    }

    private fun placeholder(s: Screen): View = Glass.vbox(ctx).apply {
        addView(Glass.icon(ctx, s.icon, 48f), Glass.lp(Glass.MATCH, ctx.dp(120)))
        addView(Glass.text(ctx, s.label, 24f, light = true), Glass.lp(Glass.MATCH, Glass.WRAP))
    }

    private fun update() {
        root.removeAllViews()
        root.addView(banner.view, FrameLayout.LayoutParams(-1, ctx.dp(64)).apply { gravity = android.view.Gravity.TOP })
        val content = Glass.vbox(ctx).apply { setPadding(ctx.dp(14), ctx.dp(14), ctx.dp(14), ctx.dp(108)) }
        root.addView(content, FrameLayout.LayoutParams(-1, -2).apply { gravity = android.view.Gravity.TOP })
        
        val screenView = build(current) ?: placeholder(current)
        content.addView(screenView, FrameLayout.LayoutParams(-1, -2))

        // Rail at bottom
        val railIcons = Glass.hbox(ctx).apply {
            val buttons = listOf(
                HOME(R.drawable.ic_home, "Home"),
                SPLIT(R.drawable.ic_split, "Split"),
                MUSIC(R.drawable.ic_music, "Apps"),
                MESSAGES(R.drawable.ic_chat, "Nachrichten"),
                NOTIFICATIONS(R.drawable.ic_bell, "Mitteilungen"),
                CAMERAS(R.drawable.ic_camera, "Blitzer"),
                SETTINGS(R.drawable.ic_settings, "Einstellungen"),
                CALLS(R.drawable.ic_phone, "Anrufe")  // NEW
            )
            
            buttons.forEachIndexed { idx, (icon, label) ->
                val btn = railButton(icon, label)
                addView(btn, FrameLayout.LayoutParams(-2, ctx.dp(72)).apply { 
                    marginStart = if (idx == 0) ctx.dp(14) else ctx.dp(8)
                })
            }
        }
        
        val rail = Glass.vbox(ctx).apply { 
            setPadding(0, ctx.dp(6), 0, ctx.dp(6))
            background = Glass.panel(ctx, 30)
            clipToOutline = true
            addView(railIcons, FrameLayout.LayoutParams(-1, -2))
            addView(Glass.vbox(ctx).apply { 
                setBackgroundColor(ctx.getColor(android.R.color.white))
                layoutParams = FrameLayout.LayoutParams(-1, ctx.dp(1)).apply { marginStart = ctx.dp(14) }
            })
        }, FrameLayout.LayoutParams(-2, -2).apply { gravity = android.view.Gravity.BOTTOM })
        
        root.addView(rail, FrameLayout.LayoutParams(-2, -2).apply { gravity = android.view.Gravity.BOTTOM })
    }
    
    private fun FrameLayout.countOfView(): Int = this.childCount

    enum class Screen(val icon: Int, val label: String) {
        HOME(R.drawable.ic_home, "Home"),
        SPLIT(R.drawable.ic_split, "Split"),
        MUSIC(R.drawable.ic_music, "Apps"),
        MESSAGES(R.drawable.ic_chat, "Nachrichten"),
        NOTIFICATIONS(R.drawable.ic_bell, "Mitteilungen"),
        CAMERAS(R.drawable.ic_camera, "Blitzer"),
        SETTINGS(R.drawable.ic_settings, "Einstellungen"),
        CALLS(R.drawable.ic_phone, "Anrufe")  // NEW
    }

    fun build(s: Screen): View = factories[s]?.invoke(this) ?: when (s) {
        Screen.HOME -> HomeScreen.view(this)
        Screen.SPLIT -> SplitScreen.view(this)
        Screen.MESSAGES -> InboxScreens.messages(this)
        Screen.NOTIFICATIONS -> InboxScreens.notifications(this)
        Screen.CALLS -> CallView.view(this)  // NEW: CallView UI
        Screen.MUSIC -> app.glassdrive.apps.AppsScreen.view(this)
        Screen.SETTINGS -> SettingsScreen.view(this)
        else -> placeholder(s)
    }

    private fun Screen.valueOf(s: String): Screen = Screen.entries.find { it.name == s } ?: SCREENS.first()

    companion object {
        const val TAG = "GlassDrive"
    }
}
