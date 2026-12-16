package ru.doctorakb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupRestoreJournalTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun restoresSnapshotAfterJournalObjectIsRecreated() {
        val directory = temporaryFolder.newFolder("app-files")
        BackupRestoreJournal(directory).prepare("""{"previous":"state"}""")

        var restored: String? = null
        val restartedProcessJournal = BackupRestoreJournal(directory)
        restartedProcessJournal.recover { restored = it }

        assertEquals("""{"previous":"state"}""", restored)
        assertFalse(restartedProcessJournal.hasPending)
    }

    @Test
    fun retainsSnapshotAfterFailedRecoveryAndRetriesItLater() {
        val directory = temporaryFolder.newFolder("app-files")
        val journal = BackupRestoreJournal(directory)
        journal.prepare("previous-backup")

        assertThrows(IllegalStateException::class.java) {
            journal.recover { throw IllegalStateException("simulated restore failure") }
        }
        assertTrue(journal.hasPending)

        var restored: String? = null
        journal.recover { restored = it }

        assertEquals("previous-backup", restored)
        assertFalse(journal.hasPending)
    }

    @Test
    fun retainsCorruptSnapshotWhenApplyingItFails() {
        val directory = temporaryFolder.newFolder("app-files")
        val journal = BackupRestoreJournal(directory)
        journal.prepare("{broken-json")

        assertThrows(IllegalArgumentException::class.java) {
            journal.recover { snapshot ->
                require(snapshot.startsWith("{") && snapshot.endsWith("}")) {
                    "invalid backup snapshot"
                }
            }
        }

        assertTrue(journal.hasPending)
    }

    @Test
    fun refusesToOverwriteAnUnrecoveredSnapshot() {
        val directory = temporaryFolder.newFolder("app-files")
        val journal = BackupRestoreJournal(directory)
        journal.prepare("first-snapshot")

        assertThrows(IllegalStateException::class.java) {
            journal.prepare("second-snapshot")
        }

        var restored: String? = null
        journal.recover { restored = it }
        assertEquals("first-snapshot", restored)
    }
}
