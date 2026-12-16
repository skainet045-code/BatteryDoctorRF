package ru.doctorakb

import org.junit.Assert.assertThrows
import org.junit.Test

class CableTestBackupValidatorTest {
    @Test
    fun acceptsCurrentRecordsAndLegacyRecordsWithoutIds() {
        CableTestBackupValidator.validate(
            """[
                {"id":"cable-1","name":"USB-C","averageCurrentMa":1800.5,"stabilityPercent":96,
                 "sampleCount":30,"recordedAt":1765000000000,"averagePowerWatts":8.2,
                 "batteryPercent":75,"temperatureC":34.5},
                {"name":"Старый замер","averageCurrentMa":900,"stabilityPercent":80,
                 "sampleCount":10,"recordedAt":1765000000001}
            ]"""
        )
    }

    @Test
    fun rejectsNonObjectRecordsAndUnknownOrMissingFields() {
        assertThrows(IllegalArgumentException::class.java) {
            CableTestBackupValidator.validate("""[1]""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CableTestBackupValidator.validate(
                """[{"id":"a","name":"Cable","averageCurrentMa":1000,"stabilityPercent":90,
                    "sampleCount":10,"recordedAt":1765000000000,"unexpected":true}]"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            CableTestBackupValidator.validate(
                """[{"name":"Cable","averageCurrentMa":1000,"stabilityPercent":90,"sampleCount":10}]"""
            )
        }
    }

    @Test
    fun rejectsInvalidRangesTypesAndDuplicateIds() {
        val base = """"id":"same","name":"Cable","averageCurrentMa":1000,
            "stabilityPercent":90,"sampleCount":10,"recordedAt":1765000000000"""
        assertThrows(IllegalArgumentException::class.java) {
            CableTestBackupValidator.validate("""[{$base,"batteryPercent":101}]""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CableTestBackupValidator.validate("""[{$base,"averagePowerWatts":"8.2"}]""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CableTestBackupValidator.validate("""[{$base},{$base}]""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CableTestBackupValidator.validate("""[{${base.replace("90", "101")}}]""")
        }
    }

    @Test
    fun rejectsMoreThanFiftyRecords() {
        val record = """{"name":"Cable","averageCurrentMa":1000,"stabilityPercent":90,
            "sampleCount":10,"recordedAt":1765000000000}"""
        val raw = (1..51).joinToString(prefix = "[", postfix = "]") { record }
        assertThrows(IllegalArgumentException::class.java) {
            CableTestBackupValidator.validate(raw)
        }
    }
}
