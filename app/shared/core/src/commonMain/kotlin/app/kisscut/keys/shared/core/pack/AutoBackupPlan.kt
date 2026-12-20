package app.kisscut.keys.shared.core.pack

/** How often the automatic backup runs (docs/IMPORT_EXPORT.md, Automatic backup). [key] is the stored value. */
enum class BackupFrequency(val key: String, val periodMillis: Long) {
    DAILY("daily", DAY_MILLIS),
    WEEKLY("weekly", 7 * DAY_MILLIS),
    ;

    companion object {
        /** Unknown or missing values mean [DAILY]. */
        fun of(key: String?): BackupFrequency = entries.firstOrNull { it.key == key } ?: DAILY
    }
}

private const val DAY_MILLIS = 24L * 60 * 60 * 1000

/**
 * The rules of the automatic backup: its file names, when one is due, and which old ones to delete. Only files
 * named by [fileName] are ever deleted, so the user's own backups in the same folder are safe.
 */
object AutoBackupPlan {
    /** How many automatic backups stay in the folder (user's call, 2026-12-20). */
    const val KEEP = 2

    const val PREFIX = "kisscut-auto-"
    const val EXTENSION = ".stickerpack"

    /** A run this much before the period is up still counts: the system starts jobs a little early or late. */
    const val EARLY_MILLIS = 2L * 60 * 60 * 1000

    /**
     * `kisscut-auto-2026-12-20-031005.stickerpack` for [epochMillis] in local time, [offsetMillis] from UTC. The
     * names sort by time, oldest first.
     */
    fun fileName(epochMillis: Long, offsetMillis: Long): String {
        val local = epochMillis + offsetMillis
        val days = local.floorDiv(DAY_MILLIS)
        val second = (local.mod(DAY_MILLIS) / 1000).toInt()
        val (y, m, d) = civilDate(days)
        val time = pad(second / 3600) + pad(second / 60 % 60) + pad(second % 60)
        return PREFIX + pad(y, 4) + "-" + pad(m) + "-" + pad(d) + "-" + time + EXTENSION
    }

    /** Whether [name] is an automatic backup this app wrote. */
    fun isAutomatic(name: String): Boolean =
        name.startsWith(PREFIX) && name.endsWith(EXTENSION) && name.length == fileName(0, 0).length

    /**
     * Whether a backup is due at [now]: never backed up, or the period since [lastMillis] is up (less
     * [EARLY_MILLIS]). A clock set back also counts as due.
     */
    fun isDue(lastMillis: Long?, now: Long, frequency: BackupFrequency): Boolean {
        if (lastMillis == null || now < lastMillis) return true
        return now - lastMillis >= frequency.periodMillis - EARLY_MILLIS
    }

    /**
     * The automatic backups in [names] to delete once [written] is safely in the folder: [written] and the newest
     * of the others stay ([KEEP] in all), even when a clock set back gave [written] an older name. Other files are
     * left alone.
     */
    fun toDelete(names: List<String>, written: String): List<String> =
        names.filter { isAutomatic(it) && it != written }.distinct().sortedDescending().drop(KEEP - 1)

    private fun pad(n: Int, width: Int = 2) = n.toString().padStart(width, '0')

    /** Year, month, day of [days] since 1970-01-01 (proleptic Gregorian; Howard Hinnant's algorithm). */
    private fun civilDate(days: Long): Triple<Int, Int, Int> {
        val z = days + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
        return Triple(y, m, d)
    }
}
