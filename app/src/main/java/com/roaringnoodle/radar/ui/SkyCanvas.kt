package com.roaringnoodle.radar.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roaringnoodle.radar.model.Satellite
import com.roaringnoodle.radar.ui.theme.Mono
import com.roaringnoodle.radar.ui.theme.Palette

/**
 * Satellites overhead, drawn where they really are. The centre is straight up, the edge is the
 * horizon, and the view turns with the compass so north on screen is north in the world.
 */
@Composable
fun SkyCanvas(satellites: List<Satellite>, heading: Float, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "sky")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(6_000, easing = LinearEasing)),
        label = "sweep",
    )
    val textMeasurer = rememberTextMeasurer()
    val faint = TextStyle(color = Palette.TextFaint, fontSize = 9.sp, fontFamily = Mono)

    Canvas(modifier) {
        val center = this.center
        val radius = size.minDimension / 2f - 22.dp.toPx()

        drawBackdrop(center, radius)

        // Elevation rings: horizon, 30°, 60°
        listOf(0f to "0°", 30f to "30°", 60f to "60°").forEach { (elevation, label) ->
            val r = radius * (90f - elevation) / 90f
            drawCircle(Palette.Grid, r, center, style = Stroke((if (elevation == 0f) 1.5f else 1f).dp.toPx()))
            if (elevation > 0f) {
                drawText(textMeasurer, label, Offset(center.x + 4.dp.toPx(), center.y - r + 2.dp.toPx()), faint)
            }
        }

        // Compass ticks and cardinal points, turned by the heading
        for (deg in 0 until 360 step 15) {
            val a = deg - heading
            val long = deg % 45 == 0
            drawLine(
                Palette.Grid,
                RadarGeometry.point(center, a, radius),
                RadarGeometry.point(center, a, radius - (if (long) 8 else 4).dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
        }
        listOf("N" to 0f, "E" to 90f, "S" to 180f, "W" to 270f).forEach { (label, az) ->
            val style = TextStyle(
                color = if (label == "N") Palette.Alert else Palette.TextDim,
                fontSize = 12.sp,
                fontFamily = Mono,
                fontWeight = FontWeight.Bold,
            )
            val layout = textMeasurer.measure(label, style)
            val p = RadarGeometry.point(center, az - heading, radius + 12.dp.toPx())
            drawText(layout, topLeft = Offset(p.x - layout.size.width / 2f, p.y - layout.size.height / 2f))
        }

        drawSweep(center, radius, sweep)

        // Satellites
        satellites
            .filter { !(it.azimuth == 0f && it.elevation == 0f) && it.elevation >= 0f }
            .forEach { sat ->
                val r = radius * (90f - sat.elevation.coerceIn(0f, 90f)) / 90f
                val p = RadarGeometry.point(center, sat.azimuth - heading, r)
                val strength = (sat.cn0 / 50f).coerceIn(0.1f, 1f)
                val dot = 3.dp.toPx() + 3.dp.toPx() * strength
                val c = Palette.Satellite.copy(alpha = 0.45f + 0.55f * strength)
                if (sat.usedInFix) {
                    drawCircle(c, dot, p)
                } else {
                    drawCircle(c, dot, p, style = Stroke(1.5.dp.toPx()))
                }
                val layout = textMeasurer.measure(
                    "${sat.constellation.letter}${sat.svid}",
                    TextStyle(color = Palette.Satellite.copy(alpha = 0.75f), fontSize = 8.sp, fontFamily = Mono),
                )
                drawText(layout, topLeft = Offset(p.x + dot + 2.dp.toPx(), p.y - layout.size.height / 2f))
            }

        // Marker for the way the phone is pointing (top of the screen)
        val tip = Offset(center.x, center.y - radius + 10.dp.toPx())
        val marker = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(tip.x - 5.dp.toPx(), tip.y + 8.dp.toPx())
            lineTo(tip.x + 5.dp.toPx(), tip.y + 8.dp.toPx())
            close()
        }
        drawPath(marker, Palette.Sweep.copy(alpha = 0.8f))

        // Zenith
        drawCircle(Palette.Text, 2.dp.toPx(), center)
    }
}
