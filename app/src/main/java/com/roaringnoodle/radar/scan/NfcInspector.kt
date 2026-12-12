package com.roaringnoodle.radar.scan

import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.MifareUltralight
import android.nfc.tech.NfcA
import android.nfc.tech.Ndef
import com.roaringnoodle.radar.model.Signal
import com.roaringnoodle.radar.model.SignalKind

/**
 * Describes an NFC tag or card that touched the phone. Reads only the public tag info and any
 * NDEF message the tag offers freely; it never talks to bank cards or reads their contents.
 */
object NfcInspector {

    fun inspect(tag: Tag, now: Long): Signal {
        val uid = tag.id?.joinToString(":") { String.format("%02X", it) }?.ifBlank { null } ?: "unknown"
        val techs = tag.techList.map { it.substringAfterLast('.') }
        var name = "NFC tag"
        var category = "NFC tag"
        val details = mutableListOf("UID" to uid, "Technologies" to techs.joinToString(", "))

        NfcA.get(tag)?.let { a ->
            details += "ATQA" to a.atqa.joinToString("") { String.format("%02X", it) }
            details += "SAK" to String.format("0x%02X", a.sak.toInt())
        }
        if ("MifareClassic" in techs) {
            name = "MIFARE Classic card"
            category = "Access / transit card"
        }
        MifareUltralight.get(tag)?.let { u ->
            name = if (u.type == MifareUltralight.TYPE_ULTRALIGHT_C) "MIFARE Ultralight C" else "NTAG / Ultralight tag"
            category = "Sticker or key-fob tag"
        }
        if ("NfcF" in techs) name = "FeliCa card"
        if ("NfcV" in techs) name = "NFC-V (ISO 15693) tag"
        if ("IsoDep" in techs) {
            name = "Contactless smart card"
            category = "Smart card"
            details += "Note" to "ISO 14443-4 card or phone: bank card, transit card, ID or a phone wallet. " +
                "Radar doesn't read its contents."
        }

        Ndef.get(tag)?.let { ndef ->
            details += "NDEF type" to ndef.type
            details += "Capacity" to "${ndef.maxSize} bytes"
            details += "Writable" to if (ndef.isWritable) "Yes" else "No"
            ndef.cachedNdefMessage?.records?.forEachIndexed { i, record ->
                describe(record)?.let { details += "Record ${i + 1}" to it }
            }
        }

        return Signal(
            id = "nfc:$uid",
            kind = SignalKind.NFC,
            name = name,
            category = category,
            distanceM = 0.03,
            firstSeen = now,
            lastSeen = now,
            details = details,
        )
    }

    private fun describe(record: NdefRecord): String? {
        record.toUri()?.let { return "Link: $it" }
        if (record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_TEXT)) {
            val p = record.payload ?: return null
            if (p.isEmpty()) return null
            val langLen = p[0].toInt() and 0x3F
            val utf16 = (p[0].toInt() and 0x80) != 0
            if (1 + langLen > p.size) return null
            val text = String(p, 1 + langLen, p.size - 1 - langLen, if (utf16) Charsets.UTF_16 else Charsets.UTF_8)
            return "Text: $text"
        }
        if (record.tnf == NdefRecord.TNF_MIME_MEDIA) return "Data: " + String(record.type, Charsets.US_ASCII)
        return null
    }
}
