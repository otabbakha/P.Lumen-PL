package app.plumen.domain

import app.plumen.core.AppJson
import org.junit.Assert.assertEquals
import org.junit.Test

class TripEnergyCheckTest {
    private val now = 1_767_261_600L
    private fun line(more: String) = TripRawLog.energyCheck(
        TripRawLog.add(null, listOf(AppJson.parseToJsonElement("""{"id":"1","startedAt":"2026-01-01T08:00:00Z","distance":20$more}""")), now),
    ).single()

    @Test fun putsTheBatteryBesideTheReportedEnergy() {
        fun energy(level: Int, rest: Int) =
            """[{"type":"Electric","updatedAt":"2026-01-01T08:00:00Z","level":$level,"extension":{"electric":{"battery":{"load":{"residual":$rest}}}},"position":{"lat":1.5}}]"""
        assertEquals(
            "Electric.level 80 → 66 (difference 14) · Electric.extension.electric.battery.load.residual 26784 → 21984 (difference 4800) · reported Electric 4800",
            line(""","startEnergies":${energy(80, 26784)},"endEnergies":${energy(66, 21984)},"energyConsumptions":[{"type":"Electric","consumption":4800}]"""),
        )
    }

    @Test fun saysWhatIsMissing() {
        assertEquals("no numbers · reported nothing", line(""))
        assertEquals("Electric.level 80 → ? · reported nothing", line(""","startEnergies":[{"type":"Electric","level":80}],"endEnergies":[],"energyConsumptions":[]"""))
    }
}
