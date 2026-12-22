package ru.doctorakb

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPreferenceSchemaTest {
    @Test
    fun rejectsWrongTypesForKnownSettings() {
        assertFalse(BackupPreferenceSchema.isValid(
            BackupPreferenceSchema.Kind.INTEGER, "1"
        ))
        assertFalse(BackupPreferenceSchema.isValid(
            BackupPreferenceSchema.Kind.BOOLEAN, 1
        ))
        assertFalse(BackupPreferenceSchema.isValid(
            BackupPreferenceSchema.Kind.STRING, true
        ))
    }

    @Test
    fun acceptsNumericLongValuesAndRestorationCanNormalizeTheirStorageType() {
        assertTrue(BackupPreferenceSchema.isValid(
            BackupPreferenceSchema.Kind.LONG, 1_000L
        ))
        assertTrue(BackupPreferenceSchema.isValid(
            BackupPreferenceSchema.Kind.LONG, 1_765_000_000_000L
        ))
    }

    @Test
    fun mapsAllNewSettingsAndAuxiliaryPreferenceKeys() {
        assertTrue(BackupPreferenceSchema.kindFor(
            "doctor_akb_settings", "voice_alerts_migration_version"
        ) == BackupPreferenceSchema.Kind.INTEGER)
        assertTrue(BackupPreferenceSchema.kindFor(
            "doctor_akb_settings", "auto_start_on_power"
        ) == BackupPreferenceSchema.Kind.BOOLEAN)
        assertTrue(BackupPreferenceSchema.kindFor(
            "doctor_akb_settings", "session_metrics_reset_at"
        ) == BackupPreferenceSchema.Kind.LONG)
        assertTrue(BackupPreferenceSchema.kindFor(
            "doctor_akb_idle_drain", "completed_intervals"
        ) == BackupPreferenceSchema.Kind.STRING)
    }
}
