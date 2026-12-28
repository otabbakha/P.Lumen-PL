package app.plumen.car

import android.content.Context

/** The apps of the charging networks on this phone. They are only opened: none of them says how to get to one station. The packages are also in the manifest under queries. */
object NetworkApps {
    internal val PACKAGES = mapOf(
        "EnBW" to "com.enbw.ev", "Ionity" to "com.cleevio.ionity.android.app", "Tesla" to "com.teslamotors.tesla",
        "Aral pulse" to "com.aml.evapp.aral", "EWE Go" to "de.ewe.go.app", "Fastned" to "nl.fastned.my",
    )

    /** The network of [c] when there is an app to know for it. */
    internal fun network(c: Charger): String? = PACKAGES.keys.firstOrNull { Chargers.matches(c.operator, setOf(it)) }

    /** The network of [c] when its app is installed here, else null. */
    fun installed(ctx: Context, c: Charger): String? = network(c)?.takeIf { start(ctx, it) != null }

    fun open(ctx: Context, network: String) { start(ctx, network)?.let { runCatching { ctx.startActivity(it) } } }

    private fun start(ctx: Context, network: String) = ctx.packageManager.getLaunchIntentForPackage(PACKAGES.getValue(network))
}
