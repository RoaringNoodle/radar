package com.roaringnoodle.radar

import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.roaringnoodle.radar.ui.RadarApp
import com.roaringnoodle.radar.ui.theme.RadarTheme

class MainActivity : ComponentActivity() {

    private val vm: RadarViewModel by viewModels()
    private var nfc: NfcAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfc = try {
            NfcAdapter.getDefaultAdapter(this)
        } catch (e: Exception) {
            null
        }
        setContent {
            RadarTheme {
                RadarApp(vm)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.setForeground(true)
    }

    override fun onStop() {
        vm.setForeground(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val adapter = nfc ?: return
        if (!adapter.isEnabled) return
        // Reader mode: while Radar is open, any tag or card that touches the phone comes here.
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V
        try {
            adapter.enableReaderMode(this, { tag -> vm.onNfcTag(tag) }, flags, null)
        } catch (_: Exception) {
        }
    }

    override fun onPause() {
        try {
            nfc?.disableReaderMode(this)
        } catch (_: Exception) {
        }
        super.onPause()
    }
}
