package app.plumen.car

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/** Navigation apps on this phone that can open a place ("geo:" link). */
object NavApps {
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
