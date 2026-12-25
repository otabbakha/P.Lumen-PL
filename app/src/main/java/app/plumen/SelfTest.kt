package app.plumen

import android.util.Log
import app.plumen.core.AppJson
import app.plumen.db.Charge
import app.plumen.db.Trip
import app.plumen.data.PlugFilter
import app.plumen.db.TripCategory
import app.plumen.domain.Stats
import app.plumen.domain.TripFile
import app.plumen.domain.VehicleStatus
import app.plumen.sync.StoredVehicle
import kotlinx.serialization.builtins.ListSerializer
import app.plumen.car.PlumenCarService
import java.io.File

/** Invented data only: the old build writes it, the new one reads it. */
object SelfTest {
    private const val NOW = 1_790_000_000L
    private fun log(s: String) { s.chunked(900).forEach { Log.i("SELFTEST", it) } }
    fun run(app: PLumenApp) = Thread {
        Thread.sleep(3000)
        runCatching { kotlinx.coroutines.runBlocking { if (BuildConfig.VERSION_NAME.endsWith(".1")) write(app) else read(app) } }
            .onFailure { log("FAIL " + Log.getStackTraceString(it)) }
        runCatching { car(app) }.onFailure { log("CAR FAIL " + Log.getStackTraceString(it)) }
        log("DONE " + BuildConfig.VERSION_NAME)
    }.start()

    private suspend fun snap(app: PLumenApp): Map<String, String> {
        val r = app.repository
        return linkedMapOf(
            "secret" to app.store.get("access_token").toString() + app.store.get("otp_state") + app.store.getLong("otp_count"),
            "trips" to r.db.trips().all("V1").toString(), "charges" to r.db.charges().all("V1").toString(),
            "kv vehicles" to r.kv("vehicles").toString(), "kv status" to r.kv("status:V1").toString(), "kv note" to r.kv("test_note").toString(),
            "settings" to r.settings.value.toString(),
        )
    }

    private suspend fun write(app: PLumenApp) {
        val r = app.repository
        if (r.kv("test_note") != null) return
        app.store.put("access_token", "invented"); app.store.put("otp_state", "{\"a\":1}"); app.store.putLong("otp_count", 3)
        r.settings.update { it.copy(selectedVehicleId = "V1", setupDone = true, notesAsked = true, termsAccepted = 11, remindLowPct = 23, aaPlug = PlugFilter.entries.last()) }
        r.putKv("vehicles", AppJson.encodeToString(ListSerializer(StoredVehicle.serializer()), listOf(StoredVehicle("V1", "TESTVIN", "Test car", emptyList()))))
        r.putKv("status:V1", AppJson.encodeToString(VehicleStatus.serializer(), VehicleStatus(fetchedAt = NOW, updatedAt = NOW, soc = 55.0, rangeElectricKm = 180.0, odometerKm = 2000.0, odometerAt = NOW)))
        r.putKv("test_note", "kept")
        r.db.trips().insert(Trip(vehicleId = "V1", startTs = NOW - 90000, endTs = NOW - 87000, distanceKm = 40.0, startOdo = 1900.0, endOdo = 1940.0, kwh = 7.5, temp = 9.0, startSoc = 80.0, endSoc = 63.0, category = TripCategory.BUSINESS))
        r.load()
        val f = File(app.filesDir, "old.plumen")
        log("backup written: " + app.backup.write(android.net.Uri.fromFile(f)))
        File(app.filesDir, "snap.txt").writeText(snap(app).entries.joinToString("\u0001") { it.key + "\u0002" + it.value })
        log("written, vehicles ${r.vehicles.value.size}, soc ${r.status.value?.soc}")
    }

    private fun compare(what: String, old: Map<String, String>, now: Map<String, String>) {
        old.forEach { (k, v) -> log("$what $k: " + if (now[k] == v) "same (${v.length} characters)" else "DIFFERENT\n  old $v\n  new ${now[k]}") }
    }

    private suspend fun read(app: PLumenApp) {
        val r = app.repository
        val old = File(app.filesDir, "snap.txt").readText().split("\u0001").associate { it.substringBefore("\u0002") to it.substringAfter("\u0002") }
        compare("after update,", old, snap(app))
        log("shown: vehicles ${r.vehicles.value.map { it.label }}, soc ${r.status.value?.soc}")
        val f = android.net.Uri.fromFile(File(app.filesDir, "old.plumen"))
        log("old backup: " + app.backup.peek(f)); app.backup.restore(f, false); r.load()
        compare("backup added,", old, snap(app))
        app.backup.restore(f, true); r.load()
        compare("backup replaced,", old, snap(app))
        val csv = "Date;Départ;Arrivée;Trajet (km);Compteur (km)\n2026-06-05;13:05;13:20;7;107\n2026-06-15;13:05;13:20;8;115\n"
        val rows = TripFile.read(csv.toByteArray(), Stats.zone, NOW)
        log("trip file: " + if (rows is TripFile.Rows) "added ${r.addTripFile("V1", rows, NOW)}, trips now ${r.db.trips().all("V1").size}, removed ${r.removeTripFile(NOW)}" else rows.toString())
        log("stats: ${Stats.consumptionAt(r.db.trips().all("V1"), 9.0, NOW)}")
    }

    /** The car service starts and answers, as when Android Auto binds to it. */
    private fun car(app: PLumenApp) {
        val done = java.util.concurrent.CountDownLatch(1)
        val c = object : android.content.ServiceConnection {
            override fun onServiceConnected(n: android.content.ComponentName, b: android.os.IBinder) { log("car bound: " + b.interfaceDescriptor); done.countDown() }
            override fun onServiceDisconnected(n: android.content.ComponentName) = Unit
        }
        val i = android.content.Intent("androidx.car.app.CarAppService").setClass(app, PlumenCarService::class.java)
        log("car bind " + app.bindService(i, c, android.content.Context.BIND_AUTO_CREATE) + " answered " + done.await(20, java.util.concurrent.TimeUnit.SECONDS))
    }
}
