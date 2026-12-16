package ru.doctorakb

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class UsbTesterBackupValidatorTest {
    private fun record(id: String = "reading-1", timestamp: Number = 1_765_000_000_000L) =
        JSONObject()
            .put("id", id)
            .put("adapterName", "PD adapter")
            .put("cableName", "USB-C cable")
            .put("voltageV", 9.0)
            .put("currentA", 2.0)
            .put("recordedAt", timestamp)

    @Test
    fun acceptsValidExternalMeterBackupRecord() {
        UsbTesterBackupValidator.validate(JSONArray().put(record()).toString())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTimestampOutsideLongRange() {
        UsbTesterBackupValidator.validate(JSONArray().put(record(timestamp = 1.0e300)).toString())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsFractionalTimestamp() {
        UsbTesterBackupValidator.validate(JSONArray().put(record(timestamp = 1_765_000_000_000.5)).toString())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateIds() {
        UsbTesterBackupValidator.validate(JSONArray().put(record()).put(record()).toString())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownFields() {
        UsbTesterBackupValidator.validate(
            JSONArray().put(record().put("unexpected", true)).toString()
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfRangeVoltage() {
        UsbTesterBackupValidator.validate(
            JSONArray().put(record().put("voltageV", 60.0)).toString()
        )
    }
    
    @Test
    fun acceptsNewMeasurementPointAndLegacyRecordWithoutIt() {
        val newRecord = record().put("measurementPoint", "ADAPTER_OUTPUT")
        UsbTesterBackupValidator.validate(JSONArray().put(newRecord).toString())
        UsbTesterBackupValidator.validate(JSONArray().put(record()).toString())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownMeasurementPoint() {
        UsbTesterBackupValidator.validate(
            JSONArray().put(record().put("measurementPoint", "INSIDE_PHONE")).toString()
        )
    }
}
