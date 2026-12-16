package cl.inacap.torreiot

import cl.inacap.torreiot.model.*
import org.junit.Assert.*
import org.junit.Test

class LiveHistoryTest {
    @Test fun notificationOncePerAlarmIncludingMutedAndRestored() {
        val history = LiveHistory()
        val first = frame("ALERTA",1000)
        assertTrue(history.observe(first,1000))
        assertTrue(history.events.first().isProximityAlarm())
        val restored = LiveHistory(history.encode())
        assertFalse(restored.observe(frame("ALERTA",2000),2000))
        assertTrue(restored.observe(frame("PRECAUCION",3000),3000))
        assertFalse(restored.events.first().isProximityAlarm())
        val muted = frame("ALERTA",4000).copy(state = first.state.copy(sounding = false))
        assertTrue(restored.observe(muted,4000))
        assertTrue(restored.events.first().isProximityAlarm())
        assertFalse(restored.observe(frame("ALERTA",5000),5000))
    }
    private fun frame(mode: String, t: Long, cm: Int? = 7) = LaboratoryReading(
        TowerState(mode = mode, distance = cm, angle = 76, sounding = mode == "ALERTA"),
        "HCSR04_01", t, t, true)

    @Test fun storesOneAlarmAndRestoresItAfterRestart() {
        val history = LiveHistory()
        history.observe(frame("NORMAL",1000,205),1000)
        history.observe(frame("ALERTA",2000),2000)
        assertFalse(history.observe(frame("ALERTA",3000,6),3000))
        history.observe(frame("NORMAL",4000,90),4000)
        val restored = LiveHistory(history.encode())
        assertEquals(listOf("RECUPERADO","ALARMA_SONORA","LECTURA_INICIAL"), restored.events.map { it.type })
        assertEquals(7, restored.events[1].distance)
        assertFalse(restored.observe(frame("NORMAL",4000),4000))
    }
    @Test fun ignoresExpiredSamplesAndDoesNotInferRecoveryFromLostEcho() {
        val history = LiveHistory()
        assertFalse(history.observe(frame("ALERTA",1000),20000))
        assertFalse(history.observe(frame("NORMAL",20000).copy(live=false),20000))
        history.observe(frame("ALERTA",21000),21000)
        history.observe(frame("SIN_MEDICION",22000,null),22000)
        assertNull(LiveHistory(history.encode()).events.first().distance)
        history.observe(frame("NORMAL",23000,80),23000)
        assertFalse(history.events.any { it.type == "RECUPERADO" })
    }
    @Test fun limitsHistoryAndRejectsOutOfOrderReadings() {
        val history = LiveHistory()
        for (t in 1L..110L) history.observe(frame(if(t%2L==0L) "ALERTA" else "NORMAL",t),t)
        assertFalse(history.observe(frame("NORMAL",108),110))
        assertEquals(100, history.events.size)
        assertEquals(11L, history.events.last().time)
    }
}
