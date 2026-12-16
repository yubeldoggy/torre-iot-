package cl.inacap.torreiot

import android.os.Bundle
import android.content.Intent
import cl.inacap.torreiot.data.ProximityNotifications
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import cl.inacap.torreiot.ui.TowerApp
import cl.inacap.torreiot.ui.TowerViewModel

// La actividad abre Compose y comunica cuándo la app está visible.
// Android conserva el ViewModel al girar el teléfono.
class MainActivity : ComponentActivity() {
    private val viewModel: TowerViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TowerApp(viewModel) }
    }
    override fun onStart() { super.onStart(); viewModel.start() }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ProximityNotifications.OPEN && viewModel.uiState.value.screen == "Principal")
            viewModel.selectTab("Historial")
    }
    override fun onStop() { viewModel.stop(); super.onStop() }
}
