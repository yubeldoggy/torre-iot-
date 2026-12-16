package cl.inacap.torreiot

import cl.inacap.torreiot.model.*
import org.junit.Assert.*
import org.junit.Test

class TowerOrderTest {
    private val order = TowerOrder("id", TowerAction.STOP, 1000)
    private val ack = mapOf("commandId" to "id", "status" to "APPLIED", "type" to "STOP", "appliedAt" to 2000L)

    @Test fun roundTrip() {
        TowerAction.entries.forEach {
            val command = order.copy(action = it)
            assertEquals(command, TowerOrder.parse("id", command.payload()))
        }
    }
    @Test fun rejectLegacyAndWrongExpiry() {
        assertNull(TowerOrder.parse("id", order.payload() + ("type" to "armed")))
        assertNull(TowerOrder.parse("id", order.payload() + ("expiresAt" to 11001L)))
    }
    @Test fun waitThenExpire() {
        assertTrue(order.resolve(null, 11000).busy)
        assertEquals(OrderStatus.EXPIRED, order.resolve(null, 11001).status)
    }
    @Test fun correlateConfirmation() {
        assertEquals(OrderStatus.APPLIED, order.resolve(ack, 3000).status)
        assertEquals(OrderStatus.REJECTED, order.resolve(ack + ("status" to "REJECTED"), 3000).status)
        assertTrue(order.resolve(ack + ("commandId" to "other"), 3000).busy)
        assertTrue(order.resolve(ack + ("type" to "START"), 3000).busy)
    }
    @Test fun rejectStaleAck() {
        assertTrue(order.resolve(ack + ("appliedAt" to 999L), 3000).busy)
        assertEquals(OrderStatus.EXPIRED, order.resolve(ack + ("appliedAt" to 11001L), 12000).status)
    }
}
