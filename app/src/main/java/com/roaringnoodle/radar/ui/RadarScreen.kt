package com.roaringnoodle.radar.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.roaringnoodle.radar.Permissions
import com.roaringnoodle.radar.RadarUiState
import com.roaringnoodle.radar.RadarViewModel
import com.roaringnoodle.radar.SensorStatus
import com.roaringnoodle.radar.model.Distance
import com.roaringnoodle.radar.model.Satellite
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind
import com.roaringnoodle.radar.ui.theme.Mono
import com.roaringnoodle.radar.ui.theme.Palette
import com.roaringnoodle.radar.ui.theme.color

private enum class Mode { NEARBY, SKY }

@Composable
fun RadarApp(vm: RadarViewModel) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var permissionTick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionTick++
        vm.refresh()
    }
    val missing = remember(permissionTick, state.status.now) { Permissions.missing(context) }
    val hasAnything = remember(permissionTick, state.status.now) { Permissions.hasAnything(context) }
    val askForPermissions = { launcher.launch(Permissions.all) }

    if (!hasAnything) {
        PermissionGate(onGrant = askForPermissions, onOpenSettings = { openAppSettings(context) })
    } else {
        RadarScreen(vm, state, missing, askForPermissions)
    }
}

@Composable
private fun RadarScreen(vm: RadarViewModel, state: RadarUiState, missing: List<String>, onGrant: () -> Unit) {
    val context = LocalContext.current
    var mode by rememberSaveable { mutableStateOf(Mode.NEARBY) }
    val satellites by vm.satellites.collectAsStateWithLifecycle()
    val heading by vm.heading.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(Palette.Bg)) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Header(state, satellites)
            ModeSwitch(mode) { mode = it }

            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                val screenHeight = LocalConfiguration.current.screenHeightDp.dp
                val side = minOf(maxWidth - 16.dp, screenHeight * 0.46f)
                Box(Modifier.size(side)) {
                    if (mode == Mode.NEARBY) {
                        RadarCanvas(
                            signals = state.signals,
                            selectedId = state.selected?.id,
                            onSelect = vm::select,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        SkyCanvas(satellites, heading, Modifier.fillMaxSize())
                    }
                }
            }

            if (mode == Mode.NEARBY) {
                FilterRow(state, vm::toggleFilter)
                Warnings(state.status, missing, onGrant, context)
                SignalList(state, onClick = { vm.select(it.id) }, modifier = Modifier.weight(1f))
            } else {
                SkyInfo(satellites, state.status)
                SatelliteList(satellites, Modifier.weight(1f))
            }
        }

        state.hunting?.let { HuntOverlay(it, state.status.now, onClose = vm::stopHunt) }
        state.selected?.let { signal ->
            DeviceSheet(
                signal = signal,
                now = state.status.now,
                onDismiss = { vm.select(null) },
                onHunt = { vm.hunt(signal.id) },
            )
        }
    }
}

@Composable
private fun Header(state: RadarUiState, satellites: List<Satellite>) {
    val s = state.status
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "RADAR",
                color = Palette.Text,
                fontFamily = Mono,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                letterSpacing = 6.sp,
            )
            val total = state.counts.values.sum()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$total signals",
                    color = Palette.TextDim,
                    fontFamily = Mono,
                    fontSize = 11.sp,
                )
                if (state.trackers > 0) {
                    Spacer(Modifier.width(8.dp))
                    Pill("${state.trackers} TRACKER${if (state.trackers > 1) "S" else ""}", Palette.Alert)
                }
            }
        }
        StatusDot("BT", s.bluetoothScanning, Palette.Bluetooth)
        StatusDot("WIFI", s.locationOn, Palette.Wifi)
        StatusDot("GPS", s.gpsOn && satellites.isNotEmpty(), Palette.Satellite)
        StatusDot("NFC", s.nfcOn, Palette.Nfc)
    }
}

@Composable
private fun StatusDot(label: String, on: Boolean, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 5.dp)) {
        Box(
            Modifier
                .size(7.dp)
                .background(if (on) color else Palette.TextFaint.copy(alpha = 0.5f), CircleShape),
        )
        Spacer(Modifier.height(3.dp))
        Text(label, color = if (on) Palette.TextDim else Palette.TextFaint, fontFamily = Mono, fontSize = 8.sp)
    }
}

@Composable
private fun ModeSwitch(mode: Mode, onChange: (Mode) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        listOf(Mode.NEARBY to "NEARBY", Mode.SKY to "SKY").forEach { (m, label) ->
            val active = m == mode
            Column(
                Modifier
                    .clickable { onChange(m) }
                    .padding(end = 20.dp, top = 4.dp, bottom = 4.dp),
            ) {
                Text(
                    label,
                    color = if (active) Palette.Text else Palette.TextFaint,
                    fontFamily = Mono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .width(if (active) 24.dp else 0.dp)
                        .height(2.dp)
                        .background(Palette.Sweep),
                )
            }
        }
    }
}

@Composable
private fun FilterRow(state: RadarUiState, onToggle: (SignalKind) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SignalKind.entries.forEach { kind ->
            val on = kind in state.filters
            val c = kind.color()
            Row(
                Modifier
                    .border(1.dp, if (on) c.copy(alpha = 0.7f) else Palette.Outline, RoundedCornerShape(50))
                    .background(if (on) c.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(50))
                    .clickable { onToggle(kind) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).background(if (on) c else Palette.TextFaint, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(
                    "${kind.label.uppercase()} ${state.counts[kind] ?: 0}",
                    color = if (on) Palette.Text else Palette.TextFaint,
                    fontFamily = Mono,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun Warnings(status: SensorStatus, missing: List<String>, onGrant: () -> Unit, context: Context) {
    val items = buildList<Pair<String, () -> Unit>> {
        if (missing.isNotEmpty()) add("Some sensors need permission · tap to allow" to onGrant)
        if (status.bluetoothSupported && !status.bluetoothOn) {
            add("Bluetooth is off · tap to open settings" to { open(context, Settings.ACTION_BLUETOOTH_SETTINGS) })
        }
        if (!status.locationOn) {
            add("Location is off · Wi-Fi, masts and GPS need it" to { open(context, Settings.ACTION_LOCATION_SOURCE_SETTINGS) })
        }
        if (status.nfcSupported && !status.nfcOn) {
            add("NFC is off · turn it on to inspect tags and cards" to { open(context, Settings.ACTION_NFC_SETTINGS) })
        }
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        items.forEach { (text, action) ->
            Text(
                "▲ $text",
                color = Palette.Network,
                fontFamily = Mono,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = action)
                    .padding(vertical = 4.dp),
            )
        }
        if (status.wifiThrottled && status.locationOn) {
            Text(
                "Wi-Fi refreshes about every 30 s (an Android limit)",
                color = Palette.TextFaint,
                fontFamily = Mono,
                fontSize = 10.sp,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun SignalList(state: RadarUiState, onClick: (Signal) -> Unit, modifier: Modifier = Modifier) {
    if (state.signals.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                if (state.filters.isEmpty()) "All layers are hidden" else "Listening…",
                color = Palette.TextFaint,
                fontFamily = Mono,
                fontSize = 12.sp,
            )
        }
        return
    }
    LazyColumn(modifier.fillMaxWidth()) {
        items(state.signals, key = { it.id }) { signal ->
            SignalRow(signal, state.status.now, onClick = { onClick(signal) })
            HorizontalDivider(color = Palette.Outline.copy(alpha = 0.5f), thickness = 0.5.dp, modifier = Modifier.padding(start = 66.dp))
        }
    }
}

@Composable
private fun SignalRow(s: Signal, now: Long, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .alpha(0.4f + 0.6f * s.freshness(now)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindTag(s.kind, Modifier.width(40.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    s.name,
                    color = Palette.Text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (s.isTracker) {
                    Spacer(Modifier.width(6.dp))
                    Pill("TRACKER", Palette.Alert)
                }
                if (s.isConnected) {
                    Spacer(Modifier.width(6.dp))
                    Pill(if (s.kind == SignalKind.NETWORK) "ROUTER" else "CONNECTED", s.kind.color())
                }
            }
            Text(
                listOfNotNull(s.category, s.vendor).distinct().joinToString(" · "),
                color = Palette.TextDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                s.rssi?.let { "$it dBm" } ?: ago(s.ageMs(now)),
                color = Palette.Text,
                fontFamily = Mono,
                fontSize = 12.sp,
            )
            Text(
                s.distanceM?.let { "~" + Distance.format(it) } ?: s.kind.label.lowercase(),
                color = Palette.TextDim,
                fontFamily = Mono,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun SkyInfo(satellites: List<Satellite>, status: SensorStatus) {
    val used = satellites.count { it.usedInFix }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(
            when {
                !status.locationOn || !status.gpsOn -> "Turn on location to see satellites"
                satellites.isEmpty() -> "Searching the sky… works best outdoors or by a window"
                else -> "${satellites.size} satellites in view · $used used for your position"
            },
            color = Palette.Text,
            fontFamily = Mono,
            fontSize = 12.sp,
        )
        Text(
            if (status.compassSupported) {
                "Real directions. Hold the phone flat; N turns with you."
            } else {
                "No compass on this phone, so the view is fixed with north up."
            },
            color = Palette.TextDim,
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            satellites.groupingBy { it.constellation }.eachCount().entries.sortedByDescending { it.value }.forEach { (c, n) ->
                Pill("${c.label.uppercase()} $n", Palette.Satellite)
            }
        }
    }
}

@Composable
private fun SatelliteList(satellites: List<Satellite>, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxWidth().padding(top = 6.dp)) {
        items(satellites.sortedByDescending { it.cn0 }, key = { it.key }) { sat ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${sat.constellation.letter}${sat.svid}",
                    color = Palette.Satellite,
                    fontFamily = Mono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.width(48.dp),
                )
                Text(
                    sat.constellation.label,
                    color = Palette.Text,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "el ${sat.elevation.toInt()}°  az ${sat.azimuth.toInt()}°",
                    color = Palette.TextDim,
                    fontFamily = Mono,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "${sat.cn0.toInt()} dB-Hz",
                    color = if (sat.usedInFix) Palette.Text else Palette.TextFaint,
                    fontFamily = Mono,
                    fontSize = 11.sp,
                    modifier = Modifier.width(64.dp),
                )
            }
        }
    }
}

private fun open(context: Context, action: String) {
    try {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}

fun openAppSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: Exception) {
    }
}
