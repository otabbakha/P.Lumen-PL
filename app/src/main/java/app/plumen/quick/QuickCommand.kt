package app.plumen.quick

import android.content.Context
import android.content.Intent
import android.os.SystemClock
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

    /** What [QuickActivity] has handed over and the main screen has not taken yet. */
    class Request(val command: Command?, val tab: String?, val at: Long)
    private var request: Request? = null

    /** Keeps what the intent of [QuickActivity] asks for and opens the main screen. */
    internal fun handOver(ctx: Context, intent: Intent?) {
        val cmd = intent?.getStringExtra(EXTRA)?.let { n -> Command.entries.firstOrNull { it.name == n } }
        request = Request(cmd, intent?.getStringExtra(EXTRA_TAB), SystemClock.elapsedRealtime())
        ctx.startActivity(open(ctx))
    }

    /** The request to carry out now, once; one that the main screen did not follow at once is dropped. */
    fun take(): Request? = request?.takeIf { SystemClock.elapsedRealtime() - it.at < TAKE_MS }.also { request = null }
    private const val TAKE_MS = 15_000L

    fun open(ctx: Context, cmd: Command? = null, tab: String? = null): Intent =
        Intent(ctx, if (cmd == null && tab == null) MainActivity::class.java else QuickActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .apply { if (cmd != null) putExtra(EXTRA, cmd.name); if (tab != null) putExtra(EXTRA_TAB, tab) }

    private fun say(ctx: Context, res: Int) {
        val text = ctx.getString(res, "")
        Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_SHORT).show()
    }
}
