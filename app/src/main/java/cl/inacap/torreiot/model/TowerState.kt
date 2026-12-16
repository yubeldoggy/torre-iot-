package cl.inacap.torreiot.model

// Una lectura del barrido: ángulo en grados, distancia en centímetros y fecha Unix en milisegundos.
data class ScanPoint(val angle: Int, val distance: Int, val time: Long)
// Un evento del historial con identificador, tipo, distancia opcional, ángulo y fecha.
data class TowerEvent(val id: String, val type: String, val distance: Int?, val angle: Int, val time: Long)

// Datos que comparten las pantallas y el repositorio. copy() permite publicar un estado actualizado.
data class TowerState(
    // Etapa actual: vigilancia, confirmación, alarma, espera de liberación o pausa.
    val mode: String = "VIGILANDO",
    // Distancia en centímetros; null significa que no existe una lectura válida.
    val distance: Int? = null,
    // Posición estimada del motor en grados.
    val angle: Int = 15,
    // true indica movimiento informado por el sensor PIR.
    val pir: Boolean = false,
    // Indica si la vigilancia está activada.
    val armed: Boolean = true,
    // Estado del buzzer de la torre o de su simulación; no es audio del teléfono.
    val sounding: Boolean = false,
    // Distancia máxima, en centímetros, que activa la detección de proximidad.
    val threshold: Int = 30,
    // Fecha de la última lectura en milisegundos; cero indica que todavía no se ha recibido ninguna.
    val updatedAt: Long = 0,
    // Lecturas por ángulo utilizadas para dibujar el barrido.
    val points: List<ScanPoint> = emptyList(),
    // Eventos disponibles para la pantalla Historial.
    val events: List<TowerEvent> = emptyList(),
    // Historial de muestras del laboratorio, separado del último estado y de los eventos.
    val samples: List<TowerEvent> = emptyList()
)

// Convierte los estados del protocolo en textos para la interfaz.
fun stateLabel(mode: String): String = when (mode) {
    "ALERTA" -> "Objeto cercano"
    "NORMAL" -> "Vigilando"
    "PRECAUCION" -> "Precaución"
    "FALLO_POSICION" -> "Fallo de posición"
    "DETENIDO" -> "Detenido"
    "RECUPERANDO" -> "Recuperando posición"
    "SIN_MEDICION" -> "Sin eco"
    "INICIANDO" -> "Iniciando"
    "VIGILANDO" -> "Vigilando"
    "CONFIRMANDO" -> "Confirmando detección"
    "ALARMA" -> "Objeto cercano"
    "ESPERANDO_LIBERACION" -> "Esperando zona libre"
    "PAUSADO" -> "Vigilancia desactivada"
    else -> "Estado desconocido"
}
