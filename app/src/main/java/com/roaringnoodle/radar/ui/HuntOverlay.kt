package com.roaringnoodle.radar.ui

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roaringnoodle.radar.model.Distance
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind
import com.roaringnoodle.radar.ui.theme.Mono
import com.roaringnoodle.radar.ui.theme.Palette
import com.roaringnoodle.radar.ui.theme.color
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Geiger-counter mode: one device, beeping faster as you get closer. */
@Composable
fun HuntOverlay(signal: Signal, now: Long, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    var muted by rememberSaveable { mutableStateOf(false) }
    val recent = signal.history.takeLast(4)
    val smoothed = if (recent.isEmpty()) signal.rssi?.toDouble() else recent.average()
    val lost = signal.isStale(now)
    // -95 dBm reads as "cold", -35 dBm as "right on top of it".
    val proximity = if (lost || smoothed == null) 0f else ((smoothed + 95.0) / 60.0).toFloat().coerceIn(0f, 1f)
    val trend = trendOf(signal.history)
    val base = if (signal.isTracker) Palette.Alert else signal.kind.color()
    val hot = lerp(base, Color.White, (proximity - 0.6f).coerceIn(0f, 0.4f) * 1.5f)

    val currentProximity by rememberUpdatedState(proximity)
    val currentMuted by rememberUpdatedState(muted)

    // Beeps
    LaunchedEffect(Unit) {
        val tone = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 70)
        } catch (e: RuntimeException) {
            null
        }
        try {
            while (isActive) {
                val p = currentProximity
                if (!currentMuted && p > 0f) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
                delay((1_300 - 1_150 * p).toLong().coerceAtLeast(130))
            }
        } finally {
            tone?.release()
        }
    }

    // Pulse rings speed up with proximity
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (isActive) {
            withFrameNanos { t ->
                if (last != 0L) {
                    val dt = (t - last) / 1_000_000_000f
                    phase = (phase + dt * (0.3f + 2.2f * currentProximity)) % 1f
                }
                last = t
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .systemBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "HUNT MODE",
                    color = hot,
                    fontFamily = Mono,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (muted) "SOUND OFF" else "SOUND ON",
                    color = Palette.TextDim,
                    fontFamily = Mono,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .border(1.dp, Palette.Outline, RoundedCornerShape(50))
                        .clickable { muted = !muted }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
                Spacer(Modifier.padding(4.dp))
                Text(
                    "CLOSE",
                    color = Palette.Text,
                    fontFamily = Mono,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .border(1.dp, Palette.Outline, RoundedCornerShape(50))
                        .clickable(onClick = onClose)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(signal.name, color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(signal.category, color = Palette.TextDim, fontSize = 13.sp)

            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    val maxR = size.minDimension / 2f
                    val core = maxR * (0.12f + 0.22f * proximity)
                    for (i in 0 until 3) {
                        val f = (phase + i / 3f) % 1f
                        drawCircle(
                            hot.copy(alpha = (1f - f) * (0.25f + 0.5f * proximity)),
                            core + (maxR - core) * f,
                            style = Stroke(2.dp.toPx()),
                        )
                    }
                    drawCircle(
                        Brush.radialGradient(listOf(hot.copy(alpha = 0.55f), Color.Transparent), radius = core * 2.2f),
                        core * 2.2f,
                    )
                    drawCircle(hot.copy(alpha = if (lost) 0.25f else 0.95f), core)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (lost) "LOST" else smoothed?.let { "${it.toInt()}" } ?: "—",
                        color = Palette.Bg,
                        fontFamily = Mono,
                        fontWeight = FontWeight.Bold,
                        fontSize = 30.sp,
                    )
                    if (!lost) Text("dBm", color = Palette.Bg, fontFamily = Mono, fontSize = 11.sp)
                }
            }

            Text(
                when {
                    lost -> "SIGNAL LOST · KEEP MOVING"
                    trend > 0 -> "WARMER ▲"
                    trend < 0 -> "COLDER ▼"
                    else -> "STEADY"
                },
                color = when {
                    lost -> Palette.TextDim
                    trend > 0 -> hot
                    trend < 0 -> Palette.Bluetooth
                    else -> Palette.Text
                },
                fontFamily = Mono,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
                fontSize = 16.sp,
            )
            Text(
                signal.distanceM?.let { "about ${Distance.format(it)} away" } ?: "",
                color = Palette.TextDim,
                fontFamily = Mono,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(12.dp))
            Sparkline(signal.history, hot, Modifier.fillMaxWidth().height(64.dp))
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Walk slowly and turn on the spot. Your body blocks signal, so the reading is strongest when you face it.",
                    color = Palette.TextDim,
                    fontSize = 12.sp,
                )
                if (signal.kind == SignalKind.WIFI) {
                    Text(
                        "Wi-Fi only refreshes about every 30 seconds, so pause between steps.",
                        color = Palette.Network,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

/** +1 if the last few readings are stronger than the ones before, -1 if weaker. */
private fun trendOf(history: List<Int>): Int {
    if (history.size < 6) return 0
    val latest = history.takeLast(3).average()
    val before = history.dropLast(3).takeLast(3).average()
    return when {
        latest - before > 2.5 -> 1
        before - latest > 2.5 -> -1
        else -> 0
    }
}
