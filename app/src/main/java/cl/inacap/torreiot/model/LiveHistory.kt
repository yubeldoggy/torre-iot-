package cl.inacap.torreiot.model

// El primer dato indica el estado observado. Una pausa larga impide inferir
// que el objeto se retiró durante el tiempo sin conexión.
class LiveHistory(saved: String = "") {
    var events = saved.lineSequence().mapNotNull { row ->
        val fields = row.split('|')
        if (fields.size != 4) return@mapNotNull null
        val time = fields[0].toLongOrNull() ?: return@mapNotNull null
        TowerEvent("live-$time", fields[1], fields[2].toIntOrNull(),
            fields[3].toIntOrNull() ?: return@mapNotNull null, time)
    }.take(100).toList()
        private set
    private var last = events.firstOrNull()?.time ?: 0L
    // Al reabrir la app se conserva el episodio reciente aunque cambie el sonido.
    private var mode = if (events.firstOrNull()?.isProximityAlarm() == true) "ALERTA" else ""

    fun encode() = events.joinToString("\n") { "${it.time}|${it.type}|${it.distance ?: ""}|${it.angle}" }

    fun observe(reading: LaboratoryReading, now: Long): Boolean {
        if (!reading.live || !reading.current(now) || reading.receivedAt <= last) return false
        val s = reading.state
        val previous = mode.takeIf { reading.receivedAt - last <= 15000 }
        last = reading.receivedAt
        mode = s.mode
        if (previous == mode) return false
        val type = when (mode) {
            "ALERTA" -> if (s.sounding) "ALARMA_SONORA" else "ALARMA_SILENCIOSA"
            "NORMAL" -> when (previous) {
                "ALERTA", "PRECAUCION" -> "RECUPERADO"
                null, "" -> "LECTURA_INICIAL"
                else -> "NORMAL"
            }
            else -> mode
        }
        events = listOf(TowerEvent("live-$last", type, s.distance, s.angle, last)) + events.take(99)
        return true
    }
}

fun TowerEvent.isProximityAlarm() = type == "ALARMA_SONORA" || type == "ALARMA_SILENCIOSA"
