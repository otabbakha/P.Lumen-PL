package app.plumen.quick

import android.app.PendingIntent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.remote.Command

/** Quick settings tiles for climate and charging. Gold (active) while running. */
abstract class CarTile : TileService() {
    protected val app get() = applicationContext as PLumenApp
    abstract val label: Int
    abstract val icon: Int
    abstract fun active(): Boolean
    abstract fun sub(): String
    abstract fun command(): Command?

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    protected fun refresh() {
        val t = qsTile ?: return
        t.label = getString(label)
        t.icon = Icon.createWithResource(this, icon)
        t.state = if (command() == null) Tile.STATE_UNAVAILABLE else if (active()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = sub()
        t.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val cmd = command() ?: return
        if (app.repository.settings.value.lockMode.onCommands) {
            val intent = QuickCommand.open(this, cmd)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
            return
        }
        QuickCommand.run(this, cmd)
        qsTile?.let { it.state = Tile.STATE_ACTIVE; if (Build.VERSION.SDK_INT >= 29) it.subtitle = getString(R.string.msg_sending); it.updateTile() }
    }
}

class ClimateTile : CarTile() {
    override val label = R.string.action_climate
    override val icon = R.drawable.ic_q_fan
    override fun active() = app.repository.status.value?.preconditioning == true
    override fun sub() = getString(if (active()) R.string.on else R.string.off)
    override fun command() = if (app.repository.status.value == null) null else if (active()) Command.CLIMATE_OFF else Command.CLIMATE_ON
}

class ChargeTile : CarTile() {
    override val label = R.string.action_charge
    override val icon = R.drawable.ic_q_bolt
    override fun active() = app.repository.status.value?.charging == true
    override fun sub(): String {
        val s = app.repository.status.value ?: return getString(R.string.state_unknown)
        val soc = s.soc?.toInt()?.let { "$it %" }
        val state = getString(when { s.charging -> R.string.state_charging; s.cable -> R.string.state_plugged; else -> R.string.not_plugged })
        return listOfNotNull(soc, state).joinToString(" · ")
    }
    override fun command(): Command? {
        val s = app.repository.status.value ?: return null
        // By what the car says: with a real cable, charging must always be possible.
        return when { s.charging -> Command.CHARGE_STOP; s.plugged -> Command.CHARGE_START; else -> null }
    }
}
