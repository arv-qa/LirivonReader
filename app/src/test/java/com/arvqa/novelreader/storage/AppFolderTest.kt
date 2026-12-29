package com.arvqa.novelreader.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

class AppFolderTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val from by lazy { File(temp.root, "downloads") }
    private val to by lazy { File(temp.root, "app/Chapters/Novels") }

    private fun write(dir: File, name: String, text: String) = File(dir, name).apply { parentFile!!.mkdirs() }.writeText(text)

    @Test
    fun movesEveryFileAndThenLeavesTheNewFolderAlone() {
        write(from, "a.txt", "one")
        write(from, "quarantine/b.txt", "two")
        assertEquals(to, moveFolder(from, to))
        assertEquals("one", File(to, "a.txt").readText())
        assertEquals("two", File(to, "quarantine/b.txt").readText())
        assertEquals(listOf("app"), temp.root.list()!!.toList())

        write(to, "a.txt", "newer")
        assertEquals(to, moveFolder(from, to))
        assertEquals("newer", File(to, "a.txt").readText())
    }

    @Test
    fun countsTheBytesInFolders() {
        write(from, "a.txt", "one")
        write(from, "quarantine/b.txt", "four")
        write(to, "c.txt", "12")
        assertEquals(9L, sizeOf(from, to, File(temp.root, "missing")))
    }

    @Test
    fun saysWhenTheNewestBackupWasMade() {
        val folder = BackupFolder { from }
        assertEquals(null, folder.lastAt())
        folder.save("{}", LocalDateTime.of(2026, 12, 28, 21, 5))
        folder.save("{}", LocalDateTime.of(2026, 12, 29, 9, 41, 7))
        val at = folder.lastAt()!!
        assertEquals(LocalDateTime.of(2026, 12, 29, 9, 41, 7), at)
        assertTrue(timeText(at, at.toLocalDate()).startsWith("Today, 9:41"))
        assertTrue(timeText(at, at.toLocalDate().plusDays(1)).startsWith("Yesterday, "))
        assertTrue("2026" in timeText(at, at.toLocalDate().plusDays(2)))
    }

    @Test
    fun startsAgainAfterStoppingHalfway() {
        write(from, "a.txt", "whole")
        write(to, "a.txt", "wh")
        assertEquals(to, moveFolder(from, to))
        assertEquals("whole", File(to, "a.txt").readText())
    }

    @Test
    fun aFolderWhoseMoveWasDoneButNotDeletedIsNotMovedAgain() {
        write(File(temp.root, "downloads.moved"), "a.txt", "old")
        write(to, "a.txt", "new")
        assertEquals(to, moveFolder(from, to))
        assertEquals("new", File(to, "a.txt").readText())
        assertFalse(File(temp.root, "downloads.moved").exists())
    }

    @Test
    fun keepsTheOldFolderWhenItCantBeMoved() {
        write(from, "a.txt", "one")
        write(temp.root, "app", "a file where the folder should go")
        assertEquals(from, moveFolder(from, to))
        assertEquals("one", File(from, "a.txt").readText())
    }

    @Test
    fun movesBesideFilesFromAnEarlierInstallation() {
        write(from, "a.txt", "one")
        write(to, "b.txt", "two")
        assertEquals(to, moveFolder(from, to))
        assertEquals(setOf("a.txt", "b.txt"), to.list()!!.toSet())
        assertFalse(from.exists())
    }

    @Test
    fun movesOnlyBackupsOutOfDownload() {
        val old = File(temp.root, "Download/NovelReader")
        val backups = File(temp.root, "Lirivon/Backups").apply { mkdirs() }
        val name = "NovelReader-backup-2026-12-27-090000.json"
        write(old, name, "{}")
        write(old, "mine.txt", "mine")
        moveBackups(old, backups)
        assertEquals("{}", File(backups, name).readText())
        assertEquals(listOf("mine.txt"), old.list()!!.toList())
        File(old, "mine.txt").delete()
        moveBackups(old, backups)
        assertFalse(old.exists())
    }

    @Test
    fun renamesTheFolderFromBeforeTheAppWasRenamed() {
        write(temp.root, "NovelReader/Backups/a.json", "{}")
        write(temp.root, "NovelReader/Chapters/Novels/1.txt", "one")
        val folder = folderIn(temp.root)
        assertEquals(File(temp.root, "Lirivon"), folder)
        assertEquals("{}", File(folder, "Backups/a.json").readText())
        assertEquals("one", File(folder, "Chapters/Novels/1.txt").readText())
        assertEquals(listOf("Lirivon"), temp.root.list()!!.toList())
        assertEquals(folder, folderIn(temp.root))
    }

    @Test
    fun leavesAnotherAppsFolderWithTheOldName() {
        write(temp.root, "NovelReader/theirs.txt", "theirs")
        assertEquals(File(temp.root, "Lirivon"), folderIn(temp.root))
        assertEquals("theirs", File(temp.root, "NovelReader/theirs.txt").readText())
    }

    @Test
    fun ordersBackupsByTimeWhateverTheAppWasCalled() {
        val dir = File(temp.root, "Backups")
        write(dir, "NovelReader-backup-2026-12-27-090000.json", "first")
        write(dir, "NovelReader-backup-2026-12-28-090000.json", "second")
        val backups = BackupFolder { dir }
        assertEquals(listOf("second", "first"), backups.files().map { it.readText() })
        backups.save("third", LocalDateTime.of(2026, 12, 28, 10, 0))
        assertEquals(listOf("third", "first"), backups.files().map { it.readText() })
    }

    @Test
    fun savesABackupAndDeletesOlderOnes() {
        val backups = BackupFolder { File(temp.root, "Backups") }
        (20..24).forEach { backups.save("day $it", LocalDateTime.of(2026, 12, it, 9, 0)) }
        backups.save("later", LocalDateTime.of(2026, 12, 24, 10, 0))
        assertEquals(listOf("later", "day 23", "day 22"), backups.files().map { it.readText() })
        assertEquals(3, File(temp.root, "Backups").list()!!.size)
    }

    @Test
    fun keepsTheLastBackupOfEachOfTheLastThreeDays() {
        val names = listOf(20 to 9, 21 to 9, 21 to 18, 23 to 7, 24 to 8, 24 to 12).map { (day, hour) -> backupName(LocalDateTime.of(2026, 12, day, hour, 5)) }
        assertEquals("Lirivon-backup-2026-12-24-120500.json", names.last())
        val outdated = outdated(names + "holiday.json")
        assertEquals(setOf(names[0], names[1], names[4]), outdated)
        assertTrue(isBackupName(names[2]))
        assertFalse(isBackupName("holiday.json"))
    }
}
