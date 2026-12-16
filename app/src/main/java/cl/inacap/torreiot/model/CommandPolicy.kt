package cl.inacap.torreiot.model

// Valida las Ã³rdenes antes de modificar la torre simulada. TambiÃ©n es la referencia para el firmware.
object CommandPolicy {
    fun validValue(type: String, value: Any?): Boolean = when (type) {
        "armed" -> value is Boolean
        "silence" -> value == true
        "thresholdCm" -> value is Number && value.toDouble() % 1.0 == 0.0 && value.toDouble() in 10.0..100.0
        else -> false
    }
    fun accepts(type: String, value: Any?, createdAt: Long, ttl: Long, now: Long): Boolean =
        validValue(type, value) && ttl in 1..10_000 && createdAt > 0 &&
            createdAt <= now + 1_000 && now - createdAt <= ttl

    fun apply(state: TowerState, type: String, value: Any): TowerState = when (type) {
        "armed" -> state.copy(armed = value as Boolean, sounding = false,
            mode = if (value) "VIGILANDO" else "PAUSADO")
        "silence" -> state.copy(sounding = false)
        "thresholdCm" -> state.copy(threshold = (value as Number).toInt())
        else -> state
    }
}
