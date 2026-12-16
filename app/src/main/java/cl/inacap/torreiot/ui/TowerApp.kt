package cl.inacap.torreiot.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.os.Build
import android.content.Intent
import android.provider.Settings
import cl.inacap.torreiot.data.ProximityNotifications
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.inacap.torreiot.model.*
import cl.inacap.torreiot.ui.components.RadarView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Compose observa el StateFlow solo mientras la pantalla está en un estado activo.
@Composable
fun TowerApp(viewModel: TowerViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("alerts", 0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) viewModel.notifications.retry()
    }
    LaunchedEffect(state.screen, state.demo) {
        if (state.screen == "Principal" && !state.demo && Build.VERSION.SDK_INT >= 33 &&
            !viewModel.notifications.enabled() && !prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply()
            permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    MaterialTheme(colorScheme = lightColorScheme(primary = TowerPrimary,
        onPrimary = Color.White, primaryContainer = TowerPale, onPrimaryContainer = TowerInk,
        secondary = TowerPrimary, secondaryContainer = TowerPale, onSecondaryContainer = TowerPrimary,
        background = Color(0xFFF3F3F3), surface = Color.White,
        surfaceVariant = TowerPale, onSurfaceVariant = Color(0xFF595959),
        outline = Color(0xFFBDBDBD), onSurface = TowerInk,
        error = Color(0xFF202020), onError = Color.White, errorContainer = Color(0xFFE0E0E0), onErrorContainer = TowerInk)) {
        BackHandler(enabled = state.screen != "Bienvenida") {
            if (!state.connecting) {
                if (state.screen == "Conexión") viewModel.welcome()
                else if (state.tab != "Inicio") viewModel.selectTab("Inicio")
                else viewModel.welcome()
            }
        }
        Scaffold(bottomBar = {
            if (state.screen == "Principal") NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                listOf("Inicio", "Barrido", "Historial", "Control").forEachIndexed { index, tab ->
                    NavigationBarItem(selected = state.tab == tab, onClick = { viewModel.selectTab(tab) },
                        icon = { TabGlyph(index, if (state.tab == tab) Color.White else Color(0xFF666666)) }, label = { Text(tab) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = TowerPrimary,
                            selectedIconColor = Color.White, selectedTextColor = TowerInk,
                            unselectedTextColor = Color(0xFF666666)))
                }
            }
        }) { padding ->
            // Cambiar de pestaña reinicia el desplazamiento; una rotación conserva el estado guardable.
            key(state.screen, state.tab) {
                Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
                    // Cabecera estable: la navegación y el estado no se pierden al desplazar el contenido.
                    Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(
                        listOf(Color(0xFF080808), TowerPrimary))).padding(horizontal = 22.dp, vertical = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TabGlyph(1, Color.White)
                            Column {
                                Text("Torre IoT", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 23.sp)
                                Text(if (state.screen != "Principal") "Monitoreo de proximidad"
                                    else if (state.demo) "Vista previa · Simulación local"
                                    else if (state.laboratory?.live == true) "${viewModel.saved("device")} · Torre física" else "${viewModel.saved("device")} · Laboratorio Firebase",
                                    color = Color(0xFFE0E0E0), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (state.screen == "Principal") Text(state.tab,
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        when (state.screen) {
                            "Bienvenida" -> Welcome(viewModel)
                            "Conexión" -> Connection(state, viewModel)
                            else -> when (state.tab) {
                                "Inicio" -> Dashboard(state, viewModel)
                                "Barrido" -> Scan(state)
                                "Historial" -> ActivityLog(state)
                                "Control" -> Controls(state, viewModel)
                            }
                        }
                    }
                }
            }
        }
    }
}

// Tarjeta reutilizable para mantener el mismo espacio y estilo en todas las pantallas.
@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().border(1.dp, Color(0xFFCCCCCC), RoundedCornerShape(14.dp)), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Action(label: String, enabled: Boolean = true, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(10.dp)) { Text(label) }
}

// Conserva el dibujo personalizado del radar dentro de Compose mediante AndroidView.
@Composable
private fun Radar(tower: TowerState, staticReading: Boolean = false) {
    AndroidView(factory = { RadarView(it) }, update = { it.staticReading = staticReading; it.tower = tower },
        modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(14.dp)).semantics {
            contentDescription = "Barrido. Ángulo ${tower.angle} grados. Distancia ${tower.distance ?: "sin eco"} centímetros."
        })
}

@Composable
private fun Welcome(vm: TowerViewModel) {
    Text("El estado de tu prototipo, a mano.", style = MaterialTheme.typography.headlineLarge)
    Text("Consulta la distancia, revisa las alertas y controla la vigilancia de tu torre.")
    val preview = remember { TowerState(angle = 65,
        points = listOf(ScanPoint(65, 150, System.currentTimeMillis()))) }
    Panel { Radar(preview); Text("Vista previa del barrido") }
    Action("Vista previa sin conexión", action = vm::demo)
    Action("Iniciar sesión", action = vm::showConnection)
    Text("Prueba los controles sin conexión o inicia sesión para consultar tu torre.")
}

// Las lecturas antiguas no se presentan como mediciones actuales.
@Composable
private fun Dashboard(s: TowerUiState, vm: TowerViewModel) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val alarm = s.fresh && s.tower.mode in listOf("ALARMA", "ALERTA")
        val accent = if (alarm) TowerAlert else TowerPrimary
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // El anillo indica el estado; no representa un porcentaje de riesgo.
            Canvas(Modifier.size(240.dp)) {
                val inset = 10.dp.toPx()
                val bounds = androidx.compose.ui.geometry.Size(size.width-inset*2, size.height-inset*2)
                drawArc(TowerPale, 0f, 360f, false, androidx.compose.ui.geometry.Offset(inset,inset), bounds,
                    style = Stroke(12.dp.toPx(), cap = StrokeCap.Round))
                drawArc(if(s.fresh) accent else Color(0xFF999999), -90f, 300f, false,
                    androidx.compose.ui.geometry.Offset(inset,inset), bounds,
                    style = Stroke(12.dp.toPx(), cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Proximidad actual", style = MaterialTheme.typography.labelLarge)
                Text(distanceLabel(s), fontSize = if(s.tower.distance != null || !s.fresh) 40.sp else 22.sp,
                    fontWeight = FontWeight.Bold, color = TowerInk)
                Surface(color = if(alarm) Color(0xFF202020) else Color.White, shape = RoundedCornerShape(30.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF999999))) {
                    Text(if (s.fresh) stateLabel(s.tower.mode) else "Sin lectura reciente",
                        modifier = Modifier.padding(horizontal=14.dp, vertical=7.dp), color = if(alarm) Color.White else accent,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Sensor PIR", fontWeight = FontWeight.Bold)
                Text(if (!s.fresh) "Sin datos recientes" else if (s.laboratory?.live == true) "Sin sensor PIR" else if (s.tower.pir) "Movimiento detectado" else "Sin movimiento",
                    style = MaterialTheme.typography.bodySmall)
            }
            Column(Modifier.weight(1f)) {
                Text("Buzzer", fontWeight = FontWeight.Bold)
                Text("Buzzer · " + if (!s.fresh) "sin datos recientes" else if (s.laboratory?.live == true && !s.tower.sounding) "sin aviso" else if (s.tower.sounding) "aviso activo" else "silenciado",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider(color = TowerPale)
        Text(if(s.fresh) "Ángulo estimado · ${s.tower.angle}°" else "Ángulo · Sin lectura reciente",
            modifier = Modifier.align(Alignment.CenterHorizontally), fontWeight = FontWeight.Medium)
        Text(if (s.tower.updatedAt == 0L) "Esperando datos" else if(!s.demo) "Recepción declarada · ${time(s.tower.updatedAt)}" else "Última lectura · ${time(s.tower.updatedAt)}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(s.message)
    if (s.demo) CommandButtons(s, vm)
    else LaboratoryInfo(s, vm)
    if (s.demo || s.simulator) OutlinedButton(onClick = vm::toggleObstacle,
        modifier = Modifier.fillMaxWidth().heightIn(min=48.dp), shape = RoundedCornerShape(10.dp)) {
        Text(if(s.obstacle) "Retirar objeto simulado" else "Simular objeto a 22 cm")
    }
}

@Composable
private fun CommandButtons(s: TowerUiState, vm: TowerViewModel) {
    val enabled = s.fresh && !s.pending && s.orders.none { it.busy }
    Action(if (s.tower.armed) "Desactivar vigilancia" else "Activar vigilancia", enabled, vm::toggleArmed)
    Action("Silenciar aviso actual", enabled && s.tower.sounding, vm::silence)
}

@Composable
private fun Scan(s: TowerUiState) {
    Radar(if(s.fresh) s.tower else s.tower.copy(points = emptyList()), staticReading = !s.demo && s.laboratory?.live != true)
    Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(distanceLabel(s), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Distancia", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if(s.fresh) "${s.tower.angle}°" else "—", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Ángulo estimado", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Text("Punto · lectura de distancia   Círculo doble · dentro del límite", style = MaterialTheme.typography.bodySmall)
    Text(if(s.fresh) (if(s.demo || s.laboratory?.live == true) "Lecturas de los últimos 30 segundos. Escala de 0 a 400 cm." else "Muestra estática del laboratorio. Escala de 0 a 400 cm.")
        else "Sin lectura reciente. Esperando datos de la torre.", color = MaterialTheme.colorScheme.onSurfaceVariant)

}

@Composable
private fun History(events: List<TowerEvent>, live: Boolean = false) {
    Text("Actividad reciente", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    if (live) Text("Últimos 100 eventos recibidos en este celular.", style = MaterialTheme.typography.bodySmall)
    if (events.isEmpty()) Panel {
        Text("Sin eventos todavía", style = MaterialTheme.typography.titleMedium)
        Text(if (live) "Esperando una lectura reciente de la torre." else "Aquí aparecerán las detecciones y los cambios de control con su fecha y hora.")
    }
    events.forEach { event ->
        key(event.id) {
            val alarm = event.type.startsWith("ALARMA")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Canvas(Modifier.width(12.dp).height(95.dp)) {
                    drawLine(Color(0xFFBBBBBB), androidx.compose.ui.geometry.Offset(size.width/2,0f),
                        androidx.compose.ui.geometry.Offset(size.width/2,size.height), 2.dp.toPx())
                    drawCircle(if(alarm) TowerAlert else TowerPrimary, 5.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width/2,18.dp.toPx()))
                }
                Surface(Modifier.weight(1f), color = if(alarm) Color(0xFF202020) else Color.White,
                    contentColor = if(alarm) Color.White else TowerInk,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCCCCCC)),
                    shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(time(event.time), style = MaterialTheme.typography.labelMedium, color = if(alarm) Color(0xFFDDDDDD) else MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if(alarm) Text("!", fontWeight = FontWeight.Black, fontSize = 26.sp,
                                modifier = Modifier.border(1.dp, Color.White, RoundedCornerShape(6.dp)).padding(horizontal=9.dp))
                            Text(eventName(event.type), fontWeight = FontWeight.Bold, color = if(alarm) Color.White else TowerInk)
                        }
                        Text("${event.distance?.let { "$it cm" } ?: "Sin distancia"} · ${event.angle}°",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationPanel(vm: TowerViewModel) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(vm.notifications.enabled()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        enabled = vm.notifications.enabled()
        if (enabled) vm.notifications.retry()
    }
    LifecycleResumeEffect(Unit) {
        enabled = vm.notifications.enabled()
        onPauseOrDispose { }
    }
    Panel {
        Text("Notificaciones del teléfono", fontWeight = FontWeight.Bold)
        Text(if (enabled) "Un aviso por cada nueva alerta recibida. El sonido y la vibración dependen de Android."
            else "Activa los avisos de proximidad para recibir alertas en este teléfono.",
            style = MaterialTheme.typography.bodyMedium)
        if (enabled) {
            Action("Probar notificación") { if (!vm.testNotification()) enabled = false }
        } else if (Build.VERSION.SDK_INT >= 33) {
            Action("Permitir notificaciones") {
                context.getSharedPreferences("alerts", 0).edit().putBoolean("asked", true).apply()
                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        TextButton(onClick = {
            val settings = if (Build.VERSION.SDK_INT >= 26) {
                Intent(if (enabled) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, ProximityNotifications.CHANNEL)
            } else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))
            context.startActivity(settings)
        }) { Text("Ajustes de Android") }
    }
}
@Composable
private fun OrderCard(order: TowerOrder, demo: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(time(order.at) + if (demo) " · Simulación" else " · Firebase", style = MaterialTheme.typography.labelMedium)
        Text(order.action.label, fontWeight = FontWeight.Bold)
        Text(order.status.label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ActivityLog(s: TowerUiState) {
    var ordersOnly by rememberSaveable { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilterChip(!ordersOnly, { ordersOnly = false }, { Text("Eventos") })
        FilterChip(ordersOnly, { ordersOnly = true }, { Text("Órdenes") })
    }
    if (ordersOnly) {
        Text(if (s.demo) "Simulación local · esta sesión" else "Órdenes recientes de la torre", fontWeight = FontWeight.Bold)
        if (s.orders.isEmpty()) Text("Todavía no hay órdenes. Puedes enviarlas desde Control.")
        s.orders.forEach { order -> Panel { OrderCard(order, s.demo) } }
    } else if (s.source == "hardware") History(s.tower.events, true)
    else History((s.tower.events + s.tower.samples).sortedByDescending { it.time })
}

@Composable
private fun Controls(s: TowerUiState, vm: TowerViewModel) {
    val busy = s.orders.any { it.busy }
    val enabled = s.canSend && !busy && !s.pending
    Panel {
        Text(if (s.demo) "Control simulado" else "Control de la torre",
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(when {
            s.demo -> "Prueba local · sin envío a Firebase"
            !s.connected -> "Firebase sin conexión"
            !s.canSend -> "Firebase conectado · esperando datos recientes del ESP32"
            else -> "Firebase conectado · ESP32 con datos recientes"
        }, style = MaterialTheme.typography.bodyMedium)
        if (s.canSend) Text(if (s.tower.armed) "Vigilancia activa" else "Vigilancia detenida",
            fontWeight = FontWeight.SemiBold)
        val next = if (s.tower.armed) TowerAction.STOP else TowerAction.START
        Action(next.label, enabled) { vm.send(next) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(TowerAction.MUTE, TowerAction.UNMUTE).forEach { action ->
                OutlinedButton(onClick = { vm.send(action) }, modifier = Modifier.weight(1f),
                    enabled = enabled && (!s.demo || s.muted != (action == TowerAction.MUTE)),
                    shape = RoundedCornerShape(10.dp)) {
                    Text(if (action == TowerAction.MUTE) "Silenciar" else "Reactivar")
                }
            }
        }
        Text(if (s.demo) {
            if (s.muted) "Sonido silenciado" else "Sonido habilitado"
        } else "Silenciar y reactivar afectan al sonido de la alarma. La torre debe confirmar cada orden.",
            style = MaterialTheme.typography.bodySmall)
        if (s.demo) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Simular falta de respuesta", modifier = Modifier.weight(1f))
            Switch(s.noReply, { vm.simulateTimeout() }, enabled = !busy)
        }
        if (busy || s.noReply) Text("La orden vence en 10 segundos si no llega una confirmación.",
            style = MaterialTheme.typography.bodySmall)
    }
    NotificationPanel(vm)
    s.orders.firstOrNull()?.let { order ->
        Panel {
            Text("Última orden", style = MaterialTheme.typography.titleMedium)
            OrderCard(order, s.demo)
            if (order.status == OrderStatus.FAILED) Text("Revisa los permisos de escritura en commands.")
            if (order.status == OrderStatus.EXPIRED) Text("Comprueba el estado de la torre antes de repetir la orden.")
        }
    }
    if (!s.demo) {
        LaboratoryInfo(s, vm)
        Panel {
            Text("Valores cargados en Firebase", fontWeight = FontWeight.Bold)
            Text(if(s.laboratory == null) "Sin muestra válida" else "Límite de alarma: ${s.tower.threshold} cm")
            Text(if(s.laboratory?.live == true) "Las lecturas del Arduino llegan a través de Firebase." else "Las mediciones y los estados se editan desde la consola. No representan conexión ni actividad de un sensor real.")
            Text("Sesión: ${s.email}", style = MaterialTheme.typography.bodySmall)
        }
        Action("Configurar conexión", action = vm::showConnection)
        OutlinedButton(onClick = vm::logout, modifier = Modifier.fillMaxWidth()) { Text("Cerrar sesión") }
        return
    }
    var threshold by rememberSaveable { mutableStateOf(s.tower.threshold.toString()) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    Panel {
        Text("Distancia de alarma", style = MaterialTheme.typography.titleLarge)
        Text("Valor propuesto de 10 a 100 cm. Se aplica cuando el equipo confirme el cambio.")
        OutlinedTextField(value = threshold, onValueChange = { threshold = it; invalid = false },
            label = { Text("Distancia en centímetros") }, isError = invalid, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done), modifier = Modifier.fillMaxWidth())
        Slider(value = (threshold.toFloatOrNull() ?: s.tower.threshold.toFloat()).coerceIn(10f,100f),
            onValueChange = { threshold = it.toInt().toString(); invalid = false },
            valueRange = 10f..100f, enabled = s.fresh && !s.pending,
            modifier = Modifier.semantics { contentDescription = "Distancia de alarma" })
        if (invalid) Text("Ingresa un valor entre 10 y 100 cm", color = MaterialTheme.colorScheme.error)
        Action("Aplicar distancia", s.fresh && !s.pending) {
            val value = threshold.toIntOrNull()
            invalid = value == null || value !in 10..100
            if (!invalid) vm.threshold(value!!)
        }
    }
    Text(s.message)
    Action("Configurar conexión", action = vm::showConnection)
    OutlinedButton(onClick = vm::logout, modifier = Modifier.fillMaxWidth().heightIn(min=48.dp),
        shape = RoundedCornerShape(10.dp)) { Text("Cerrar sesión") }
}

// Mantiene visibles el origen y las fechas, sin confundir datos de prueba con presencia real.
@Composable
private fun LaboratoryInfo(s: TowerUiState, vm: TowerViewModel) {
    Panel {
        Text(if(s.laboratory?.live == true) "Torre física · Firebase" else "Datos de prueba de Firebase", fontWeight = FontWeight.Bold)
        Text(if(s.connected) "Conectado a Firebase · Lecturas del sensor" else "Sin conexión a Firebase",
            style = MaterialTheme.typography.bodyMedium)
        s.laboratory?.let {
            Text("Sensor: ${it.sensorId}")
            Text("Captura: ${time(it.measuredAt)}", style = MaterialTheme.typography.bodySmall)
            Text("Recibido en la app: ${time(s.appReceivedAt)}", style = MaterialTheme.typography.bodySmall)
        }
        if (s.laboratory?.live == true) {
            Text(if(s.fresh) "Datos recientes del Arduino" else "Sin lecturas recientes de la torre")
            return@Panel
        }
        Text("Datos estáticos: no caducan por inactividad. No indican presencia de un sensor conectado.",
            style = MaterialTheme.typography.bodySmall)
        Action("Guardar registro personal", s.fresh && !s.pending, vm::saveRecord)
    }
}

// La contraseña solo vive en memoria de esta pantalla y no se guarda con rememberSaveable.
@Composable
private fun Connection(s: TowerUiState, vm: TowerViewModel) {
    Text("Iniciar sesión", style = MaterialTheme.typography.headlineLarge)
    Text("Ingresa con tu cuenta para consultar las lecturas de la torre en Firebase.")
    val labels = remember { linkedMapOf("project" to "ID del proyecto", "appId" to "ID de aplicación Firebase",
        "apiKey" to "Clave API de Firebase", "url" to "URL de Realtime Database",
        "device" to "Identificador de la torre", "email" to "Correo", "password" to "Contraseña") }
    val fields = remember { mutableStateMapOf<String, String>().apply {
        labels.keys.forEach { put(it, if (it == "password") "" else vm.saved(it)) }
    } }
    var advanced by rememberSaveable { mutableStateOf(vm.saved("project").isBlank()) }
    // El acceso cotidiano solo necesita credenciales; la configuración se puede desplegar aparte.
    val ordered = listOf("email", "password") + if (advanced) listOf("project", "appId", "apiKey", "url", "device") else emptyList()
    ordered.forEach { key ->
        val label = labels.getValue(key)
        OutlinedTextField(value = fields[key].orEmpty(), onValueChange = { fields[key] = it },
            label = { Text(label) }, enabled = !s.connecting, singleLine = true,
            visualTransformation = if (key == "password") PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = when (key) {
                "password" -> KeyboardType.Password; "email" -> KeyboardType.Email; "url" -> KeyboardType.Uri
                else -> KeyboardType.Text
            }), modifier = Modifier.fillMaxWidth())
    }
    TextButton(onClick = { advanced = !advanced }, enabled = !s.connecting) {
        Text(if (advanced) "Ocultar configuración de Firebase" else "Configurar Firebase y torre")
    }
    s.loginError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (s.connecting) { CircularProgressIndicator(); Text("Conectando…") }
    Action("Iniciar sesión y conectar", !s.connecting) { vm.login(fields.toMap(), fields["password"].orEmpty()) }
    Action("Volver", !s.connecting, vm::welcome)
}

private fun distanceLabel(s: TowerUiState) = if (!s.fresh) "— cm" else s.tower.distance?.let { "$it cm" } ?: "Sin eco válido"
private fun time(value: Long) = SimpleDateFormat("dd/MM HH:mm:ss", Locale.forLanguageTag("es-CL")).format(Date(value))
private fun eventName(value: String) = when (value) {
    "LECTURA_INICIAL" -> "Lectura normal recibida"
    "NORMAL" -> "Lectura normal"
    "SIN_MEDICION" -> "Sin eco válido"
    "FALLO_POSICION" -> "Fallo de posición"
    "PRECAUCION" -> "Objeto en zona de precaución"
    "DETENIDO", "RECUPERANDO", "INICIANDO" -> stateLabel(value)
    "MUESTRA_LABORATORIO" -> "Muestra de laboratorio"
    "ALARMA_SONORA" -> "Alarma de proximidad"
    "ALARMA_SILENCIOSA" -> "Detección sin aviso sonoro"
    "MOVIMIENTO_PIR" -> "Movimiento detectado"
    "RECUPERADO" -> "Zona liberada"
    "CONTROL_armed" -> "Vigilancia actualizada"
    "CONTROL_silence" -> "Aviso silenciado"
    "CONTROL_thresholdCm" -> "Distancia de alarma actualizada"
    else -> value.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}
