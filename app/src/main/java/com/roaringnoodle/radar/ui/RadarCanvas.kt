package com.roaringnoodle.radar.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind
import com.roaringnoodle.radar.ui.theme.Mono
import com.roaringnoodle.radar.ui.theme.Palette
import com.roaringnoodle.radar.ui.theme.color
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin

/**
 * Where a signal sits on the radar. Distance from the centre is the (rough) estimated distance.
 * The angle is NOT a real direction: a phone can't tell where a signal comes from, so each
 * kind of signal gets its own slice of the circle and each device a stable spot inside it.
 */
object RadarGeometry {
    private val MIN_LOG = log10(0.3)
    private val MAX_LOG = log10(60.0)
    private const val INNER = 0.86f
    const val NETWORK_BAND = 0.93f
    const val CELL_BAND = 0.985f

    val rings = listOf(1.0 to "1m", 3.0 to "3m", 10.0 to "10m", 30.0 to "30m")

    fun radiusFor(metres: Double): Float =
        (((log10(metres.coerceIn(0.3, 60.0)) - MIN_LOG) / (MAX_LOG - MIN_LOG)) * INNER).toFloat()

    /** Slice of the circle for each kind, in degrees clockwise from the top. */
    fun sector(kind: SignalKind): Pair<Float, Float> = when (kind) {
        SignalKind.BLUETOOTH -> 0f to 180f
        SignalKind.WIFI -> 180f to 290f
        SignalKind.NETWORK -> 290f to 335f
        SignalKind.CELL -> 335f to 360f
        SignalKind.NFC -> 0f to 360f
    }

    /** (angle in degrees clockwise from the top, radius as a fraction of the radar). */
    fun polar(s: Signal): Pair<Float, Float> {
        val h1 = hash01(s.id, 1)
        val h2 = hash01(s.id, 2)
        if (s.kind == SignalKind.NFC) return h1 * 360f to 0.06f
        val (start, end) = sector(s.kind)
        val pad = minOf(5f, (end - start) * 0.15f)
        val angle = start + pad + h1 * (end - start - 2 * pad)
        val radius = when {
            s.kind == SignalKind.CELL -> CELL_BAND - 0.035f * h2
            s.distanceM != null -> radiusFor(s.distanceM)
            else -> NETWORK_BAND - 0.035f * h2
        }
        return angle to radius
    }

    fun point(center: Offset, angleDeg: Float, radius: Float): Offset {
        val rad = Math.toRadians(angleDeg.toDouble())
        return Offset(center.x + radius * sin(rad).toFloat(), center.y - radius * cos(rad).toFloat())
    }

    private fun hash01(key: String, salt: Int): Float {
        var h = key.hashCode() xor (salt * 0x9E3779B9L.toInt())
        h = h xor (h ushr 16)
        h *= 0x85EBCA6BL.toInt()
        h = h xor (h ushr 13)
        h *= 0xC2B2AE35L.toInt()
        h = h xor (h ushr 16)
        return (h ushr 8) / 16_777_216f
    }
}

@Composable
fun RadarCanvas(
    signals: List<Signal>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4_000, easing = LinearEasing)),
        label = "sweep",
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_400, easing = LinearEasing)),
        label = "pulse",
    )
    val textMeasurer = rememberTextMeasurer()
    val latestSignals by rememberUpdatedState(signals)
    val latestOnSelect by rememberUpdatedState(onSelect)

    val labelStyle = TextStyle(color = Palette.TextFaint, fontSize = 9.sp, fontFamily = Mono)

    Canvas(
        modifier.pointerInput(Unit) {
            detectTapGestures { tap ->
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = minOf(size.width, size.height) / 2f - 22.dp.toPx()
                val nearest = latestSignals
                    .map { s ->
                        val (a, r) = RadarGeometry.polar(s)
                        s to RadarGeometry.point(center, a, r * radius)
                    }
                    .minByOrNull { (_, p) -> (p - tap).getDistance() }
                if (nearest != null && (nearest.second - tap).getDistance() < 30.dp.toPx()) {
                    latestOnSelect(nearest.first.id)
                }
            }
        },
    ) {
        val center = this.center
        val radius = size.minDimension / 2f - 22.dp.toPx()
        val now = System.currentTimeMillis()

        drawBackdrop(center, radius)

        // Distance rings with labels
        RadarGeometry.rings.forEach { (metres, label) ->
            val r = RadarGeometry.radiusFor(metres) * radius
            drawCircle(Palette.Grid, r, center, style = Stroke(1.dp.toPx()))
            drawText(textMeasurer, label, Offset(center.x + 4.dp.toPx(), center.y - r + 2.dp.toPx()), labelStyle)
        }
        // Outer bands: "on your network" and "masts"
        drawCircle(
            Palette.Grid.copy(alpha = 0.7f),
            RadarGeometry.NETWORK_BAND * radius + 6.dp.toPx(),
            center,
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f))),
        )
        drawCircle(Palette.Grid, radius, center, style = Stroke(1.5.dp.toPx()))

        // Sector dividers and labels
        listOf(SignalKind.BLUETOOTH, SignalKind.WIFI, SignalKind.NETWORK, SignalKind.CELL).forEach { kind ->
            val (start, end) = RadarGeometry.sector(kind)
            drawLine(
                Palette.Grid.copy(alpha = 0.55f),
                RadarGeometry.point(center, start, RadarGeometry.radiusFor(0.6) * radius),
                RadarGeometry.point(center, start, radius),
                strokeWidth = 1.dp.toPx(),
            )
            val layout = textMeasurer.measure(kind.tag, TextStyle(color = kind.color().copy(alpha = 0.7f), fontSize = 9.sp, fontFamily = Mono))
            val p = RadarGeometry.point(center, (start + end) / 2f, radius + 12.dp.toPx())
            drawText(layout, topLeft = Offset(p.x - layout.size.width / 2f, p.y - layout.size.height / 2f))
        }

        // Tick marks around the edge
        for (deg in 0 until 360 step 10) {
            val long = deg % 30 == 0
            drawLine(
                Palette.Grid,
                RadarGeometry.point(center, deg.toFloat(), radius),
                RadarGeometry.point(center, deg.toFloat(), radius - (if (long) 7 else 3).dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
        }

        drawSweep(center, radius, sweep)

        // Blips
        signals.forEach { s ->
            val (angle, frac) = RadarGeometry.polar(s)
            val p = RadarGeometry.point(center, angle, frac * radius)
            val sincePass = ((sweep - angle) % 360f + 360f) % 360f
            val glow = exp(-sincePass / 70f)
            val alpha = (0.45f + 0.55f * glow) * s.freshness(now)
            val strength = ((s.rssi ?: -85) + 100).coerceIn(0, 60) / 60f
            val dot = (3.dp.toPx() + 3.dp.toPx() * strength)
            drawBlip(s, p, dot, alpha, pulse, s.id == selectedId)
        }

        // Selected label
        signals.firstOrNull { it.id == selectedId }?.let { s ->
            val (angle, frac) = RadarGeometry.polar(s)
            val p = RadarGeometry.point(center, angle, frac * radius)
            val layout = textMeasurer.measure(s.name.take(24), TextStyle(color = Palette.Text, fontSize = 11.sp, fontFamily = Mono))
            val padding = 4.dp.toPx()
            var x = p.x + 12.dp.toPx()
            if (x + layout.size.width + padding > size.width) x = p.x - 12.dp.toPx() - layout.size.width
            val y = p.y - layout.size.height / 2f
            drawRoundRect(
                Palette.Surface.copy(alpha = 0.9f),
                topLeft = Offset(x - padding, y - padding / 2),
                size = Size(layout.size.width + padding * 2, layout.size.height + padding),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
            )
            drawText(layout, topLeft = Offset(x, y))
        }

        // You, in the middle
        drawCircle(Palette.Sweep.copy(alpha = 0.25f * (1f - pulse)), 4.dp.toPx() + 10.dp.toPx() * pulse, center)
        drawCircle(Palette.Text, 3.dp.toPx(), center)
    }
}

internal fun DrawScope.drawBackdrop(center: Offset, radius: Float) {
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFF0B1B1B), Color(0xFF071012), Palette.Bg),
            center = center,
            radius = radius * 1.08f,
        ),
        radius * 1.08f,
        center,
    )
}

internal fun DrawScope.drawSweep(center: Offset, radius: Float, sweepDeg: Float) {
    // sweepGradient starts at 3 o'clock; rotate so its bright end sits on the sweep line.
    rotate(sweepDeg - 90f, pivot = center) {
        drawCircle(
            Brush.sweepGradient(
                0f to Color.Transparent,
                0.80f to Color.Transparent,
                1f to Palette.Sweep.copy(alpha = 0.30f),
                center = center,
            ),
            radius,
            center,
        )
    }
    drawLine(
        Palette.Sweep.copy(alpha = 0.85f),
        center,
        RadarGeometry.point(center, sweepDeg, radius),
        strokeWidth = 1.5.dp.toPx(),
    )
}

private fun DrawScope.drawBlip(s: Signal, p: Offset, dot: Float, alpha: Float, pulse: Float, selected: Boolean) {
    val c = if (s.isTracker) Palette.Alert else s.kind.color()
    // soft glow
    drawCircle(
        Brush.radialGradient(listOf(c.copy(alpha = 0.45f * alpha), Color.Transparent), center = p, radius = dot * 3.5f),
        dot * 3.5f,
        p,
    )
    when (s.kind) {
        SignalKind.NETWORK -> {
            rotate(45f, pivot = p) {
                drawRect(c.copy(alpha = alpha), topLeft = Offset(p.x - dot * 0.8f, p.y - dot * 0.8f), size = Size(dot * 1.6f, dot * 1.6f))
            }
        }
        SignalKind.CELL -> {
            val path = Path().apply {
                moveTo(p.x, p.y - dot * 1.1f)
                lineTo(p.x + dot, p.y + dot * 0.8f)
                lineTo(p.x - dot, p.y + dot * 0.8f)
                close()
            }
            drawPath(path, c.copy(alpha = alpha))
        }
        else -> drawCircle(c.copy(alpha = alpha), dot, p)
    }
    if (s.isConnected) {
        drawCircle(c.copy(alpha = alpha * 0.9f), dot + 4.dp.toPx(), p, style = Stroke(1.2.dp.toPx()))
    }
    if (s.isTracker) {
        drawCircle(
            Palette.Alert.copy(alpha = (1f - pulse) * 0.9f),
            dot + 16.dp.toPx() * pulse,
            p,
            style = Stroke(1.5.dp.toPx()),
        )
    }
    if (selected) {
        drawCircle(Palette.Text, dot + 7.dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
    }
}
