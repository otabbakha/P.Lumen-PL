package app.plumen.navi

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat

/** The phone's own GPS, without any Google service. The positions are only kept in memory: never stored, logged or part of a report. */
internal class PhonePosition(private val ctx: Context, private val onFix: (Fix) -> Unit) {
    private val manager = ctx.getSystemService(LocationManager::class.java)
    private var on = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) = onFix(
            Fix(
                l.latitude, l.longitude, if (l.hasSpeed()) l.speed.toDouble() else null, if (l.hasBearing()) l.bearing.toDouble() else null,
                if (l.hasAccuracy()) l.accuracy.toDouble() else 50.0, l.elapsedRealtimeNanos / 1_000_000,
            ),
        )
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
        @Deprecated("Needed before Android 10") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    /** False without the permission or a GPS. Once it runs, calling it again changes nothing. */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (on) return true
        if (!allowed(ctx) || manager == null || LocationManager.GPS_PROVIDER !in manager.allProviders) return false
        on = try { manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper()); true } catch (_: SecurityException) { false }
        return on
    }

    fun stop() { if (on) manager?.removeUpdates(listener); on = false }

    companion object {
        val PERMISSIONS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        fun allowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
