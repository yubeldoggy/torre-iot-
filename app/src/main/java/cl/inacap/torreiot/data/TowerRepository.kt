package cl.inacap.torreiot.data

import cl.inacap.torreiot.model.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import java.util.UUID
import kotlin.math.abs

/** Estado de la maqueta. La demostración y Firebase usan el mismo modelo. */
class TowerRepository(context: Context) {
    // Usa el contexto de la aplicación para no mantener una pantalla destruida en memoria.
    private val appContext = context.applicationContext
    val notifications = ProximityNotifications(appContext)
    // Guarda configuración de conexión y correo en el celular; no guarda aquí la contraseña.
    private val prefs = appContext.getSharedPreferences("connection", Context.MODE_PRIVATE)
    private val historyPrefs = appContext.getSharedPreferences("live_history", Context.MODE_PRIVATE)
    // Ejecuta el temporizador en el hilo principal, donde también se actualiza la interfaz.
    private val handler = Handler(Looper.getMainLooper())
    // Estado compartido con las pantallas. Los setters privados reservan los cambios al repositorio.
    var state = TowerState()
        private set
    // Distingue los datos ficticios de las lecturas recibidas mediante Firebase.
    var demo = true
        private set
    // En modo real indica conexión a Firebase; no garantiza que la torre esté enviando datos.
    var connected = true
        private set
    // Mensaje visible sobre conexión, órdenes y errores.
    var message = "Datos de demostración"
        private set
    // Identificador de la orden que todavía espera confirmación del equipo.
    var pendingId: String? = null
        private set
    // Aviso a la interfaz para que vuelva a mostrar los datos actualizados.
    var onChange: (() -> Unit)? = null
    // Recursos de Firebase: sesión, instancia y ubicación de los datos del dispositivo.
    private var auth: FirebaseAuth? = null
    private var firebase: FirebaseApp? = null
    private var root: DatabaseReference? = null
    // Conserva los escuchadores para poder retirarlos al cambiar de conexión.
    private val subscriptions = mutableListOf<Pair<Query, ValueEventListener>>()
    // Variables de la demostración: sentido de giro, objeto presente y duración de la alarma.
    private var direction = 1
    private var demoObstacle = false
    private var alarmTicks = 0
    // Control del temporizador y de la orden pendiente, con su hora y tipo.
    private var active = false
    private var pendingSince = 0L
    private var espSource = false
    private var clockReady = false
    private var requests = emptyList<TowerOrder>()
    private var replies = emptyMap<String, Map<*, *>>()
    private var sending: TowerOrder? = null
    private var failed: TowerOrder? = null
    private var simulated = emptyList<TowerOrder>()
    var muted = false
        private set
    var noReply = false
        private set
    fun simulateTimeout() { if (demo) { noReply = !noReply; onChange?.invoke() } }

    // Solo se controla una torre física con telemetría reciente, nunca la muestra del laboratorio.
    fun canSend() = demo || (clockReady && espSource && laboratory?.live == true && isFresh())
    fun orders(): List<TowerOrder> {
        val time = now()
        val list = if (demo) simulated else (listOfNotNull(sending, failed) + requests)
            .distinctBy { it.id }.sortedByDescending { it.at }
        return list.take(50).map { it.resolve(replies[it.id], time) }
    }

    fun send(action: TowerAction) {
        if (!canSend() || pendingId != null || orders().any { it.busy }) return
        if (demo) {
            val request = TowerOrder(UUID.randomUUID().toString(), action, now())
            val simulateLoss = noReply
            simulated = (listOf(request) + simulated).take(50)
            onChange?.invoke()
            if (simulateLoss) return
            val session = commandGeneration
            handler.postDelayed({
                if (commandGeneration != session || !demo || now() > request.expiresAt) return@postDelayed
                when (action) {
                    TowerAction.START, TowerAction.STOP -> command("armed", action == TowerAction.START)
                    TowerAction.MUTE, TowerAction.UNMUTE -> {
                        muted = action == TowerAction.MUTE
                        state = state.copy(sounding = !muted && state.mode == "ALARMA")
                    }
                }
                simulated = simulated.map { if (it.id == request.id) it.copy(status = OrderStatus.APPLIED) else it }
                onChange?.invoke()
            }, 900)
            return
        }
        val ref = root?.child("commands")?.push() ?: return
        val order = TowerOrder(ref.key ?: return, action, now(), OrderStatus.SENDING)
        val session = commandGeneration
        sending = order
        onChange?.invoke()
        // La fecha límite es fija para que una reconexión no renueve una orden antigua.
        ref.setValue(order.payload()).addOnCompleteListener { task ->
            if (session != commandGeneration || sending?.id != order.id) return@addOnCompleteListener
            sending = null
            if (!task.isSuccessful) failed = order.copy(status = OrderStatus.FAILED)
            onChange?.invoke()
        }
    }
    // Distingue conexiones para ignorar fallos tardíos de órdenes de una conexión anterior.
    private var commandGeneration = 0
    var simulator = false
        private set
    var source = "local"
        private set
    var sessionEmail = ""
        private set
    private var serverOffset = 0L
    private var phoneLink: PhoneTowerLink? = null
    private fun now() = System.currentTimeMillis() + serverOffset

    // Esta versión no publica mediciones desde Android. El laboratorio las carga en consola.
    fun setSimulator(enabled: Boolean) {
        message = "Solo lectura: carga las mediciones desde la consola de Firebase."
        onChange?.invoke()
    }
    var laboratory: LaboratoryReading? = null
        private set
    var appReceivedAt = 0L
        private set
    // Cada 500 ms avanza la demostración y refresca la pantalla; una orden vence en la app tras 10 s.
    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            if (demo) advanceDemo()
            if (simulator && connected) phoneLink?.tick()
            if (pendingId != null && System.currentTimeMillis() - pendingSince > 10_000) {
                pendingId = null
                message = "Operación pendiente. Comprueba la conexión con Firebase."
            }
            onChange?.invoke()
            handler.postDelayed(this, 500)
        }
    }

    // Inicia un solo temporizador, aunque la pantalla solicite arrancarlo más de una vez.
    fun start() { if (!active) { active = true; handler.post(tick) } }
    // Detiene el temporizador; los escuchadores de Firebase se retiran en detach().
    fun stop() { active = false; handler.removeCallbacks(tick) }
    // Libera tanto el temporizador como los recursos de conexión.
    fun close() { stop(); detach() }
    // Acepta lecturas de hasta 15 s y tolera 5 s de adelanto del reloj. La demostración siempre es válida.
    fun isFresh(): Boolean = demo || (connected && laboratory?.current(now()) == true)
    // Las muestras estáticas no caducan: su fecha permanece visible, sin afirmar que estén en vivo.

    // Alterna la presencia del objeto ficticio usado para probar la alarma.
    fun simulateObstacle() { if (demo) demoObstacle = !demoObstacle }

    // Simula el barrido y los estados de alarma; no mueve un motor ni reproduce sonido en el celular.
    private fun advanceDemo() {
        val now = now()
        if (!state.armed) { state = state.copy(updatedAt = now); return }
        var angle = state.angle
        var mode = state.mode
        var sounding = state.sounding
        // El barrido avanza 5 grados por ciclo y cambia de sentido en 15 y 165 grados.
        if (mode == "VIGILANDO") {
            angle += direction * 5
            if (angle >= 165) { angle = 165; direction = -1 }
            if (angle <= 15) { angle = 15; direction = 1 }
        }
        // Con objeto usa 22 cm; sin objeto genera distancias de ejemplo según el ángulo.
        val distance = if (demoObstacle) 22 else 75 + abs(90 - angle) / 2
        // Una detección pasa por confirmación antes de activar la alarma simulada.
        when {
            distance <= state.threshold && mode == "VIGILANDO" -> mode = "CONFIRMANDO"
            distance <= state.threshold && mode == "CONFIRMANDO" -> {
                mode = "ALARMA"; sounding = !muted; alarmTicks = 0
                addEvent("ALARMA_SONORA", distance, angle, now)
            }
            mode == "CONFIRMANDO" -> mode = "VIGILANDO"
            mode == "ALARMA" -> {
                alarmTicks++
                // Diez ciclos equivalen aproximadamente a 5 segundos mientras la pantalla está activa.
                if (alarmTicks >= 10) { mode = "ESPERANDO_LIBERACION"; sounding = false }
            }
        }
        // Exige separación adicional para liberar la zona y evitar cambios continuos cerca del umbral.
        if (distance >= maxOf(40, state.threshold + 10) &&
            mode in listOf("ALARMA", "ESPERANDO_LIBERACION")) {
            mode = "VIGILANDO"; sounding = false
            addEvent("RECUPERADO", distance, angle, now)
        }
        // Conserva la lectura más reciente de cada ángulo y publica una nueva copia del estado.
        val points = (state.points.filter { it.angle != angle } + ScanPoint(angle, distance, now))
        state = state.copy(angle = angle, distance = distance, mode = mode,
            sounding = sounding, pir = demoObstacle, updatedAt = now, points = points)
    }

    // Agrega el evento al comienzo y conserva como máximo 100 registros en memoria.
    private fun addEvent(type: String, distance: Int?, angle: Int, now: Long) {
        val event = TowerEvent(UUID.randomUUID().toString(), type, distance, angle, now)
        state = state.copy(events = (listOf(event) + state.events).take(100))
        if (demo && event.isProximityAlarm()) notifications.post(event, "Simulación")
        phoneLink?.addEvent(event)
    }

    // Recibe órdenes de vigilancia, silencio o distancia; en demostración las aplica localmente.
    fun command(kind: String, value: Any) {
        if (!CommandPolicy.validValue(kind, value) || pendingId != null || !isFresh()) return
        if (demo) {
            state = CommandPolicy.apply(state, kind, value)
            addEvent("CONTROL_$kind", state.distance, state.angle, System.currentTimeMillis())
            message = "Cambio aplicado en demostración"
            onChange?.invoke()
            return
        }
        message = "Solo lectura: los cambios se realizan desde Firebase."
        onChange?.invoke()
    }

    // Firebase convierte google-services.json en recursos al compilar. Así el usuario
    // solo necesita su correo y contraseña; puede conservar ajustes propios guardados.
    private val bundledOptions by lazy { FirebaseOptions.fromResource(appContext) }
    fun saved(key: String): String {
        val stored = prefs.getString(key, "").orEmpty()
        if (stored.isNotBlank()) return stored
        return when (key) {
            "apiKey" -> bundledOptions?.apiKey.orEmpty()
            "appId" -> bundledOptions?.applicationId.orEmpty()
            "project" -> bundledOptions?.projectId.orEmpty()
            "url" -> bundledOptions?.databaseUrl.orEmpty()
            "device" -> "torre01"
            else -> ""
        }
    }

    // Valida el formulario e inicia sesión. done recibe null si funciona o un mensaje si falla.
    fun login(apiKey: String, appId: String, project: String, url: String, device: String,
              email: String, password: String, done: (String?) -> Unit) {
        if (!Regex("[A-Za-z0-9_-]{1,64}").matches(device)) { done("Usa un identificador de equipo sin espacios ni puntos."); return }
        // Acepta únicamente URLs HTTPS con el formato esperado de Realtime Database.
        val uri = android.net.Uri.parse(url)
        val host = uri.host.orEmpty()
        if (uri.scheme != "https" || !(host.endsWith(".firebaseio.com") || host.endsWith(".firebasedatabase.app")) ||
            !uri.path.isNullOrEmpty() && uri.path != "/" || uri.query != null || uri.userInfo != null) {
            done("Ingresa la URL HTTPS de tu Firebase Realtime Database."); return
        }
        if (listOf(apiKey, appId, project, email, password).any { it.isBlank() }) {
            done("Completa los datos de conexión y la cuenta."); return
        }
        detach()
        val loginGeneration = commandGeneration
        try {
            // Usa la configuración precargada o la elegida en el formulario avanzado.
            val options = FirebaseOptions.Builder().setApiKey(apiKey).setApplicationId(appId)
                .setProjectId(project).setDatabaseUrl(url).build()
            val instance = FirebaseApp.initializeApp(appContext, options, "tower-${UUID.randomUUID()}")
            firebase = instance
            val loginAuth = FirebaseAuth.getInstance(instance)
            auth = loginAuth
            loginAuth.signInWithEmailAndPassword(email, password).addOnCompleteListener { task ->
                // Si se cerró el ViewModel, no vuelve a abrir escuchadores desde una respuesta tardía.
                if (loginGeneration != commandGeneration) return@addOnCompleteListener
                if (task.isSuccessful) {
                    prefs.edit().putString("apiKey", apiKey).putString("appId", appId)
                        .putString("project", project).putString("url", url).putString("device", device)
                        .putString("email", email).apply()
                    demo = false; connected = false; state = TowerState(updatedAt = 0)
                    sessionEmail = loginAuth.currentUser?.email.orEmpty()
                    source = "unknown"
                    message = "Sesión iniciada. Esperando datos de laboratorio de Firebase."
                    val database = FirebaseDatabase.getInstance(instance)
                    // Separa los datos por usuario y torre; las reglas de Firebase deben aplicar los permisos.
                    root = database.getReference("users/${loginAuth.currentUser!!.uid}/devices/$device")
                    val historyKey = root.toString()
                    val history = LiveHistory(historyPrefs.getString(historyKey, "").orEmpty())
                    state = state.copy(events = history.events)
                    // Observa la conexión del celular con Firebase, por separado de la telemetría del equipo.
                    subscribe(database.getReference(".info/serverTimeOffset")) {
                        clockReady = it.value is Number
                        serverOffset = (it.value as? Number)?.toLong() ?: 0L
                    }
                    subscribe(database.getReference(".info/connected")) { connected = it.getValue(Boolean::class.java) == true }
                    // La telemetría contiene las lecturas y el estado comunicado por el equipo.
                    // Se ignoran las órdenes anteriores del simulador que usaban otro formato.
                    subscribe(root!!.child("commands").orderByKey().limitToLast(50)) { snapshot ->
                        requests = snapshot.children.mapNotNull { entry ->
                            val values = entry.value as? Map<*, *> ?: return@mapNotNull null
                            TowerOrder.parse(entry.key.orEmpty(), values)
                        }
                    }
                    subscribe(root!!.child("acks").orderByKey().limitToLast(50)) { snapshot ->
                        replies = snapshot.children.mapNotNull { entry ->
                            val values = entry.value as? Map<*, *> ?: return@mapNotNull null
                            entry.key.orEmpty() to values
                        }.toMap()
                    }
                    var fallback: DataSnapshot? = null
                    var hasLive = false
                    subscribe(root!!.child("telemetry")) {
                        fallback = it
                        if (!hasLive) readTelemetry(it)
                    }
                    subscribe(root!!.child("live")) {
                        hasLive = it.exists()
                        if (hasLive) readTelemetry(it) else fallback?.let { lab -> readTelemetry(lab) }
                        val reading = laboratory
                        if (hasLive && reading != null && history.observe(reading, now())) {
                            historyPrefs.edit().putString(historyKey, history.encode()).apply()
                            state = state.copy(events = history.events)
                            // Notificar la transición validada, nunca cada actualización del radar.
                            val event = history.events.first()
                            if (event.isProximityAlarm()) notifications.post(event, device)
                        }
                    }
                    var labSamples = emptyList<TowerEvent>()
                    var labEvents = emptyList<TowerEvent>()
                    subscribe(root!!.child("samples").orderByChild("measuredAt").limitToLast(100)) { snapshot ->
                        val samples = snapshot.children.mapNotNull { sample ->
                            val reading = (sample.value as? Map<*, *>)?.let {
                                LaboratoryReading.parse(it, loginAuth.currentUser!!.uid)
                            } ?: return@mapNotNull null
                            TowerEvent("sample-${sample.key}", "MUESTRA_LABORATORIO", reading.state.distance,
                                reading.state.angle, reading.measuredAt)
                        }
                        labSamples = samples
                        state = state.copy(samples = labSamples + labEvents)
                    }
                    // Carga los últimos 100 eventos y los ordena del más reciente al más antiguo.
                    subscribe(root!!.child("events").orderByChild("timestamp").limitToLast(100)) { snapshot ->
                        val events = snapshot.children.mapNotNull { e ->
                            // No mezcla los antiguos eventos del teléfono simulador con el laboratorio.
                            if (e.child("source").value != "laboratory") return@mapNotNull null
                            val time = (e.child("timestamp").value as? Number)?.toLong() ?: return@mapNotNull null
                            TowerEvent(e.key.orEmpty(), e.child("type").value?.toString() ?: "DETECCION",
                                (e.child("distanceCm").value as? Number)?.toInt()?.takeIf { it in 2..400 },
                                (e.child("angle").value as? Number)?.toInt() ?: 15, time)
                        }.sortedByDescending { it.time }
                        labEvents = events
                        state = state.copy(samples = labSamples + labEvents)
                    }
                    done(null)
                } else {
                    done("No se pudo iniciar sesión. Revisa la configuración, la cuenta y la conexión.")
                }
                onChange?.invoke()
            }
        } catch (_: Exception) { done("La configuración de Firebase no es válida.") }
    }

    // Convierte los datos recibidos al modelo de la app y descarta distancias fuera de 2 a 400 cm.
    private fun readTelemetry(s: DataSnapshot) {
        val reading = (s.value as? Map<*, *>)?.let { LaboratoryReading.parse(it, auth?.currentUser?.uid.orEmpty()) }
        espSource = s.key == "live" && s.child("publisher").value == "esp32_uart"
        val prior = laboratory
        laboratory = reading?.takeIf { it.live == (s.key == "live") }
        source = if (s.key == "live") "hardware" else "laboratory"
        if (reading == null || laboratory == null) {
            state = TowerState(events = state.events, samples = state.samples, updatedAt = 0)
            appReceivedAt = 0
            message = if (!s.exists()) "No hay datos. Carga telemetry desde la consola de Firebase."
                else "Datos no válidos para el laboratorio. Revisa formato, propietario y origen en Firebase."
            return
        }
        appReceivedAt = now()
        state = reading.state.copy(events = state.events, samples = state.samples,
            points = (if (reading.live && prior?.live == true) state.points.filter {
                it.angle != reading.state.angle && appReceivedAt - it.time in 0..30000
            } else emptyList()) + listOfNotNull(reading.state.distance?.let { ScanPoint(reading.state.angle, it, appReceivedAt) }))
        message = if (reading.live) "Torre física · Firebase" else "Datos estáticos de laboratorio · Solo lectura desde Firebase"
    }

    // Guarda una copia personal identificada como registro,
    // separada de telemetry y del historial de muestras del laboratorio.
    fun saveRecord() {
        val reading = laboratory ?: return
        if (demo || !connected || reading.live || pendingId != null) return
        val generation = commandGeneration
        val ref = root?.child("records")?.push() ?: return
        pendingId = ref.key; pendingSince = System.currentTimeMillis()
        ref.setValue(mapOf("sensorId" to reading.sensorId,
            "distanceCm" to (reading.state.distance ?: -1), "angle" to reading.state.angle,
            "measuredAt" to reading.measuredAt, "receivedAt" to reading.receivedAt,
            "createdAt" to ServerValue.TIMESTAMP, "source" to "laboratory"))
            .addOnCompleteListener { result ->
                if (generation != commandGeneration) return@addOnCompleteListener
                pendingId = null
                message = if(result.isSuccessful) "Registro personal guardado. La medición original no se modificó."
                    else "No se pudo guardar el registro. Revisa la conexión y las reglas."
                onChange?.invoke()
            }
    }

    // Registra un escuchador: cada cambio actualiza los datos y avisa a la pantalla.
    private fun subscribe(query: Query, receive: (DataSnapshot) -> Unit) {
        val session = commandGeneration
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (session != commandGeneration) return
                receive(snapshot); onChange?.invoke()
            }
            override fun onCancelled(error: DatabaseError) {
                if (session != commandGeneration) return
                connected = false; message = "Acceso a datos interrumpido. Revisa las reglas de Firebase."
                onChange?.invoke()
            }
        }
        subscriptions.add(query to listener); query.addValueEventListener(listener)
    }

    // Cierra la sesión real y reinicia los datos de ejemplo para explorar la aplicación.
    fun useDemo() {
        detach(); demo = true; connected = true; demoObstacle = false
        state = TowerState(); message = "Datos de demostración"; onChange?.invoke()
    }

    // Retira escuchadores, cancela la espera de órdenes y elimina la sesión de Firebase.
    private fun detach() {
        notifications.clear()
        commandGeneration++
        espSource = false; clockReady = false; sending = null; failed = null
        simulated = emptyList(); requests = emptyList(); replies = emptyMap()
        muted = false; noReply = false
        laboratory = null; appReceivedAt = 0
        phoneLink?.close(); phoneLink = null; simulator = false
        sessionEmail = ""; source = "local"; serverOffset = 0
        subscriptions.forEach { (q, listener) -> q.removeEventListener(listener) }
        subscriptions.clear(); root = null; pendingId = null
        auth?.signOut(); auth = null; firebase?.delete(); firebase = null
    }
}
