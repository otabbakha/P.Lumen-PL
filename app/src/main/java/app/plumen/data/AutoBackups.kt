package app.plumen.data

/** Which files the automatic backup wrote and how its last runs went; without anything of Android, see [Backup]. */
data class AutoBackups(
    /** Addresses of the files, oldest first. Only these are ever deleted. */
    val written: List<String> = emptyList(),
    /** How many of them stay; [ALL] keeps every one. */
    val keep: Int = ALL,
    /** When the last run failed (seconds); 0 once one has worked again. */
    val failedAt: Long = 0,
) {
    /** The new, checked file [address]: the failure is over. */
    fun worked(address: String) = copy(written = written - address + address, failedAt = 0)

    /** What is over the number to keep; only looked at after a backup that worked. */
    fun surplus(): List<String> = if (keep <= ALL) emptyList() else written.dropLast(keep)

    fun without(gone: Collection<String>) = copy(written = written - gone.toSet())

    fun failed(now: Long) = copy(failedAt = now)

    /** One notification per series of failures. */
    val tell: Boolean get() = failedAt == 0L

    companion object {
        const val ALL = 0
        val CHOICES = listOf(5, 10, 20, ALL)
    }
}
