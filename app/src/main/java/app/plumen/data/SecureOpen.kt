package app.plumen.data

import android.content.SharedPreferences

/**
 * Opens the encrypted storage. The phone's key store can fail for a moment or for good; the app has
 * to start either way. Trips, charges and settings are stored elsewhere and are never touched.
 */
internal object SecureOpen {
    class Opened(val prefs: SharedPreferences, val trouble: String?)

    /**
     * Tries [TRIES] times. When that fails, this run keeps everything in memory only, and what is
     * stored stays: the key store may work again next time. If it never worked for [LASTING_MS],
     * [wipe] clears the storage and it begins empty: sign-in and remote control are set up anew.
     */
    fun open(create: () -> SharedPreferences, wipe: () -> Unit, failures: SharedPreferences, now: Long = System.currentTimeMillis(), pause: (Long) -> Unit = { Thread.sleep(it) }): Opened {
        var error: Exception? = null
        repeat(TRIES) { i ->
            if (i > 0) pause(PAUSE_MS)
            try {
                val p = create()
                if (failures.contains(FAILED)) failures.edit().remove(FAILED).apply()
                return Opened(p, error?.let { "worked at try ${i + 1}, ${it.javaClass.simpleName}" })
            } catch (e: Exception) { error = e }
        }
        val name = error?.javaClass?.simpleName
        val since = failures.getLong(FAILED, 0L)
        if (since > 0 && now - since >= LASTING_MS) try {
            wipe()
            val p = create()
            failures.edit().remove(FAILED).apply()
            return Opened(p, "started empty, $name")
        } catch (e: Exception) { return Opened(MemoryPrefs(), "not usable, ${e.javaClass.simpleName}") }
        // At once: the app may not live long enough for a write in the background.
        // The first failure counts; a clock set back starts anew.
        if (since == 0L || now < since) failures.edit().putLong(FAILED, now).commit()
        return Opened(MemoryPrefs(), "in memory only, $name")
    }

    /** When it first failed, since it last worked. */
    private const val FAILED = "failed_at"
    /** The app starts often in the background, so the number of failed starts says nothing. */
    private const val LASTING_MS = 3_600_000L
    private const val TRIES = 3
    private const val PAUSE_MS = 200L
}

/** Preferences that are gone when the app ends. */
internal class MemoryPrefs : SharedPreferences {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Any>()
    override fun getAll(): Map<String, *> = map.toMap()
    override fun getString(key: String, def: String?): String? = map[key] as? String ?: def
    @Suppress("UNCHECKED_CAST") override fun getStringSet(key: String, def: Set<String>?): Set<String>? = map[key] as? Set<String> ?: def
    override fun getInt(key: String, def: Int): Int = map[key] as? Int ?: def
    override fun getLong(key: String, def: Long): Long = map[key] as? Long ?: def
    override fun getFloat(key: String, def: Float): Float = map[key] as? Float ?: def
    override fun getBoolean(key: String, def: Boolean): Boolean = map[key] as? Boolean ?: def
    override fun contains(key: String): Boolean = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun edit(): SharedPreferences.Editor = Edit()

    private inner class Edit : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private var all = false
        private fun set(key: String, value: Any?) = apply { changes[key] = value }
        override fun putString(key: String, value: String?) = set(key, value)
        override fun putStringSet(key: String, value: Set<String>?) = set(key, value)
        override fun putInt(key: String, value: Int) = set(key, value)
        override fun putLong(key: String, value: Long) = set(key, value)
        override fun putFloat(key: String, value: Float) = set(key, value)
        override fun putBoolean(key: String, value: Boolean) = set(key, value)
        override fun remove(key: String) = set(key, null)
        override fun clear() = apply { all = true }
        override fun commit(): Boolean {
            if (all) map.clear()
            changes.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
            return true
        }
        override fun apply() { commit() }
    }
}
