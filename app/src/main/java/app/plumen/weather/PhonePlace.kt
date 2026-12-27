package app.plumen.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Where the phone is, roughly (about 1 km), from Android itself. Only for the weather on the open vehicle page:
 * the place is never stored, logged or part of a report.
 */
object PhonePlace {
    private const val FRESH_MS = 5 * 60_000L
    private const val USABLE_MS = 30 * 60_000L
    private const val WAIT_MS = 15_000L

    fun allowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Null without the permission, with location turned off, or when the phone does not find itself. */
    @SuppressLint("MissingPermission")
    suspend fun find(ctx: Context): Pair<Double, Double>? {
        if (!allowed(ctx)) return null
        val m = ctx.getSystemService(LocationManager::class.java) ?: return null
        return try {
            if (!LocationManagerCompat.isLocationEnabled(m)) return null
            val known = m.allProviders.mapNotNull { runCatching { m.getLastKnownLocation(it) }.getOrNull() }.minByOrNull(::age)
            val place = known?.takeIf { age(it) < FRESH_MS } ?: current(ctx, m) ?: known?.takeIf { age(it) < USABLE_MS }
            place?.let { round(it.latitude) to round(it.longitude) }
        } catch (_: SecurityException) { null }
    }

    /** About 1 km, as it goes to the weather service: more is not even kept in memory. */
    internal fun round(v: Double) = (v * 100).roundToInt() / 100.0

    private fun age(l: Location) = SystemClock.elapsedRealtime() - l.elapsedRealtimeNanos / 1_000_000

    @SuppressLint("MissingPermission")
    private suspend fun current(ctx: Context, m: LocationManager): Location? {
        val provider = listOfNotNull(LocationManager.FUSED_PROVIDER.takeIf { Build.VERSION.SDK_INT >= 31 }, LocationManager.NETWORK_PROVIDER)
            .firstOrNull { it in m.allProviders && m.isProviderEnabled(it) } ?: return null
        return withTimeoutOrNull(WAIT_MS) {
            suspendCancellableCoroutine { c ->
                val stop = CancellationSignal()
                c.invokeOnCancellation { stop.cancel() }
                LocationManagerCompat.getCurrentLocation(m, provider, stop, ContextCompat.getMainExecutor(ctx)) { if (c.isActive) c.resume(it) }
            }
        }
    }
}
