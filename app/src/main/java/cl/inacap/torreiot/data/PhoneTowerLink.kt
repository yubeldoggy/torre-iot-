package cl.inacap.torreiot.data

import cl.inacap.torreiot.model.*
import com.google.firebase.database.*
import java.util.UUID

// Un segundo Android representa a la torre. Publica lecturas y confirma Ã³rdenes por Firebase.
// La reserva temporal evita que dos simuladores publiquen a la vez en la misma torre.
class PhoneTowerLink(
    private val root: DatabaseReference,
    private val now: () -> Long,
    private val available: () -> Boolean,
    private val read: () -> TowerState,
    private val apply: (String, Any) -> Unit,
    private val report: (String) -> Unit
) {
    private val session = UUID.randomUUID().toString()
    private val startedAt = now()
    private var closed = false
    private var busy = false
    private var lastTick = 0L
    private var commands: List<DataSnapshot> = emptyList()
    private val outcomes = mutableMapOf<String, Boolean>()
    private val events = linkedMapOf<String, TowerEvent>()
    private val query = root.child("commands").orderByChild("createdAt").limitToLast(100)
    private val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) { commands = snapshot.children.toList() }
        override fun onCancelled(error: DatabaseError) { report("No se pueden leer Ã³rdenes. Revisa los permisos.") }
    }

    init { query.addValueEventListener(listener) }
    fun addEvent(event: TowerEvent) { events[event.id] = event }

    // Solo se llama con la pantalla visible y conexiÃ³n disponible; no es un servicio de fondo.
    fun tick() {
        if (closed || !available() || busy || now() - lastTick < 1_000) return
        busy = true; lastTick = now()
        root.child("simulatorSession").runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                val owner = data.child("id").value
                val until = (data.child("until").value as? Number)?.toLong() ?: 0
                if (closed || (owner != null && owner != session && until > now())) return Transaction.abort()
                data.value = mapOf("id" to session, "until" to now() + 10_000)
                return Transaction.success(data)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                if (closed || !available()) { busy = false; return }
                if (error != null || !committed) {
                    busy = false
                    report(if (error != null) "No se pudo publicar. Revisa la conexiÃ³n y las reglas."
                        else "Otra sesiÃ³n estÃ¡ simulando esta torre. Usa solo un emisor.")
                    return
                }
                publish()
            }
        }, false)
    }

    private fun publish() {
        val updates = mutableMapOf<String, Any?>()
        commands.forEach { command ->
            val id = command.key ?: return@forEach
            if (command.child("status").exists()) return@forEach
            val type = command.child("type").value as? String ?: ""
            val value = command.child("value").value
            val created = (command.child("createdAt").value as? Number)?.toLong() ?: 0
            val ttl = (command.child("ttlMs").value as? Number)?.toLong() ?: 0
            // No ejecuta Ã³rdenes de una sesiÃ³n anterior, vencidas o con parÃ¡metros invÃ¡lidos.
            val accepted = outcomes.getOrPut(id) {
                val valid = created >= startedAt && CommandPolicy.accepts(type, value, created, ttl, now())
                if (valid) apply(type, value!!)
                valid
            }
            val status = if (accepted) "applied" else "rejected"
            updates["commands/$id/status"] = status
            updates["commands/$id/processedAt"] = ServerValue.TIMESTAMP
            updates["acks/$id"] = mapOf("status" to status, "timestamp" to ServerValue.TIMESTAMP)
        }
        val state = read()
        updates["telemetry"] = mapOf("timestamp" to ServerValue.TIMESTAMP, "state" to state.mode,
            "distanceCm" to (state.distance ?: -1), "angle" to state.angle, "pir" to state.pir,
            "armed" to state.armed, "sounding" to state.sounding, "thresholdCm" to state.threshold,
            "source" to "android_simulator", "writerId" to session)
        val batch = events.toMap()
        batch.forEach { (id, e) -> updates["events/$id"] = mapOf("type" to e.type,
            "distanceCm" to (e.distance ?: -1), "angle" to e.angle, "timestamp" to e.time) }
        // Acuses, historial y telemetrÃ­a se confirman en una misma escritura atÃ³mica.
        root.updateChildren(updates).addOnCompleteListener { task ->
            busy = false
            if (closed) return@addOnCompleteListener
            if (task.isSuccessful) {
                // Los IDs ya procesados permanecen en la base; solo se conservan los Ãºltimos en memoria.
                outcomes.keys.retainAll(commands.mapNotNull { it.key }.toSet())
                batch.keys.forEach { events.remove(it) }
                report("Torre simulada publicando por Firebase")
            } else report("No se confirmÃ³ el envÃ­o a Firebase. Las Ã³rdenes no estÃ¡n confirmadas.")
        }
    }

    fun close() {
        closed = true
        query.removeEventListener(listener)
        // La reserva vence sola en diez segundos incluso si se corta Internet.
    }
}
