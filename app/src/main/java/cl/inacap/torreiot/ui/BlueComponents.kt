package cl.inacap.torreiot.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

internal val TowerPrimary = Color(0xFF151515)
internal val TowerInk = Color(0xFF181818)
internal val TowerPale = Color(0xFFE6E6E6)
internal val TowerAlert = Color(0xFF202020)

// Iconos vectoriales simples: mantienen la misma forma en cualquier tamaño de pantalla.
@Composable
internal fun TabGlyph(index: Int, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        val stroke = Stroke(1.8f * u, cap = StrokeCap.Round)
        fun line(x: Float, y: Float, xx: Float, yy: Float) =
            drawLine(tint, Offset(x*u,y*u), Offset(xx*u,yy*u), 1.8f*u, StrokeCap.Round)
        when (index) {
            0 -> {
                val p = Path().apply { moveTo(3*u,11*u); lineTo(12*u,3*u); lineTo(21*u,11*u)
                    moveTo(5*u,10*u); lineTo(5*u,21*u); lineTo(10*u,21*u); lineTo(10*u,15*u)
                    lineTo(14*u,15*u); lineTo(14*u,21*u); lineTo(19*u,21*u); lineTo(19*u,10*u) }
                drawPath(p,tint,style=stroke)
            }
            1 -> { drawCircle(tint,9*u,Offset(12*u,12*u),style=stroke)
                drawCircle(tint,5*u,Offset(12*u,12*u),style=stroke); line(12f,12f,18f,5f) }
            2 -> { drawCircle(tint,9*u,Offset(12*u,12*u),style=stroke)
                line(12f,6f,12f,12f); line(12f,12f,16f,14f) }
            else -> { for (i in 0..2) { val y=5f+i*7; line(3f,y,21f,y)
                drawCircle(tint,2.5f*u,Offset((if(i==1) 16f else 8f)*u,y*u),style=stroke) } }
        }
    }
}
