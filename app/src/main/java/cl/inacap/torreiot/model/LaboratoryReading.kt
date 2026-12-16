package cl.inacap.torreiot.model

/** Las muestras de consola permanecen visibles. La torre requiere datos recientes. */
data class LaboratoryReading(val state: TowerState, val sensorId: String, val measuredAt: Long, val receivedAt: Long, val live: Boolean = false) {
    fun current(now: Long) = !live || (now - receivedAt in -2000L..15000L && now - measuredAt in -5000L..20000L)
    companion object {
        fun parse(values: Map<*, *>, ownerUid: String): LaboratoryReading? {
            fun integer(key: String): Long? {
                val n = values[key] as? Number ?: return null
                val d = n.toDouble()
                return n.toLong().takeIf { d.isFinite() && it.toDouble() == d }
            }
            // El propietario proviene de users/{uid}; si la muestra lo repite debe coincidir.
            val live = values["source"] == "hardware" && values["publisher"] in listOf("esp32_uart", "pc_usb")
            val lab = values["source"] == "laboratory" && values["publisher"] == "console_lab"
            if (ownerUid.isBlank() || (!live && !lab) ||
                (values.containsKey("ownerUid") && values["ownerUid"] != ownerUid)) return null
            val sensor = values["sensorId"] as? String ?: return null
            if (!Regex("[A-Za-z0-9_-]{1,64}").matches(sensor)) return null
            val distance = integer("distanceCm") ?: return null
            val angle = integer("angle") ?: return null
            val threshold = integer("thresholdCm") ?: return null
            if ((distance != -1L && distance !in 2..400) || angle !in (if (live) 0L..180L else 15L..165L) || threshold !in 10..100) return null
            val measured = integer("measuredAt")?.takeIf { it > 0 } ?: return null
            val received = integer("receivedAt")?.takeIf { it >= measured - (if(live) 5000L else 0L) } ?: return null
            val mode = values["state"] as? String ?: return null
            if (live && mode !in listOf("NORMAL","ALERTA","PRECAUCION","FALLO_POSICION","DETENIDO","RECUPERANDO","SIN_MEDICION","INICIANDO")) return null
            if (!live && mode !in listOf("VIGILANDO", "CONFIRMANDO", "ALARMA", "ESPERANDO_LIBERACION", "PAUSADO")) return null
            val pir = if (live) false else values["pir"] as? Boolean ?: return null
            val armed = values["armed"] as? Boolean ?: return null
            val sounding = values["sounding"] as? Boolean ?: return null
            return LaboratoryReading(TowerState(mode = mode, distance = distance.toInt().takeIf { it != -1 },
                angle = angle.toInt(), threshold = threshold.toInt(), pir = pir, armed = armed,
                sounding = sounding, updatedAt = received), sensor, measured, received, live)
        }
    }
}
