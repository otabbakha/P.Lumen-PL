package app.plumen.quick

import android.content.Context
import android.content.Intent
import android.widget.Toast
import app.plumen.MainActivity
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.core.LogText
import app.plumen.remote.Command
import app.plumen.remote.CommandProblem
import app.plumen.sync.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Commands from outside the app (notification buttons, shortcuts, quick settings tiles, widgets).
 * With the app lock on for commands, the app opens and asks for the unlock first; otherwise the
 * command is sent in the background and the result shows as a short message.
 */
object QuickCommand {
    const val EXTRA = "plumen.command"
    const val EXTRA_TAB = "plumen.tab"

    fun run(ctx: Context, cmd: Command) {
        val app = ctx.applicationContext as PLumenApp
        if (app.repository.settings.value.lockMode.onCommands) {
            ctx.startActivity(open(ctx, cmd))
            return
        }
        say(ctx, R.string.msg_sending)
        app.appScope.launch {
            if (cmd == Command.CHARGE_START) app.repository.startedByUser()
            val r = app.repository.send(cmd)
            if ((r.ok || r.underway) && (cmd == Command.CHARGE_START || cmd == Command.WAKE)) Scheduler.startChargeWatch(ctx, 90)
            withContext(Dispatchers.Main) { say(ctx, if (r.ok) R.string.msg_command_ok else CommandProblem.of(r)?.text ?: R.string.msg_command_not_ready) }
            runCatching { app.repository.refresh(why = LogText.COMMAND) }
        }
    }

    fun open(ctx: Context, cmd: Command? = null, tab: String? = null): Intent =
        Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .apply { if (cmd != null) putExtra(EXTRA, cmd.name); if (tab != null) putExtra(EXTRA_TAB, tab) }

    private fun say(ctx: Context, res: Int) {
        val text = ctx.getString(res, "")
        Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_SHORT).show()
    }
}
