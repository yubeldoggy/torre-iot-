package cl.inacap.torreiot

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Pruebas en Android: verifican acciones reales de Compose sin usar una cuenta de Firebase.
@RunWith(AndroidJUnit4::class)
class TowerAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private fun click(text: String) { rule.onNodeWithText(text).performScrollTo().performClick() }
    private fun tab(text: String) { rule.onNode(hasText(text) and hasClickAction()).performClick() }
    private fun demo() = click("Vista previa sin conexión")

    @Test fun alarmPostsOneNotificationWhenAllowed() {
        val manager = rule.activity.getSystemService(android.app.NotificationManager::class.java)!!
        org.junit.Assume.assumeTrue(manager.areNotificationsEnabled())
        demo()
        click("Simular objeto a 22 cm")
        rule.waitUntil(15000) { manager.activeNotifications.any {
            it.notification.extras.getString(android.app.Notification.EXTRA_TITLE)?.contains("Alerta de proximidad") == true
        } }
        org.junit.Assert.assertEquals(1, manager.activeNotifications.size)
        org.junit.Assert.assertTrue(manager.activeNotifications.first().notification.extras
            .getString(android.app.Notification.EXTRA_TEXT).orEmpty().contains("22 cm"))
    }

    @Test fun controlSimulatesRepliesAndTimeout() {
        demo(); tab("Control")
        click("Silenciar")
        rule.waitUntil(5000) { rule.onAllNodesWithText("Sonido silenciado").fetchSemanticsNodes().isNotEmpty() }
        click("Reactivar")
        rule.waitUntil(5000) { rule.onAllNodesWithText("Sonido habilitado").fetchSemanticsNodes().isNotEmpty() }
        click("Desactivar vigilancia")
        rule.waitUntil(5000) { rule.onAllNodesWithText("Vigilancia detenida").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(isToggleable()).performScrollTo().performClick()
        click("Activar vigilancia")
        rule.onNodeWithText("Pendiente de confirmación").assertExists()
        rule.waitUntil(15000) { rule.onAllNodesWithText("Vencida · sin confirmación").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Vigilancia detenida").assertExists()
        tab("Historial"); click("Órdenes")
        rule.onAllNodesWithText("Confirmada").assertCountEquals(3)
        rule.onNodeWithText("Vencida · sin confirmación").assertExists()
    }

    // Capturas de las vistas reales para revisar distribución y legibilidad tras cambios de diseño.
    private fun capture(name: String) {
        rule.waitForIdle()
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/TorreIoT-$name.png").use { descriptor ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        }
    }

    @Test fun loginRejectsEmptyFormAndCanReturn() {
        click("Iniciar sesión")
        click("Iniciar sesión y conectar")
        rule.onNodeWithText("Completa los datos de conexión y la cuenta.").assertExists()
        click("Volver")
        rule.onNodeWithText("Vista previa sin conexión").assertExists()
    }

    @Test fun thresholdValidatesAndSurvivesRecreation() {
        demo(); capture("inicio"); tab("Control"); capture("control")
        rule.onNodeWithText("Distancia en centímetros").performScrollTo().performTextReplacement("101")
        rule.onNodeWithText("Distancia en centímetros").performImeAction()
        click("Aplicar distancia")
        rule.onNodeWithText("Ingresa un valor entre 10 y 100 cm").assertExists()
        rule.onNodeWithText("Distancia en centímetros").performTextReplacement("20")
        rule.onNodeWithText("Distancia en centímetros").performImeAction()
        click("Aplicar distancia")
        rule.activityRule.scenario.recreate()
        rule.onNodeWithText("20").assertExists()
        tab("Historial")
        rule.onNodeWithText("Distancia de alarma actualizada").assertExists()
        capture("historial")
    }

    @Test fun alarmCanBeSilencedAndSurveillancePaused() {
        demo(); click("Simular objeto a 22 cm")
        rule.waitUntil(5000) { rule.onAllNodesWithText("Buzzer · aviso activo").fetchSemanticsNodes().isNotEmpty() }
        click("Silenciar aviso actual")
        rule.onNodeWithText("Buzzer · silenciado").assertExists()
        tab("Historial")
        rule.onNodeWithText("Aviso silenciado").assertExists()
        tab("Inicio"); click("Desactivar vigilancia")
        rule.onNodeWithText("Vigilancia desactivada").assertExists()
        click("Activar vigilancia")
        rule.onNodeWithText("Desactivar vigilancia").assertExists()
        tab("Barrido")
        rule.onNodeWithContentDescription("Barrido", substring = true).assertExists()
        capture("barrido")
    }
}
