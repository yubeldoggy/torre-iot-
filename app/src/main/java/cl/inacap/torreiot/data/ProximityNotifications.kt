package cl.inacap.torreiot.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import cl.inacap.torreiot.MainActivity
import cl.inacap.torreiot.R
import cl.inacap.torreiot.model.TowerEvent

class ProximityNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)!!
    companion object {
        const val CHANNEL = "proximity"
        const val OPEN = "cl.inacap.torreiot.OPEN_ALERTS"
    }
    init {
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Alertas de proximidad",
                NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Aviso al detectar un objeto en la zona de alarma"
                enableVibration(true)
            })
        }
    }

    fun enabled(): Boolean = manager.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) &&
        (Build.VERSION.SDK_INT < 26 || manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE)

    // Si el permiso está en pantalla, se conserva solo la última alerta durante unos segundos.
    private var pending: Pair<TowerEvent,String>? = null
    fun retry() {
        val (event, name) = pending ?: return
        pending = null
        if (System.currentTimeMillis() - event.time in -2000L..15000L && enabled()) post(event, name)
    }
    fun clear() {
        pending = null
        manager.cancelAll()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun post(event: TowerEvent, name: String, test: Boolean = false): Boolean {
        if (!enabled()) {
            if (!test) pending = event to name
            return false
        }
        pending = null
        val intent = Intent(context, MainActivity::class.java).apply {
            action = OPEN
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val tap = PendingIntent.getActivity(context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL)
            else Notification.Builder(context).setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_SOUND or Notification.DEFAULT_VIBRATE)
        val detail = event.distance?.let { "Objeto a $it cm" } ?: "Objeto cercano"
        val notice = builder.setSmallIcon(R.drawable.ic_proximity)
            .setContentTitle(if (test) "Prueba de notificación" else "$name · Alerta de proximidad")
            .setContentText(if (test) "Avisos habilitados en este teléfono." else "$detail · Ángulo ${event.angle}°")
            .setContentIntent(tap).setAutoCancel(true).setWhen(event.time)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_EVENT)
            .build()
        return try {
            manager.notify(event.id, 1, notice)
            true
        } catch (_: SecurityException) { false }
    }
}
