package cl.inacap.torreiot.model

enum class TowerAction(val label: String) {
    START("Activar vigilancia"), STOP("Desactivar vigilancia"),
    MUTE("Silenciar alarma"), UNMUTE("Reactivar alarma")
}

enum class OrderStatus(val label: String) {
    SENDING("Enviando"), WAITING("Pendiente de confirmación"),
    APPLIED("Confirmada"), REJECTED("Rechazada por la torre"),
    EXPIRED("Vencida · sin confirmación"), FAILED("Envío rechazado por Firebase")
}

// La publicación en Firebase no acredita que el Arduino aplicó la orden.
data class TowerOrder(val id: String, val action: TowerAction, val at: Long,
                      val status: OrderStatus = OrderStatus.WAITING) {
    val expiresAt get() = at + 10_000L
    val busy get() = status == OrderStatus.WAITING || status == OrderStatus.SENDING

    fun resolve(ack: Map<*, *>?, now: Long): TowerOrder {
        if (!busy) return this
        val stamp = ack?.get("appliedAt") as? Long
        if (stamp != null && stamp in at..expiresAt && stamp <= now + 1000 &&
            ack["type"] == action.name && ack["commandId"] == id) {
            when (ack["status"]) {
                "APPLIED" -> return copy(status = OrderStatus.APPLIED)
                "REJECTED" -> return copy(status = OrderStatus.REJECTED)
            }
        }
        return if (now > expiresAt) copy(status = OrderStatus.EXPIRED) else this
    }

    fun payload() = mapOf("type" to action.name, "createdAt" to at, "expiresAt" to expiresAt)

    companion object {
        fun parse(id: String, fields: Map<*, *>): TowerOrder? {
            val at = fields["createdAt"] as? Long ?: return null
            val action = TowerAction.entries.find { it.name == fields["type"] } ?: return null
            if (at !in 1..(Long.MAX_VALUE - 10_000) || fields["expiresAt"] != at + 10_000) return null
            return TowerOrder(id, action, at)
        }
    }
}
