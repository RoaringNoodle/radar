package com.roaringnoodle.radar

import android.app.Application
import android.location.LocationManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.roaringnoodle.radar.model.Satellite
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind
import com.roaringnoodle.radar.scan.BleScanner
import com.roaringnoodle.radar.scan.CellScanner
import com.roaringnoodle.radar.scan.Compass
import com.roaringnoodle.radar.scan.GnssScanner
import com.roaringnoodle.radar.scan.NetworkScanner
import com.roaringnoodle.radar.scan.NfcInspector
import com.roaringnoodle.radar.scan.SignalHub
import com.roaringnoodle.radar.scan.WifiScanner
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SensorStatus(
    val now: Long = System.currentTimeMillis(),
    val bluetoothSupported: Boolean = true,
    val bluetoothOn: Boolean = false,
    val bluetoothScanning: Boolean = false,
    val locationOn: Boolean = false,
    val gpsOn: Boolean = false,
    val onWifi: Boolean = false,
    val wifiThrottled: Boolean = false,
    val nfcSupported: Boolean = false,
    val nfcOn: Boolean = false,
    val compassSupported: Boolean = false,
)

data class RadarUiState(
    /** Signals that pass the filters, trackers first, then nearest first. */
    val signals: List<Signal> = emptyList(),
    val counts: Map<SignalKind, Int> = emptyMap(),
    val trackers: Int = 0,
    val filters: Set<SignalKind> = SignalKind.entries.toSet(),
    val selected: Signal? = null,
    val hunting: Signal? = null,
    val status: SensorStatus = SensorStatus(),
)

class RadarViewModel(app: Application) : AndroidViewModel(app) {

    private val hub = SignalHub()
    private val ble = BleScanner(app, hub)
    private val wifi = WifiScanner(app, hub, viewModelScope)
    private val network = NetworkScanner(app, hub, viewModelScope)
    private val cell = CellScanner(app, hub, viewModelScope)
    private val gnss = GnssScanner(app, hub)
    private val compass = Compass(app)
    private val locationManager = app.getSystemService(LocationManager::class.java)

    val satellites: StateFlow<List<Satellite>> = hub.satellites
    val heading: StateFlow<Float> = compass.heading

    private val filters = MutableStateFlow(SignalKind.entries.toSet())
    private val selectedId = MutableStateFlow<String?>(null)
    private val huntingId = MutableStateFlow<String?>(null)
    private val status = MutableStateFlow(SensorStatus())

    @Volatile private var foreground = false

    @OptIn(FlowPreview::class)
    val state: StateFlow<RadarUiState> = combine(
        hub.signals.sample(UI_SAMPLE_MS),
        filters,
        selectedId,
        huntingId,
        status,
    ) { all, kinds, selected, hunting, sensors ->
        val visible = all.values
            .filter { it.kind in kinds }
            .sortedWith(
                compareByDescending<Signal> { it.isTracker }
                    .thenBy { it.distanceM ?: Double.MAX_VALUE }
                    .thenByDescending { it.rssi ?: Int.MIN_VALUE },
            )
        RadarUiState(
            signals = visible,
            counts = all.values.groupingBy { it.kind }.eachCount(),
            trackers = all.values.count { it.isTracker },
            filters = kinds,
            selected = selected?.let { all[it] },
            hunting = hunting?.let { all[it] },
            status = sensors,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RadarUiState())

    init {
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                hub.prune(System.currentTimeMillis())
                if (foreground) {
                    maintainScanners()
                    updateStatus()
                }
            }
        }
    }

    /** Called from the activity's onStart / onStop: scanning only runs while Radar is on screen. */
    fun setForeground(isForeground: Boolean) {
        foreground = isForeground
        if (isForeground) refresh() else stopAll()
    }

    /** Re-checks permissions and radios now (e.g. right after a permission prompt). */
    fun refresh() {
        if (!foreground) return
        maintainScanners()
        updateStatus()
    }

    private fun maintainScanners() {
        val ctx = getApplication<Application>()
        if (Permissions.canScanBluetooth(ctx)) ble.maintain()
        if (Permissions.hasLocation(ctx)) {
            wifi.start()
            cell.start()
            gnss.maintain()
        }
        network.start()
        compass.start()
    }

    private fun stopAll() {
        ble.stop()
        wifi.stop()
        network.stop()
        cell.stop()
        gnss.stop()
        compass.stop()
    }

    private fun updateStatus() {
        val ctx = getApplication<Application>()
        val nfc = try {
            NfcAdapter.getDefaultAdapter(ctx)
        } catch (e: Exception) {
            null
        }
        status.value = SensorStatus(
            now = System.currentTimeMillis(),
            bluetoothSupported = ble.isSupported,
            bluetoothOn = ble.isEnabled(),
            bluetoothScanning = ble.isScanning,
            locationOn = locationManager?.let { LocationManagerCompat.isLocationEnabled(it) } == true,
            gpsOn = gnss.providerEnabled(),
            onWifi = network.onWifi(),
            wifiThrottled = wifi.throttled,
            nfcSupported = nfc != null,
            nfcOn = nfc?.isEnabled == true,
            compassSupported = compass.isSupported,
        )
    }

    fun toggleFilter(kind: SignalKind) {
        filters.update { if (kind in it) it - kind else it + kind }
    }

    fun select(id: String?) {
        selectedId.value = id
    }

    fun hunt(id: String) {
        selectedId.value = null
        huntingId.value = id
    }

    fun stopHunt() {
        huntingId.value = null
    }

    /** Called on a binder thread when a tag touches the phone. */
    fun onNfcTag(tag: Tag) {
        val signal = NfcInspector.inspect(tag, System.currentTimeMillis())
        hub.upsert(signal)
        selectedId.value = signal.id
    }

    override fun onCleared() {
        stopAll()
        super.onCleared()
    }

    companion object {
        private const val UI_SAMPLE_MS = 350L
    }
}
