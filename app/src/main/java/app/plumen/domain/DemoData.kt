package app.plumen.domain

import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import app.plumen.remote.Command
import app.plumen.sync.Maintenance
import app.plumen.sync.StoredVehicle
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Sample data for the demo mode: one electric vehicle with about ten weeks of plausible
 * trips and charging sessions. Deterministic, so every demo looks the same.
 */
object DemoData {
    const val VEHICLE_ID = "demo"
    private const val CAPACITY = 46.3
    private val HOME_LAT get() = if (app.plumen.tmpPage.startsWith("c")) 53.5522 else if (app.plumen.tmpPage.startsWith("m")) 53.5507 else 53.6485
    private val HOME_LON get() = if (app.plumen.tmpPage.startsWith("c")) 9.9975 else if (app.plumen.tmpPage.startsWith("m")) 9.9918 else 10.1640
    private const val WORK_LAT = 53.607575
    private const val WORK_LON = 10.056454

    val vehicle = StoredVehicle(VEHICLE_ID, "VR3DEMO0000000000", "e-2008", emptyList())

    /** Two made-up entries, always some weeks and some months old. */
    fun serviceLog(today: java.time.LocalDate) = listOf(
        ServiceEntry("demo-2", today.minusDays(24).toString(), 22_640.0, listOf(ServiceWork.TYRES.name)),
        ServiceEntry("demo-1", today.minusDays(206).toString(), 15_080.0, listOf(ServiceWork.REGULAR.name, ServiceWork.BRAKE_FLUID.name), cost = 189.0, currency = "EUR", remindYears = 2),
    )

    fun maintenance(now: Long) = Maintenance(km = 8400.0, days = 143.0, fetchedAt = now)

    fun status(now: Long, soc: Double, charging: Boolean, plugged: Boolean, climate: Boolean, odometer: Double) = VehicleStatus(
        fetchedAt = now,
        updatedAt = now - 180,
        powertrain = Powertrain.ELECTRIC,
        soc = soc,
        rangeElectricKm = soc / 100 * CAPACITY / 16.8 * 100,
        odometerKm = odometer,
        odometerAt = now - 180,
        ignition = "Stop",
        charging = charging,
        plugged = plugged || charging,
        chargingMode = if (charging) "Slow" else null,
        chargingRate = if (charging) 42.0 else null,
        remainingChargeSec = if (charging) ((100 - soc) / 100 * CAPACITY / 7.4 * 3600).toLong() else null,
        chargeTo = if (charging) 100 else null,
        nextDelayedTime = "PT22H30M",
        latitude = HOME_LAT,
        longitude = HOME_LON,
        altitude = 97.0,
        heading = 340.0,
        outsideTemp = 14.0,
        soh = 96.0,
        energyNowKwh = soc / 100 * CAPACITY,
        energyCapacityKwh = CAPACITY,
        battery12v = 88.0,
        preconditioning = climate,
        programsJson = """{"program1":{"day":[1,1,1,1,1,1,1],"hour":7,"minute":15,"on":1},""" +
            """"program2":{"day":[0,0,0,0,0,1,0],"hour":9,"minute":30,"on":0},""" +
            """"program3":{"day":[0,0,0,0,0,0,0],"hour":34,"minute":7,"on":0},""" +
            """"program4":{"day":[0,0,0,0,0,0,0],"hour":34,"minute":7,"on":0}}""",
    )

    /** The demo car once it has done [cmd]. Everything the command does not touch stays: the doors, the climate schedule. */
    fun after(cmd: Command, s: VehicleStatus, now: Long): VehicleStatus {
        fun charge(on: Boolean) = status(now, s.soc ?: 64.0, charging = on, plugged = true, climate = s.preconditioning, odometer = s.odometerKm ?: 0.0)
            .copy(nextDelayedTime = s.nextDelayedTime, programsJson = s.programsJson, doorsLocked = s.doorsLocked)
        return when (cmd) {
            Command.CLIMATE_ON -> s.copy(preconditioning = true)
            Command.CLIMATE_OFF -> s.copy(preconditioning = false)
            Command.CHARGE_START -> charge(true)
            Command.CHARGE_STOP -> charge(false)
            Command.WAKE -> s.copy(updatedAt = now)
            Command.LOCK -> s.copy(doorsLocked = true)
            Command.UNLOCK -> s.copy(doorsLocked = false)
            Command.PROGRAMS, Command.HORN, Command.LIGHTS -> s
        }
    }

    /** A mild morning, so that the hint under the climate schedule can be seen. */
    fun forecast(now: Long) = (now - now % 3600).let { h ->
        app.plumen.weather.WeatherNow(14.0, 1, true, now, (0..48).associate { h + it * 3600L to 18.0 }, HOME_LAT, HOME_LON)
    }

    data class History(val trips: List<Trip>, val charges: List<Charge>, val soc: Double, val odometer: Double)

    /** About 75 days of commuting, errands and weekend trips with charging whenever the battery runs low. */
    fun history(zone: ZoneId, today: LocalDate, pricePerKwh: Double): History {
        val rnd = Random(2008)
        val trips = mutableListOf<Trip>()
        val charges = mutableListOf<Charge>()
        var soc = 82.0
        var odo = 18_950.0
        fun ts(d: LocalDate, h: Int, m: Int) = d.atTime(h, m).atZone(zone).toEpochSecond()

        fun drive(start: Long, km: Double, cat: TripCategory, temp: Double, to: Pair<Double, Double>, from: Pair<Double, Double>) {
            val per100 = 15.5 + (12 - temp).coerceAtLeast(0.0) * 0.35 + rnd.nextDouble(-1.2, 1.6)
            val kwh = km * per100 / 100
            val minutes = (km / rnd.nextDouble(38.0, 62.0) * 60).toLong().coerceAtLeast(4)
            val end = start + minutes * 60
            val startSoc = soc
            soc = (soc - kwh / CAPACITY * 100).coerceAtLeast(5.0)
            trips += Trip(
                vehicleId = VEHICLE_ID, startTs = start, endTs = end, distanceKm = km,
                startOdo = odo, endOdo = odo + km, kwh = kwh, avgSpeed = km / (minutes / 60.0),
                startSoc = startSoc, endSoc = soc,
                startLat = from.first, startLon = from.second, endLat = to.first, endLon = to.second,
                startAlt = 97.0, endAlt = 97.0 + rnd.nextDouble(-20.0, 40.0), temp = temp, source = "cloud", category = cat,
            )
            odo += km
        }

        val home = HOME_LAT to HOME_LON
        val work = WORK_LAT to WORK_LON
        for (back in 75 downTo 1) {
            val d = today.minusDays(back.toLong())
            val temp = 3.0 + 7.0 * kotlin.math.sin(back / 75.0 * 2.0) + rnd.nextDouble(-2.0, 2.0)
            val weekend = d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY
            if (!weekend) {
                drive(ts(d, 7, 20 + rnd.nextInt(20)), 23.4 + rnd.nextDouble(-0.4, 0.8), TripCategory.TAX, temp, work, home)
                if (rnd.nextInt(5) == 0) drive(ts(d, 12, 10), 8.0 + rnd.nextDouble(0.0, 6.0), TripCategory.BUSINESS, temp + 2, work, work)
                drive(ts(d, 16, 30 + rnd.nextInt(30)), 23.4 + rnd.nextDouble(-0.4, 0.8), TripCategory.TAX, temp + 1, home, work)
                if (rnd.nextInt(3) == 0) {
                    // Shopping with a short stop: two trips that are shown merged.
                    val t = ts(d, 18, 15)
                    drive(t, 4.2, TripCategory.PRIVATE, temp, home, home)
                    drive(t + 22 * 60, 4.4, TripCategory.PRIVATE, temp, home, home)
                }
            } else if (rnd.nextInt(3) != 0) {
                drive(ts(d, 10, rnd.nextInt(50)), 35.0 + rnd.nextDouble(0.0, 60.0), TripCategory.PRIVATE, temp + 2, home, home)
                drive(ts(d, 15, rnd.nextInt(50)), 30.0 + rnd.nextDouble(0.0, 50.0), TripCategory.PRIVATE, temp + 2, home, home)
            }
            if (soc < 35 || (weekend && soc < 55 && rnd.nextBoolean())) {
                val start = ts(d, 22, 30)
                val target = 80.0
                val kwh = (target - soc) / 100 * CAPACITY
                charges += Charge(
                    vehicleId = VEHICLE_ID, startTs = start, endTs = start + (kwh / 7.4 * 3600).toLong(),
                    socStart = soc, socEnd = target, odometerKm = odo, kwh = kwh, pricePerKwh = pricePerKwh,
                    latitude = HOME_LAT, longitude = HOME_LON, kind = "charge",
                )
                soc = target
            }
        }
        return History(trips, charges, soc, odo)
    }
}
