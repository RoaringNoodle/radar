package com.roaringnoodle.radar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roaringnoodle.radar.ui.theme.Mono
import com.roaringnoodle.radar.ui.theme.Palette

@Composable
fun PermissionGate(onGrant: () -> Unit, onOpenSettings: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.Bg).systemBarsPadding()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "RADAR",
                color = Palette.Text,
                fontFamily = Mono,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                letterSpacing = 8.sp,
            )
            Spacer(Modifier.height(12.dp))
            RadarCanvas(
                signals = emptyList(),
                selectedId = null,
                onSelect = {},
                modifier = Modifier.fillMaxWidth(0.8f).aspectRatio(1f),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "See the invisible signals around you.",
                color = Palette.Text,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Reason("NEARBY DEVICES", "Listen for Bluetooth headphones, watches, trackers and beacons.")
                Reason(
                    "LOCATION",
                    "Android requires it for Wi-Fi scans, mobile masts and GPS satellites. " +
                        "Radar works entirely on your phone and never sends your location anywhere.",
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "ALLOW ACCESS",
                color = Palette.Bg,
                fontFamily = Mono,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Palette.Sweep, RoundedCornerShape(10.dp))
                    .clickable(onClick = onGrant)
                    .padding(vertical = 14.dp),
            )
            Text(
                "Already said no? Open app settings",
                color = Palette.TextDim,
                fontSize = 13.sp,
                modifier = Modifier
                    .clickable(onClick = onOpenSettings)
                    .padding(vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun Reason(title: String, body: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, color = Palette.Sweep, fontFamily = Mono, fontSize = 11.sp, letterSpacing = 2.sp)
        Text(body, color = Palette.TextDim, fontSize = 14.sp)
    }
}
