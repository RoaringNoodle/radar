package com.roaringnoodle.radar.scan

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The mobile mast you're connected to, plus the neighbouring ones your phone can hear. */
class CellScanner(context: Context, private val hub: SignalHub, private val scope: CoroutineScope) {

    private val appContext = context.applicationContext
    private val telephony = appContext.getSystemService(TelephonyManager::class.java)
    private var job: Job? = null

    val isSupported: Boolean get() = telephony != null

    fun start() {
        if (job != null || telephony == null) return
        job = scope.launch {
            while (isActive) {
                poll()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    @SuppressLint("MissingPermission")
    private fun poll() {
        val tm = telephony ?: return
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                tm.requestCellInfoUpdate(
                    ContextCompat.getMainExecutor(appContext),
                    object : TelephonyManager.CellInfoCallback() {
                        override fun onCellInfo(cellInfo: MutableList<CellInfo>) = publish(cellInfo)
                    },
                )
            } else {
                publish(tm.allCellInfo ?: emptyList())
            }
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        }
    }

    private fun publish(cells: List<CellInfo>) {
        val now = System.currentTimeMillis()
        hub.upsertAll(cells.mapNotNull { toSignal(it, now) })
    }

    private fun toSignal(info: CellInfo, now: Long): Signal? {
        val serving = info.isRegistered
        if (Build.VERSION.SDK_INT >= 29 && info is CellInfoNr) return nr(info, serving, now)
        return when (info) {
            is CellInfoLte -> lte(info, serving, now)
            is CellInfoGsm -> gsm(info, serving, now)
            is CellInfoWcdma -> wcdma(info, serving, now)
            else -> null
        }
    }

    private fun lte(info: CellInfoLte, serving: Boolean, now: Long): Signal {
        val id = info.cellIdentity
        val ss = info.cellSignalStrength
        val ci = id.ci.valid()
        val pci = id.pci.valid()
        val earfcn = id.earfcn.valid()
        val ta = ss.timingAdvance.valid()
        val key = ci?.toString() ?: "p$pci-$earfcn"
        return build(
            id = "cell:lte:$key",
            name = "4G LTE" + (pci?.let { " · PCI $it" } ?: ""),
            serving = serving,
            operator = operatorOf(info),
            rssi = ss.dbm.valid(),
            // Each LTE timing-advance step is ~78 m of distance to the mast.
            distance = ta?.let { it * 78.12 },
            now = now,
            details = listOfNotNull(
                ci?.let { "Cell ID" to it.toString() },
                pci?.let { "Physical cell ID" to it.toString() },
                id.tac.valid()?.let { "Tracking area" to it.toString() },
                earfcn?.let { "EARFCN" to it.toString() },
                ss.rsrp.valid()?.let { "RSRP" to "$it dBm" },
                ss.rsrq.valid()?.let { "RSRQ" to "$it dB" },
                ta?.let { "Timing advance" to it.toString() },
            ) + plmn(info),
        )
    }

    @RequiresApi(29)
    private fun nr(info: CellInfoNr, serving: Boolean, now: Long): Signal {
        val id = info.cellIdentity as CellIdentityNr
        val ss = info.cellSignalStrength as CellSignalStrengthNr
        val nci = id.nci.takeIf { it != Long.MAX_VALUE }
        val pci = id.pci.valid()
        val arfcn = id.nrarfcn.valid()
        val key = nci?.toString() ?: "p$pci-$arfcn"
        return build(
            id = "cell:nr:$key",
            name = "5G NR" + (pci?.let { " · PCI $it" } ?: ""),
            serving = serving,
            operator = id.operatorAlphaLong?.toString(),
            rssi = ss.dbm.valid(),
            distance = null,
            now = now,
            details = listOfNotNull(
                nci?.let { "Cell ID" to it.toString() },
                pci?.let { "Physical cell ID" to it.toString() },
                id.tac.valid()?.let { "Tracking area" to it.toString() },
                arfcn?.let { "NR-ARFCN" to it.toString() },
                ss.ssRsrp.valid()?.let { "SS-RSRP" to "$it dBm" },
                ss.ssSinr.valid()?.let { "SS-SINR" to "$it dB" },
                id.mccString?.let { mcc -> id.mncString?.let { mnc -> "Network code" to "$mcc-$mnc" } },
            ),
        )
    }

    private fun gsm(info: CellInfoGsm, serving: Boolean, now: Long): Signal {
        val id = info.cellIdentity
        val ss = info.cellSignalStrength
        val cid = id.cid.valid()
        val ta = ss.timingAdvance.valid()
        return build(
            id = "cell:gsm:${cid ?: "a${id.arfcn}-${id.bsic}"}",
            name = "2G GSM" + (cid?.let { " · $it" } ?: ""),
            serving = serving,
            operator = operatorOf(info),
            rssi = ss.dbm.valid(),
            // Each GSM timing-advance step is ~550 m.
            distance = ta?.let { it * 550.0 },
            now = now,
            details = listOfNotNull(
                cid?.let { "Cell ID" to it.toString() },
                id.lac.valid()?.let { "Location area" to it.toString() },
                id.arfcn.valid()?.let { "ARFCN" to it.toString() },
                ta?.let { "Timing advance" to it.toString() },
            ) + plmn(info),
        )
    }

    private fun wcdma(info: CellInfoWcdma, serving: Boolean, now: Long): Signal {
        val id = info.cellIdentity
        val ss = info.cellSignalStrength
        val cid = id.cid.valid()
        return build(
            id = "cell:wcdma:${cid ?: "p${id.psc}-${id.uarfcn}"}",
            name = "3G UMTS" + (cid?.let { " · $it" } ?: ""),
            serving = serving,
            operator = operatorOf(info),
            rssi = ss.dbm.valid(),
            distance = null,
            now = now,
            details = listOfNotNull(
                cid?.let { "Cell ID" to it.toString() },
                id.lac.valid()?.let { "Location area" to it.toString() },
                id.psc.valid()?.let { "Scrambling code" to it.toString() },
                id.uarfcn.valid()?.let { "UARFCN" to it.toString() },
            ) + plmn(info),
        )
    }

    private fun build(
        id: String,
        name: String,
        serving: Boolean,
        operator: String?,
        rssi: Int?,
        distance: Double?,
        now: Long,
        details: List<Pair<String, String>>,
    ) = Signal(
        id = id,
        kind = SignalKind.CELL,
        name = name,
        category = if (serving) "Serving mast" else "Neighbouring mast",
        vendor = operator?.takeIf { it.isNotBlank() },
        rssi = rssi,
        distanceM = distance,
        lastSeen = now,
        isConnected = serving,
        details = buildList {
            if (serving) add("Status" to "Your phone is connected to this mast")
            addAll(details)
        },
    )

    private fun operatorOf(info: CellInfo): String? {
        if (Build.VERSION.SDK_INT < 28) return null
        return when (info) {
            is CellInfoLte -> info.cellIdentity.operatorAlphaLong?.toString()
            is CellInfoGsm -> info.cellIdentity.operatorAlphaLong?.toString()
            is CellInfoWcdma -> info.cellIdentity.operatorAlphaLong?.toString()
            else -> null
        }
    }

    private fun plmn(info: CellInfo): List<Pair<String, String>> {
        if (Build.VERSION.SDK_INT < 28) return emptyList()
        val (mcc, mnc) = when (info) {
            is CellInfoLte -> info.cellIdentity.mccString to info.cellIdentity.mncString
            is CellInfoGsm -> info.cellIdentity.mccString to info.cellIdentity.mncString
            is CellInfoWcdma -> info.cellIdentity.mccString to info.cellIdentity.mncString
            else -> null to null
        }
        return if (mcc != null && mnc != null) listOf("Network code" to "$mcc-$mnc") else emptyList()
    }

    /** Android uses Int.MAX_VALUE (and sometimes Int.MIN_VALUE) for "not available". */
    private fun Int.valid(): Int? = takeIf { it != Int.MAX_VALUE && it != Int.MIN_VALUE }

    companion object {
        private const val POLL_INTERVAL_MS = 8_000L
    }
}
