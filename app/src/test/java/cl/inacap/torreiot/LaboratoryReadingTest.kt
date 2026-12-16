package cl.inacap.torreiot

import cl.inacap.torreiot.model.LaboratoryReading
import org.junit.Assert.*
import org.junit.Test

class LaboratoryReadingTest {
    private fun sample() = mutableMapOf<String, Any>("source" to "laboratory", "publisher" to "console_lab",
        "ownerUid" to "owner", "sensorId" to "HCSR04_01", "distanceCm" to 25L, "angle" to 90L,
        "thresholdCm" to 30L, "pir" to true, "armed" to true, "sounding" to true, "state" to "ALARMA",
        "measuredAt" to 1000L, "receivedAt" to 2000L)
    @Test fun staticReadingKeepsOldDatesAndExactValues() {
        val reading = LaboratoryReading.parse(sample(), "owner")!!
        assertEquals(25, reading.state.distance)
        assertEquals(1000L, reading.measuredAt)
        assertEquals(2000L, reading.receivedAt)
    }
    @Test fun rejectsOtherOwnerAndSimulatorSource() {
        assertNull(LaboratoryReading.parse(sample(), "other"))
        assertNull(LaboratoryReading.parse(sample().apply { put("source", "android_simulator") }, "owner"))
    }
    @Test fun rejectsMalformedValuesInsteadOfInventingReadings() {
        for ((key,value) in listOf("pir" to "true", "distanceCm" to 25.5, "angle" to 200,
            "state" to "UNKNOWN", "receivedAt" to 500, "sensorId" to "")) {
            assertNull(key, LaboratoryReading.parse(sample().apply { put(key,value) }, "owner"))
        }
    }
    @Test fun missingEchoIsNotZeroDistance() {
        assertNull(LaboratoryReading.parse(sample().apply { put("distanceCm", -1) }, "owner")!!.state.distance)
    }
    @Test fun physicalTowerUsesFullRangeAndExpires() {
        val data = sample().apply {
            put("source","hardware"); put("publisher","esp32_uart"); put("state","PRECAUCION")
            remove("pir"); put("angle",180L)
        }
        val reading = LaboratoryReading.parse(data,"owner")!!
        assertTrue(reading.current(3000L))
        val usb = LaboratoryReading.parse(data.apply { put("publisher","pc_usb") }, "owner")!!
        assertTrue(usb.live)
        assertEquals(180, usb.state.angle)
        assertEquals("PRECAUCION", usb.state.mode)
        assertFalse(reading.current(18000L))
        assertTrue(LaboratoryReading.parse(sample(),"owner")!!.current(18000L))
        assertNull(LaboratoryReading.parse(data.apply { put("publisher","console_lab") },"owner"))
    }
}
