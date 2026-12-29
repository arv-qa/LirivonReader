package com.arvqa.novelreader.storage

import com.arvqa.novelreader.feedback.SessionLog
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val PREFIX = "Lirivon-backup-"

/** From when the app was called NovelReader. */
private const val OLD_PREFIX = "NovelReader-backup-"
private const val DAYS_KEPT = 3
private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

/** The automatic backups, in the folder [find] gives. The methods use storage, so call them off the main thread. */
class BackupFolder(find: () -> File) {
    private val dir by lazy(find)

    /** Saves [text] as a new backup, then deletes the older ones that [outdated] names. */
    fun save(text: String, now: LocalDateTime = LocalDateTime.now()) {
        dir.mkdirs()
        val file = File(dir, backupName(now))
        val temp = File(dir, "backup.tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) throw IOException("The backup can't be written")
        outdated(files().map { it.name }).forEach { File(dir, it).delete() }
    }

    /** When the newest backup was made, or null when there is none. */
    fun lastAt(): LocalDateTime? = files().firstNotNullOfOrNull { runCatching { LocalDateTime.parse(stamp(it.name).removeSuffix(".json"), STAMP) }.getOrNull() }

    /** Whether the phone has too little room left for a backup. */
    fun isFull(): Boolean = dir.usableSpace < 1024 * 1024

    /** The backups, newest first. */
    fun files(): List<File> = dir.listFiles().orEmpty().filter { isBackupName(it.name) }.sortedByDescending { stamp(it.name) }
}

/** Moves the backups in [from] to [to], then deletes [from] if nothing else is in it. */
internal fun moveBackups(from: File, to: File) {
    val files = from.listFiles().orEmpty().filter { isBackupName(it.name) }
    val moved = files.count { it.renameTo(File(to, it.name)) }
    if (files.isNotEmpty()) SessionLog.log("Storage: moved $moved of ${files.size} backups")
    from.delete()
}

internal fun backupName(at: LocalDateTime) = "$PREFIX${STAMP.format(at)}.json"

internal fun isBackupName(name: String) = (name.startsWith(PREFIX) || name.startsWith(OLD_PREFIX)) && name.endsWith(".json")

/** When the backup [name] was made, as text that sorts by time. */
private fun stamp(name: String) = name.removePrefix(PREFIX).removePrefix(OLD_PREFIX)

/** Of the backups [names], those not needed: all but the last one of each of the last [DAYS_KEPT] days with one. */
internal fun outdated(names: List<String>): Set<String> {
    val lastOfDay = names.filter(::isBackupName).sortedByDescending(::stamp).distinctBy { stamp(it).take("yyyy-MM-dd".length) }
    return names.filter(::isBackupName).toSet() - lastOfDay.take(DAYS_KEPT).toSet()
}
