package app.plumen.remote

import androidx.annotation.StringRes
import app.plumen.R
import app.plumen.domain.Powertrain
import app.plumen.domain.VehicleStatus

/** Whether the climate control really started after the command, and what the car says when it did not. */
object ClimateStart {
    /** The car needs a moment: a report from before that does not tell. */
    const val START_SEC = 45L

    /** The words of the car that are known from the interface; whether every car sends them is not. */
    enum class Reason(val word: String, @StringRes val text: Int) {
        DOOR("DoorOpened", R.string.climate_why_door), WINDOW("WindowsRoofOpened", R.string.climate_why_window), BATTERY("LowBattery", R.string.climate_why_battery),
        FUEL("LowFuelLevel", R.string.climate_why_fuel), OFTEN("TooManyUnusedProg", R.string.climate_why_often), DEFECT("Defect", R.string.climate_why_defect),
        ;

        companion object { fun of(word: String?): Reason? = entries.firstOrNull { it.word.equals(word, ignoreCase = true) } }
    }

    /** The reason in [s], when it belongs to the command of [sentAt] and not to an earlier one. [before]: the reading the command was sent with. */
    fun reason(s: VehicleStatus?, before: VehicleStatus?, sentAt: Long): Reason? = Reason.of(s?.climateFail)
        ?.takeIf { if (s?.climateAt != null) s.climateAt > sentAt else (s?.updatedAt ?: 0) > sentAt && s?.climateFail != before?.climateFail }

    /** The car has reported after the command, and the climate control is off: then it did not start. */
    fun failed(s: VehicleStatus?, before: VehicleStatus?, sentAt: Long): Boolean =
        s != null && !s.preconditioning && ((s.updatedAt ?: 0) >= sentAt + START_SEC || reason(s, before, sentAt) != null)

    /** The battery level below which Peugeot says that it may not start; null when the car has more, or is plugged in as a hybrid. */
    fun lowLevel(s: VehicleStatus?): Int? {
        val from = when (s?.powertrain) { Powertrain.ELECTRIC -> 50; Powertrain.PLUGIN_HYBRID -> if (s.charging) return null else 20; else -> return null }
        return from.takeIf { s.soc == null || s.soc < from }
    }
}
