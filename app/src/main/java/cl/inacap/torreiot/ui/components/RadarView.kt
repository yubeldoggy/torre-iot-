package cl.inacap.torreiot.ui.components

import cl.inacap.torreiot.model.*
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

// Vista que representa las lecturas ultrasónicas por distancia y ángulo en un semicírculo.
class RadarView(context: Context) : View(context) {
    // Al recibir un estado nuevo solicita redibujar la vista mediante invalidate().
    var staticReading = false
    var tower = TowerState()
        set(value) { field = value; invalidate() }
    // Reutiliza las herramientas de dibujo; ANTI_ALIAS_FLAG suaviza los bordes.
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcBounds = RectF()

    // Dibuja el fondo, las referencias, los puntos detectados y la dirección actual.
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(26, 26, 26))
        // Adapta tamaños al dispositivo y sitúa el origen del barrido en el centro inferior.
        val density = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height - 28 * density
        val radius = minOf(width / 2f - 24 * density, cy - 18 * density)
        if (radius <= 0) return
        // Pinta el fondo semicircular sobre el que se mostrarán las distancias.
        paint.color = Color.rgb(36, 36, 36)
        paint.style = Paint.Style.FILL
        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(arcBounds, 180f, 180f, true, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = density
        paint.color = Color.rgb(105, 105, 105)
        // Dibuja cuatro anillos de referencia, equivalentes a 100, 200, 300 y 400 cm.
        for (level in 1..4) {
            val r = radius * level / 4
            arcBounds.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(arcBounds, 180f, 180f, false, paint)
        }
        // Traza las guías angulares. El eje vertical de la pantalla crece hacia abajo, por eso se resta seno.
        for (angle in listOf(15, 45, 90, 135, 165)) {
            val radians = Math.toRadians(angle.toDouble())
            canvas.drawLine(cx, cy, cx + (cos(radians) * radius).toFloat(),
                cy - (sin(radians) * radius).toFloat(), paint)
        }
        // Escribe las etiquetas de ángulo y distancia para interpretar el gráfico.
        paint.style = Paint.Style.FILL; paint.textSize = 11 * density
        paint.color = Color.rgb(220, 220, 220)
        canvas.drawText("180°", 10 * density, cy + 20 * density, paint)
        canvas.drawText("90°", cx - 10 * density, 14 * density, paint)
        canvas.drawText("0°", width - 36 * density, cy + 20 * density, paint)
        for (level in 1..4) {
            canvas.drawText("${level * 100} cm", cx + 6 * density, cy - radius * level / 4 + 13 * density, paint)
        }
        // Muestra puntos de los últimos 30 s: círculo doble dentro del umbral de alarma, punto simple fuera de él.
        for (point in tower.points) {
            if (!staticReading && System.currentTimeMillis() - point.time > 30_000) continue
            val radians = Math.toRadians(point.angle.toDouble())
            // Convierte centímetros a distancia desde el centro usando una escala máxima de 400 cm.
            val r = radius * point.distance.coerceIn(0, 400) / 400
            paint.color = if (point.distance <= tower.threshold) Color.rgb(255, 255, 255) else Color.rgb(220, 220, 220)
            canvas.drawCircle(cx + (cos(radians) * r).toFloat(), cy - (sin(radians) * r).toFloat(), 4 * density, paint)
            if (point.distance <= tower.threshold) {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f * density
                canvas.drawCircle(cx + (cos(radians) * r).toFloat(), cy - (sin(radians) * r).toFloat(), 7 * density, paint)
                paint.style = Paint.Style.FILL
            }
        }
        // La línea indica el ángulo actual del sensor; no representa una detección adicional.
        val angle = Math.toRadians(tower.angle.toDouble())
        paint.color = Color.rgb(220, 220, 220); paint.strokeWidth = 2 * density
        canvas.drawLine(cx, cy, cx + (cos(angle) * radius).toFloat(), cy - (sin(angle) * radius).toFloat(), paint)
        canvas.drawCircle(cx, cy, 5 * density, paint)
        // Describe el barrido para lectores de pantalla y otras herramientas de accesibilidad.
        contentDescription = "Barrido de 0 a 180 grados. Ángulo ${tower.angle}. Distancia ${tower.distance ?: "sin eco"} centímetros."
    }
}
