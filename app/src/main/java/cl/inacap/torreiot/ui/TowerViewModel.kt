package cl.inacap.torreiot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import cl.inacap.torreiot.data.TowerRepository
import cl.inacap.torreiot.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// Estado de presentación: lecturas del equipo y estado de navegación y controles.
data class TowerUiState(
    val orders: List<TowerOrder> = emptyList(), val canSend: Boolean = false,
    val muted: Boolean = false, val noReply: Boolean = false,
    val laboratory: cl.inacap.torreiot.model.LaboratoryReading? = null, val appReceivedAt: Long = 0, val connected: Boolean = false,
    val simulator: Boolean = false, val source: String = "local", val email: String = "",
    val tower: TowerState = TowerState(), val demo: Boolean = true,
    val fresh: Boolean = true, val pending: Boolean = false,
    val message: String = "Datos de demostración", val obstacle: Boolean = false,
    val connecting: Boolean = false, val loginError: String? = null,
    val screen: String = "Bienvenida", val tab: String = "Inicio"
)

// Intermediario entre Compose y los datos. Las pantallas no acceden a Firebase.
class TowerViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TowerRepository(application)
    private val mutableState = MutableStateFlow(TowerUiState())
    val uiState = mutableState.asStateFlow()
    val notifications get() = repository.notifications
    fun testNotification() = notifications.post(
        TowerEvent("test", "PRUEBA", null, 0, System.currentTimeMillis()), "Prueba", test = true)
    init { repository.onChange = { refresh() }; refresh() }

    // StateFlow publica una instantánea inmutable y Compose actualiza las vistas.
    private fun refresh() {
        mutableState.update { it.copy(orders = repository.orders(), canSend = repository.canSend(),
            muted = repository.muted, noReply = repository.noReply, tower = repository.state, demo = repository.demo,
            laboratory = repository.laboratory, appReceivedAt = repository.appReceivedAt, connected = repository.connected,
            simulator = repository.simulator, source = repository.source, email = repository.sessionEmail,
            fresh = repository.isFresh(), pending = repository.pendingId != null,
            message = repository.message) }
    }
    fun send(action: TowerAction) = repository.send(action)
    fun simulateTimeout() = repository.simulateTimeout()
    fun saveRecord() = repository.saveRecord()
    fun toggleSimulator() {
        repository.setSimulator(!repository.simulator)
        mutableState.update { it.copy(obstacle = false) }
    }
    fun start() = repository.start()
    fun stop() = repository.stop()
    fun selectTab(tab: String) { mutableState.update { it.copy(tab = tab) } }
    fun showConnection() { mutableState.update { it.copy(screen = "Conexión", loginError = null) } }
    fun welcome() { if (!uiState.value.connecting) mutableState.update { it.copy(screen = "Bienvenida") } }

    // Reinicia la simulación sin modificar el equipo físico.
    fun demo() {
        repository.useDemo()
        mutableState.update { it.copy(screen = "Principal", tab = "Inicio", obstacle = false) }
    }
    fun logout() { repository.useDemo(); mutableState.update { TowerUiState() }; refresh() }
    fun toggleObstacle() {
        repository.simulateObstacle()
        mutableState.update { it.copy(obstacle = !it.obstacle) }
    }
    fun toggleArmed() = repository.command("armed", !uiState.value.tower.armed)
    fun silence() = repository.command("silence", true)
    // Valida el rango también fuera del campo de texto.
    fun threshold(value: Int) { if (value in 10..100) repository.command("thresholdCm", value) }
    fun saved(key: String) = repository.saved(key)

    // La respuesta asíncrona sobrevive a la rotación gracias al ViewModel.
    fun login(fields: Map<String, String>, password: String) {
        if (uiState.value.connecting) return
        mutableState.update { it.copy(connecting = true, loginError = null) }
        fun value(key: String) = fields[key].orEmpty().trim()
        repository.login(value("apiKey"), value("appId"), value("project"), value("url"),
            value("device"), value("email"), password) { error ->
            mutableState.update { it.copy(connecting = false, loginError = error,
                screen = if (error == null) "Principal" else "Conexión",
                tab = if (error == null) "Inicio" else it.tab) }
            refresh()
        }
    }
    // Libera temporizador, sesión y escuchadores al descartar definitivamente el ViewModel.
    override fun onCleared() { repository.onChange = null; repository.close(); super.onCleared() }
}
