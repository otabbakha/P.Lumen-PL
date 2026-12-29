# test only: fills v0.3.9 with invented data through its own code
import re,sys
f='app/src/main/java/app/plumen/PLumenApp.kt'; s=open(f).read()
a='        appScope.launch { runCatching {'
assert a in s
s=s.replace(a,'        kotlinx.coroutines.runBlocking { seed(settings) }\n'+a,1)
i=s.rindex('}')
s=s[:i]+'''
    private suspend fun seed(settings: Settings) {
        val car = "probe-car"; val r = repository
        if (r.kv("probe") != null) return
        val zone = java.time.ZoneId.systemDefault(); val today = java.time.LocalDate.now(zone); val now = System.currentTimeMillis() / 1000
        val parts = (3 downTo 0).map { app.plumen.domain.DemoData.history(zone, today.minusDays(75L * it), 0.27) }
        var base = 10_000.0; var n = 0; var c = 0
        parts.forEach { h ->
            val off = base - 18_950.0
            h.trips.forEach { t ->
                n++
                r.db.trips().insert(t.copy(vehicleId = car, startOdo = t.startOdo!! + off, endOdo = t.endOdo!! + off, temp = if (n % 17 == 0) null else t.temp,
                    kwhEstimated = n % 13 == 0, source = if (n % 29 == 0) "live" else "cloud", category = app.plumen.db.TripCategory.entries[n % app.plumen.db.TripCategory.entries.size]))
            }
            h.charges.forEach { x -> c++; r.db.charges().insert(x.copy(vehicleId = car, odometerKm = x.odometerKm?.plus(off), pricePerKwh = if (c % 5 == 0) 0.71 else 0.27)) }
            base = h.odometer + off
        }
        val v = app.plumen.sync.StoredVehicle(car, "VR3PROBE000000000", "e-2008", emptyList())
        r.putKv("vehicles", app.plumen.core.AppJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(app.plumen.sync.StoredVehicle.serializer()), listOf(v)))
        r.putKv("status:" + car, app.plumen.core.AppJson.encodeToString(app.plumen.domain.VehicleStatus.serializer(), app.plumen.domain.DemoData.status(now, 64.0, false, false, false, base)))
        r.putKv("maintenance:" + car, app.plumen.core.AppJson.encodeToString(app.plumen.sync.Maintenance.serializer(), app.plumen.domain.DemoData.maintenance(now)))
        r.savePlace(app.plumen.domain.MyPlace("h", app.plumen.domain.PlaceKind.HOME, "", "Musterweg 1", "Musterstadt", 49.4875, 8.4660))
        r.savePlace(app.plumen.domain.MyPlace("w", app.plumen.domain.PlaceKind.WORK, "", "Probeallee 2", "Musterdorf", 49.4093, 8.6936))
        app.plumen.domain.DemoData.serviceLog(today).forEach { r.saveService(car, it) }
        store.put(SecureStore.ACCESS_TOKEN, "probe-access"); store.put(SecureStore.REFRESH_TOKEN, "probe-refresh")
        store.putLong(SecureStore.TOKEN_EXPIRY, now + 90L * 86400); store.put(SecureStore.ACCOUNT, "test...@example.com")
        store.put(SecureStore.LOGIN_STATE, "OK"); store.putLong(SecureStore.LOGIN_AT, now - 86400L * 60)
        store.put(SecureStore.LOGIN_BRAND, "peugeot"); store.put(SecureStore.LOGIN_COUNTRY, "de")
        settings.update { it.copy(electricityPrice = 0.27, dcPrice = 0.71, acPrice = 0.52, preferredNetworks = setOf("EnBW", "Ionity"), mergePauseMinutes = 30, chargeLimit = 80,
            selectedVehicleId = car, setupDone = true, termsAccepted = 11, notesAsked = true, unitsChosen = true, remindFrost = true, mapArrow = true, map3d = true) }
        backup.auto = true; backup.folder = "content://com.android.externalstorage.documents/tree/primary%3AProbe"; backup.folderName = "Probe"; backup.last = now - 86400
        r.putKv("probe", "1")
        android.util.Log.i("PROBE", "seeded $n trips $c charges")
    }
}
'''
open(f,'w').write(s)
