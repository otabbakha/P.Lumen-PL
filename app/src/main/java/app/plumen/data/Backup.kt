package app.plumen.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.room.withTransaction
import app.plumen.BuildConfig
import app.plumen.core.AppJson
import app.plumen.core.AppLog
import app.plumen.core.LogEvent
import app.plumen.db.AppDatabase
import app.plumen.db.Charge
import app.plumen.db.KeyValue
import app.plumen.db.Trip
import app.plumen.domain.ServiceLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** What a backup holds, shown before restoring. */
data class BackupInfo(val created: Long, val vehicles: Int, val trips: Int, val charges: Int, val appVersion: String)

@Serializable
private data class BackupFile(
    val format: String = FORMAT,
    val version: Int = 1,
    val created: Long,
    val app: String,
    val settings: Map<String, JsonElement>,
    val trips: List<Trip>,
    val charges: List<Charge>,
    val kv: List<KeyValue>,
)

private const val FORMAT = "plumen-backup"
private const val MIME = "application/octet-stream"
/** In the phone's shared storage: it stays when the app is removed. */
private const val OWN_FOLDER = "Download/P.Lumen"

/**
 * One-file backup (.plumen, gzip-compressed JSON) of trips, charges, cached vehicle data and all
 * settings. Sign-in data, the remote PIN and tokens are never included: they stay in the phone's
 * encrypted storage, so after restoring on a new phone you sign in once.
 */
class Backup(private val ctx: Context, private val db: AppDatabase, private val settings: Settings) {
    /** Choices about backups themselves; kept on this phone only (not inside a backup). */
    private val local = ctx.getSharedPreferences("backup_local", Context.MODE_PRIVATE)
    var auto: Boolean
        get() = local.getBoolean("auto", false)
        set(v) { local.edit().putBoolean("auto", v).apply() }
    var folder: String?
        get() = local.getString("folder", null)
        set(v) { local.edit().putString("folder", v).apply() }
    var folderName: String?
        get() = local.getString("folder_name", null)
        set(v) { local.edit().putString("folder_name", v).apply() }
    /** The automatic backups; see [AutoBackups]. */
    var made: AutoBackups
        get() = AutoBackups(local.getString("written", null)?.split('\n').orEmpty().filter { it.isNotEmpty() }, local.getInt("keep", AutoBackups.ALL), local.getLong("failed_at", 0))
        private set(v) { local.edit().putString("written", v.written.joinToString("\n")).putInt("keep", v.keep).putLong("failed_at", v.failedAt).apply() }
    private val _changed = MutableStateFlow(0)
    /** Counts up when an automatic backup has worked or failed. */
    val changed: StateFlow<Int> = _changed
    /** Without a chosen folder the automatic backups go to [OWN_FOLDER]; older Android versions only allow a chosen one. */
    val needsFolder: Boolean get() = folder == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
    val place: String? get() = folderName ?: OWN_FOLDER.takeIf { folder == null && !needsFolder }
    fun keep(n: Int) { made = made.copy(keep = n) }
    var last: Long
        get() = local.getLong("last", 0)
        set(v) { local.edit().putLong("last", v).apply() }

    fun fileName(now: Long = System.currentTimeMillis()): String =
        "p-lumen-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now)) + ".plumen"

    /** Writes a backup to [uri] (a document the user picked) and returns its summary. */
    suspend fun write(uri: Uri): BackupInfo = info(logged(uri) { writeFile(uri) })

    private suspend fun <T> logged(uri: Uri, block: suspend () -> T): T = try {
        block().also { AppLog.add(LogEvent.BACKUP_SAVED, displayName(uri) ?: fileName()) }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.add(LogEvent.BACKUP_FAILED, AppLog.reason(e))
        throw e
    }

    private suspend fun writeFile(uri: Uri): BackupFile = withContext(Dispatchers.IO) {
        val dao = db.backup()
        val file = BackupFile(
            created = System.currentTimeMillis() / 1000,
            app = BuildConfig.VERSION_NAME,
            settings = settings.exportAll().mapNotNull { (k, v) -> encode(v)?.let { k to it } }.toMap(),
            trips = dao.trips(),
            charges = dao.charges(),
            kv = dao.kv().filterNot { it.key.startsWith("raw:") },
        )
        val text = AppJson.encodeToString(BackupFile.serializer(), file)
        val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("open")
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        last = file.created
        file
    }

    /** A backup that was read back after writing: [trips] and [charges] are really in it. [name] with its folder, to find it again. */
    data class SafeCopy(val name: String, val created: Long, val trips: Set<Trip>, val charges: Set<app.plumen.db.Charge>)

    /**
     * Writes a backup before saved trips or charges are changed, without asking for a place: into the backup folder
     * if one is chosen and usable, otherwise into the phone's Downloads. Throws unless the file
     * could be read again and holds every trip and charge.
     */
    suspend fun writeSafe(): SafeCopy = withContext(Dispatchers.IO) {
        val name = "p-lumen-" + SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(Date()) + ".plumen"
        folder?.let { f -> runCatching { safeCopy(create(Uri.parse(f), name), name, folderName) }.getOrNull() } ?: safeCopy(downloads(name), name, "Download")
    }

    private suspend fun safeCopy(uri: Uri, name: String, place: String?): SafeCopy = logged(uri) {
        try {
            val written = writeFile(uri)
            val copy = read(uri)
            if (copy.trips.size != written.trips.size || copy.trips.toSet() != written.trips.toSet() || copy.charges.toSet() != written.charges.toSet()) throw IOException("backup incomplete")
            SafeCopy(listOfNotNull(place, displayName(uri) ?: name).joinToString("/"), written.created, copy.trips.toSet(), copy.charges.toSet())
        } catch (e: Exception) {
            // No half backup is left behind.
            runCatching { delete(uri) }
            throw e
        }
    }

    private fun delete(uri: Uri) {
        if (DocumentsContract.isDocumentUri(ctx, uri)) DocumentsContract.deleteDocument(ctx.contentResolver, uri) else ctx.contentResolver.delete(uri, null, null)
    }

    /** A new file in Downloads; before Android 10 (no access without permission) in the app's own folder on the shared storage. */
    private fun downloads(name: String, inOwnFolder: Boolean = false): Uri {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return Uri.fromFile(File(ctx.getExternalFilesDir(null) ?: throw IOException("storage"), name))
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, MIME)
            if (inOwnFolder) put(MediaStore.Downloads.RELATIVE_PATH, OWN_FOLDER)
        }
        return ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IOException("create")
    }

    private fun displayName(uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private fun create(tree: Uri, name: String): Uri {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return DocumentsContract.createDocument(ctx.contentResolver, parent, MIME, name) ?: throw IOException("create")
    }

    /**
     * The automatic backup: into the chosen folder, otherwise into [OWN_FOLDER]. Read again after writing; only then
     * those over the number to keep are deleted. Throws when it did not work, then all others stay.
     */
    suspend fun writeAuto() = withContext(Dispatchers.IO) {
        val name = fileName()
        val f = folder
        if (needsFolder) throw IOException("no folder")
        val uri = if (f != null) create(Uri.parse(f), name) else downloads(name, inOwnFolder = true)
        safeCopy(uri, name, place)
        made = made.worked(uri.toString())
        // One that cannot be deleted now is tried again next time; one that is no longer there is forgotten.
        made = made.without(made.surplus().filter { old -> Uri.parse(old).let { u -> runCatching { delete(u) }; displayName(u) == null } })
        _changed.value++
    }

    /** Notes that the automatic backup failed; true when the user has to be told. */
    fun autoFailed(now: Long): Boolean {
        val tell = made.tell
        made = made.failed(now)
        _changed.value++
        return tell
    }

    /** Reads the summary of a backup without changing anything. */
    suspend fun peek(uri: Uri): BackupInfo = withContext(Dispatchers.IO) { info(read(uri)) }

    /**
     * Restores a backup. [replace]: the trips and charges on this phone are replaced; otherwise
     * both are merged: entries that already exist are not added again, but saved trips get the
     * consumption and battery levels they are missing.
     */
    suspend fun restore(uri: Uri, replace: Boolean): BackupInfo = withContext(Dispatchers.IO) {
        val file = read(uri)
        val dao = db.backup()
        db.withTransaction {
            if (replace) {
                dao.clearTrips(); dao.clearCharges()
                dao.putTrips(file.trips); dao.putCharges(file.charges)
            } else {
                val merge = app.plumen.domain.TripMerge.plan(dao.trips(), file.trips)
                dao.putTrips(merge.insert)
                merge.update.forEach { db.trips().update(it) }
                merge.delete.map { it.id }.chunked(500).forEach { db.trips().deleteByIds(it) }
                val haveC = dao.charges()
                dao.putCharges(file.charges.filter { f -> haveC.none { it.vehicleId == f.vehicleId && it.startTs == f.startTs } && !app.plumen.domain.ChargeDedupe.isDuplicate(f, haveC) }.map { it.copy(id = 0) })
                val plan = app.plumen.domain.ChargeDedupe.plan(dao.charges())
                plan.update.forEach { db.charges().update(it) }
                plan.delete.forEach { db.charges().deleteById(it) }
            }
            // The service log is one row per car: put in as it is, an older backup would take away newer entries.
            dao.putKv(file.kv.map { if (it.key.startsWith(ServiceLog.KEY)) it.copy(value = ServiceLog.merge(db.kv().get(it.key), it.value)) else it })
        }
        settings.importAll(file.settings.mapValues { decode(it.value) })
        info(file)
    }

    private fun read(uri: Uri): BackupFile {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("open")
        val text = input.use { raw ->
            val buf = raw.buffered()
            buf.mark(2)
            val gz = buf.read() == 0x1f && buf.read() == 0x8b
            buf.reset()
            (if (gz) GZIPInputStream(buf) else buf).readBytes().toString(Charsets.UTF_8)
        }
        val file = runCatching { AppJson.decodeFromString(BackupFile.serializer(), text) }.getOrNull()
        if (file == null || file.format != FORMAT) throw IOException("not a P.Lumen backup")
        return file
    }

    private fun info(f: BackupFile) = BackupInfo(
        created = f.created,
        vehicles = (f.trips.map { it.vehicleId } + f.charges.map { it.vehicleId }).toSet().size,
        trips = f.trips.size, charges = f.charges.size, appVersion = f.app,
    )

    // Settings values keep their type: {"t":"s|i|l|f|b|set","v":…}
    private fun encode(v: Any?): JsonElement? {
        val (t, value) = when (v) {
            is String -> "s" to JsonPrimitive(v)
            is Int -> "i" to JsonPrimitive(v)
            is Long -> "l" to JsonPrimitive(v)
            is Float -> "f" to JsonPrimitive(v)
            is Boolean -> "b" to JsonPrimitive(v)
            is Set<*> -> "set" to JsonArray(v.filterIsInstance<String>().map { JsonPrimitive(it) })
            else -> return null
        }
        return JsonObject(mapOf("t" to JsonPrimitive(t), "v" to value))
    }

    private fun decode(e: JsonElement): Any? {
        val o = e as? JsonObject ?: return null
        val t = (o["t"] as? JsonPrimitive)?.contentOrNull
        val v = o["v"]
        val p = v as? JsonPrimitive
        return when (t) {
            "s" -> p?.contentOrNull
            "i" -> p?.longOrNull?.toInt()
            "l" -> p?.longOrNull
            "f" -> p?.doubleOrNull?.toFloat()
            "b" -> p?.booleanOrNull
            "set" -> (v as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet()
            else -> null
        }
    }
}
