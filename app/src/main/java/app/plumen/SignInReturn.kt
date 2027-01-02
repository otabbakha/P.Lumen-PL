package app.plumen

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The way back from the sign-in page. Next to the usual P.Lumen both apps would listen to the same address: this one
 * only does so while its own sign-in is under way, so the other one is never in question otherwise.
 */
internal object SignInReturn {
    fun open(ctx: Context) = set(ctx, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
    fun close(ctx: Context) = set(ctx, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)

    private fun set(ctx: Context, state: Int) {
        if (!BuildConfig.BESIDE) return
        val name = ComponentName(ctx.packageName, "app.plumen.SignInReturn")
        val pm = ctx.packageManager
        if (pm.getComponentEnabledSetting(name) != state) pm.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP)
    }
}
