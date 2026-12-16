package cl.inacap.torreiot

import cl.inacap.torreiot.model.*
import org.junit.Assert.*
import org.junit.Test

class CommandPolicyTest {
    @Test fun rejectsExpiredAndFutureCommands() {
        assertFalse(CommandPolicy.accepts("armed", true, 1000, 10000, 11001))
        assertFalse(CommandPolicy.accepts("armed", true, 5000, 10000, 1000))
        assertFalse(CommandPolicy.accepts("armed", true, 1000, 0, 1000))
        assertTrue(CommandPolicy.accepts("armed", true, 1000, 10000, 11000))
    }
    @Test fun validatesTypesAndLimits() {
        assertFalse(CommandPolicy.validValue("thresholdCm", 9))
        assertFalse(CommandPolicy.validValue("thresholdCm", 101))
        assertFalse(CommandPolicy.validValue("thresholdCm", 4294967326L))
        assertFalse(CommandPolicy.validValue("thresholdCm", 20.5))
        assertFalse(CommandPolicy.validValue("thresholdCm", "30"))
        assertFalse(CommandPolicy.validValue("armed", 1))
        assertFalse(CommandPolicy.validValue("silence", false))
        assertFalse(CommandPolicy.validValue("unknown", true))
        assertTrue(CommandPolicy.validValue("thresholdCm", 10L))
        assertTrue(CommandPolicy.validValue("thresholdCm", 100L))
    }
    @Test fun silenceKeepsSurveillanceAndDistance() {
        val result = CommandPolicy.apply(TowerState(sounding = true, distance = 22), "silence", true)
        assertFalse(result.sounding)
        assertTrue(result.armed)
        assertEquals(22, result.distance)
    }
    @Test fun disarmStopsAlarmAndMarksPaused() {
        val result = CommandPolicy.apply(TowerState(sounding = true), "armed", false)
        assertFalse(result.armed)
        assertFalse(result.sounding)
        assertEquals("PAUSADO", result.mode)
    }
}
