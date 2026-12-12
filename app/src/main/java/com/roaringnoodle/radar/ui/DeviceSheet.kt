package com.roaringnoodle.radar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceSheet(signal: Signal, now: Long, onDismiss: () -> Unit, onHunt: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accent = if (signal.isTracker) Palette.Alert else signal.kind.color()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Palette.Surface,
        contentColor = Palette.Text,
        scrimColor = Color.Black.copy(alpha = 0.55f),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KindTag(signal.kind)
                Spacer(Modifier.width(8.dp))
                Text(signal.category.uppercase(), color = Palette.TextDim, fontFamily = Mono, fontSize = 11.sp)
                if (signal.isConnected) {
                    Spacer(Modifier.width(8.dp))
                    Pill(if (signal.kind == SignalKind.NETWORK) "ROUTER" else "CONNECTED", accent)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(signal.name, color = Palette.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            signal.vendor?.let {
                Text(it, color = Palette.TextDim, fontSize = 14.sp)
            }

            if (signal.isTracker) {
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, Palette.Alert.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .background(Palette.Alert.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                ) {
                    Text("Item tracker", color = Palette.Alert, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Seen for ${duration(now - signal.firstSeen)}. Trackers near their owner are normal. " +
                            "If an unknown one keeps showing up wherever you go, use Hunt mode to find it, " +
                            "and check your phone's unknown tracker alerts.",
                        color = Palette.Text,
                        fontSize = 13.sp,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("SIGNAL", signal.rssi?.let { "$it" } ?: "—", "dBm")
                Stat("DISTANCE", signal.distanceM?.let { "~" + Distance.format(it) } ?: "—", if (signal.distanceM != null) "estimate" else "unknown")
                Stat("LAST SEEN", ago(signal.ageMs(now)), "first ${ago(now - signal.firstSeen)}")
            }

            if (signal.history.size > 1) {
                Spacer(Modifier.height(14.dp))
                Sparkline(signal.history, accent, Modifier.fillMaxWidth().height(56.dp))
            }

            if (signal.rssi != null && signal.kind != SignalKind.NFC) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "HUNT",
                    color = Palette.Bg,
                    fontFamily = Mono,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(accent, RoundedCornerShape(10.dp))
                        .clickable(onClick = onHunt)
                        .padding(vertical = 14.dp),
                )
                Text(
                    "Walk around: beeps speed up as the signal gets stronger.",
                    color = Palette.TextDim,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            Spacer(Modifier.height(18.dp))
            Text("DETAILS", color = Palette.TextFaint, fontFamily = Mono, fontSize = 11.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            signal.details.forEach { (key, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(key, color = Palette.TextDim, fontSize = 13.sp, modifier = Modifier.width(130.dp))
                    Text(value, color = Palette.Text, fontFamily = Mono, fontSize = 12.sp, modifier = Modifier.weight(1f))
                }
            }

            if (signal.distanceM != null && signal.kind != SignalKind.NFC) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Distance is estimated from signal strength. Walls, bodies and pockets make things look further away than they are.",
                    color = Palette.TextFaint,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, sub: String) {
    Column {
        Text(label, color = Palette.TextFaint, fontFamily = Mono, fontSize = 10.sp, letterSpacing = 1.sp)
        Text(value, color = Palette.Text, fontFamily = Mono, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = Palette.TextDim, fontSize = 11.sp)
    }
}
