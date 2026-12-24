package app.plumen.car

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/** Navigation apps on this phone that can open a place ("geo:" link). */
object NavApps {
    /** What the app does with a route: one place at a time, all stops at once, or all of them after asking. */
    enum class Takes { ONE, ALL, ALL_ASK }

    private const val GOOGLE_MAPS = "com.google.android.apps.maps"

    /** ONE for Waze, for unknown apps and when none is chosen. */
    fun takes(pkg: String): Takes = when (pkg) {
        "net.osmand", "net.osmand.plus" -> Takes.ALL
        GOOGLE_MAPS -> Takes.ALL_ASK
        else -> Takes.ONE
    }

    /** The whole route as a link for [pkg], without a start; null when the app does not take that many stops. */
    fun routeLink(pkg: String, stops: List<Pair<Double, Double>>, dest: Pair<Double, Double>): String? = when (takes(pkg)) {
        Takes.ONE -> null
        Takes.ALL -> "https://osmand.net/map/?end=${point(dest)}" + if (stops.isEmpty()) "" else "&via=" + stops.joinToString(";") { point(it) }
        Takes.ALL_ASK -> if (stops.size > 9) null else "https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=${point(dest).replace(",", "%2C")}" +
            if (stops.isEmpty()) "" else "&waypoints=" + stops.joinToString("%7C") { point(it).replace(",", "%2C") }
    }

    private fun point(p: Pair<Double, Double>) = String.format(java.util.Locale.ROOT, "%.6f,%.6f", p.first, p.second)

    /** Only in the app itself, never in a browser: that would hand the route to a website. */
    fun openRoute(ctx: Context, pkg: String, link: String): Boolean =
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(pkg)) }.isSuccess

    /** The name of the chosen app; null when none is chosen or it is not installed any more. */
    fun label(ctx: Context, pkg: String): String? =
        if (pkg.isEmpty()) null else installed(ctx).firstOrNull { it.first == pkg }?.second

    fun installed(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=0,0"))
        return pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { (pkg, _) -> pkg != ctx.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }
}
