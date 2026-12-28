package app.plumen.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import app.plumen.BuildConfig
import app.plumen.core.AppJson
import app.plumen.core.bool
import app.plumen.core.num
import app.plumen.core.str
import app.plumen.core.isoToEpoch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** One published release with its APK. */
@Serializable
data class AppRelease(
    val version: String,
    val title: String,
    /** As written on GitHub; [ReleaseNotes] takes them apart. */
    val notes: String,
    val prerelease: Boolean,
    val assetId: Long,
    val sizeBytes: Long,
    val publishedAt: Long?,
)

class UpdateException(message: String, val code: Int = 0) : Exception(message)

/**
 * Update channel: releases of the public repository. Stable versions are tagged vX.Y.Z; with
 * "Beta" switched on, the rolling "beta" pre-release (rebuilt on every push) is offered too.
 * No token is needed or stored.
 */
class Updater(private val http: OkHttpClient) {
    private val api = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO}"

    /** The newest release above the installed version, or null when up to date. */
    suspend fun check(beta: Boolean): AppRelease? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$api/releases?per_page=30")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        val body = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw UpdateException("http ${r.code}", r.code)
            r.body?.string().orEmpty()
        }
        val list = AppJson.parseToJsonElement(body) as? JsonArray ?: throw UpdateException("response")
        list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            if (o.bool("draft") == true) return@mapNotNull null
            val pre = o.bool("prerelease") == true
            if (pre && !beta) return@mapNotNull null
            val tag = o.str("tag_name") ?: return@mapNotNull null
            // The rolling "beta" release carries its version in the name ("P.Lumen 1.2.4-beta.3").
            val version = if (tag == BETA_TAG) o.str("name")?.substringAfterLast(' ') ?: return@mapNotNull null
                else tag.removePrefix("v")
            val asset = (o["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { it.str("name").orEmpty().endsWith(".apk") } ?: return@mapNotNull null
            AppRelease(
                version = version,
                title = o.str("name") ?: tag,
                notes = o.str("body").orEmpty(),
                prerelease = pre,
                assetId = asset.num("id")?.toLong() ?: return@mapNotNull null,
                sizeBytes = asset.num("size")?.toLong() ?: 0,
                publishedAt = isoToEpoch(o.str("published_at")),
            )
        }
            .filter { Version.compare(it.version, BuildConfig.VERSION_NAME) > 0 }
            .maxWithOrNull { a, b -> Version.compare(a.version, b.version) }
    }

    /** What Google Play gives out by now; null without an answer. */
    suspend fun playVersions(): PlayVersions? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url("https://raw.githubusercontent.com/${BuildConfig.UPDATE_REPO}/${PlayVersions.SOURCE}").build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string()?.let(PlayVersions::parse) else null
            }
        } catch (_: IOException) { null }
    }

    /** The open test in Google Play; null without an answer. */
    suspend fun playTest(): PlayTest? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("https://raw.githubusercontent.com/${BuildConfig.UPDATE_REPO}/main/play.json").build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string()?.let(PlayTest::parse) else null
            }
        }.getOrNull()
    }

    /** Downloads the APK into the app cache; [progress] receives 0..1. */
    suspend fun download(ctx: Context, release: AppRelease, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "p-lumen-${release.version}.apk")
        val req = Request.Builder().url("$api/releases/assets/${release.assetId}")
            .header("Accept", "application/octet-stream")
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw UpdateException("http ${r.code}", r.code)
            val b = r.body ?: throw UpdateException("empty")
            val total = b.contentLength().takeIf { it > 0 } ?: release.sizeBytes
            b.byteStream().use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        }
        if (target.length() < 1024) throw IOException("download")
        target
    }

    companion object {
        /** Tag of the rolling pre-release that every CI build updates (see .github/workflows). */
        const val BETA_TAG = "beta"

        /** True when Android lets this app start installs; otherwise opens the matching system setting. */
        fun canInstall(ctx: Context): Boolean {
            if (ctx.packageManager.canRequestPackageInstalls()) return true
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }
            return false
        }

        /** Hands the APK to the system installer; Android asks the user to confirm. */
        fun install(ctx: Context, apk: File) {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        }
    }
}

/** Semantic version comparison ("1.2.10" > "1.2.9", "1.0.0" > "1.0.0-beta.2"). */
object Version {
    fun compare(a: String, b: String): Int {
        val (ma, pa) = split(a); val (mb, pb) = split(b)
        for (i in 0 until maxOf(ma.size, mb.size)) {
            val c = (ma.getOrNull(i) ?: 0).compareTo(mb.getOrNull(i) ?: 0)
            if (c != 0) return c
        }
        return when {
            pa == null && pb == null -> 0
            pa == null -> 1
            pb == null -> -1
            else -> comparePre(pa, pb)
        }
    }

    private fun split(v: String): Pair<List<Int>, String?> {
        val clean = v.trim().removePrefix("v")
        val main = clean.substringBefore('-').substringBefore('+')
        val pre = clean.substringAfter('-', "").substringBefore('+').ifEmpty { null }
        return main.split('.').map { it.toIntOrNull() ?: 0 } to pre
    }

    private fun comparePre(a: String, b: String): Int {
        val x = a.split('.'); val y = b.split('.')
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrNull(i) ?: return -1
            val q = y.getOrNull(i) ?: return 1
            val pn = p.toIntOrNull(); val qn = q.toIntOrNull()
            val c = when {
                pn != null && qn != null -> pn.compareTo(qn)
                pn != null -> -1
                qn != null -> 1
                else -> p.compareTo(q)
            }
            if (c != 0) return c
        }
        return 0
    }
}
