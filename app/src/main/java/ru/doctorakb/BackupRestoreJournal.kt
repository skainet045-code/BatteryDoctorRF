package ru.doctorakb

import java.io.File
import java.io.FileOutputStream

/**
 * Durable, restart-safe snapshot journal for multi-store backup restoration.
 * A pending snapshot is removed only after the caller has successfully applied it.
 */
internal class BackupRestoreJournal(private val directory: File) {
    private val journalFile = File(directory, JOURNAL_NAME)
    private val temporaryFile = File(directory, "$JOURNAL_NAME.tmp")

    val hasPending: Boolean
        get() = journalFile.exists()

    fun prepare(snapshot: String) {
        check(!journalFile.exists()) { "Незавершённое восстановление уже ожидает обработки." }
        try {
            FileOutputStream(temporaryFile).use { output ->
                output.write(snapshot.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            check(temporaryFile.renameTo(journalFile)) {
                "Не удалось подготовить безопасное восстановление."
            }
        } finally {
            if (temporaryFile.exists()) temporaryFile.delete()
        }
    }

    fun recover(applySnapshot: (String) -> Unit) {
        if (!journalFile.exists()) return
        val snapshot = journalFile.readText(Charsets.UTF_8)
        applySnapshot(snapshot)
        check(journalFile.delete() || !journalFile.exists()) {
            "Не удалось очистить журнал восстановления."
        }
    }

    fun clear() {
        check(journalFile.delete() || !journalFile.exists()) {
            "Не удалось завершить импорт резервной копии."
        }
    }

    private companion object {
        const val JOURNAL_NAME = "backup-restore-journal.json"
    }
}
