package app.glassdrive.car

import android.view.Gravity
import android.widget.FrameLayout
import app.glassdrive.R
import app.glassdrive.car.Glass.dp

/** Call view for incoming/outgoing calls: phone icon, number, accept/end buttons. */
object CallView {
    fun view(shell: CarShell): FrameLayout = FrameLayout(shell.ctx).apply {
        val ctx = shell.ctx
        
        addView(Glass.icon(ctx, R.drawable.ic_phone, 64f, Glass.GREEN), 
                FrameLayout.LayoutParams(-2, ctx.dp(120)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        
        addView(Glass.text(ctx, "Anruf in Bearbeitung", 28f, bold = true).apply { 
            gravity = Gravity.CENTER 
        }, FrameLayout.LayoutParams(-2, -2).apply { 
            gravity = Gravity.CENTER; setMargins(0, ctx.dp(12), 0, 0)
        })
        
        val number = Glass.text(ctx, shell.callNumber ?: "+49 ...", 24f).apply { 
            gravity = Gravity.CENTER 
        }
        addView(number, FrameLayout.LayoutParams(-2, -2).apply { 
            gravity = Gravity.CENTER; setMargins(0, ctx.dp(8), 0, 0)
        })
        
        val actions = Glass.hbox(ctx).apply { 
            gravity = Gravity.CENTER 
        }
        
        val accept = Glass.icon(ctx, R.drawable.ic_phone, 32f, Glass.GREEN).apply {
            setPadding(ctx.dp(16), 0, ctx.dp(8), 0)
            Glass.pressable(this, 48) { shell.acceptCall() }
        }
        actions.addView(accept)
        
        val end = Glass.icon(ctx, R.drawable.ic_phone_off, 32f, Glass.RED).apply {
            setPadding(ctx.dp(8), 0, ctx.dp(16), 0)
            Glass.pressable(this, 48) { shell.endCall() }
        }
        actions.addView(end)
        
        addView(actions, FrameLayout.LayoutParams(-2, -2).apply { 
            gravity = Gravity.CENTER; setMargins(0, ctx.dp(16), 0, 0)
        })
    }
}
