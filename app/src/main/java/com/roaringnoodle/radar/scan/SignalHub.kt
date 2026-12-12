package com.roaringnoodle.radar.scan

import com.roaringnoodle.radar.model.Satellite
import com.roaringnoodle.radar.model.Signal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** One place every scanner reports to. Thread-safe: scanners call it from any thread. */
class SignalHub {

    private val _signals = MutableStateFlow<Map<String, Signal>>(emptyMap())
    val signals: StateFlow<Map<String, Signal>> = _signals.asStateFlow()

    private val _satellites = MutableStateFlow<List<Satellite>>(emptyList())
    val satellites: StateFlow<List<Satellite>> = _satellites.asStateFlow()

    fun upsert(signal: Signal) = upsertAll(listOf(signal))

    fun upsertAll(batch: List<Signal>) {
        if (batch.isEmpty()) return
        _signals.update { current ->
            val next = current.toMutableMap()
            for (incoming in batch) {
                next[incoming.id] = merge(next[incoming.id], incoming)
            }
            next
        }
    }

    private fun merge(prev: Signal?, incoming: Signal): Signal {
        if (prev == null) {
            return incoming.copy(
                firstSeen = if (incoming.firstSeen > 0) incoming.firstSeen else incoming.lastSeen,
                history = listOfNotNull(incoming.rssi),
            )
        }
        // An older (cached) reading never replaces a newer one.
        if (incoming.lastSeen < prev.lastSeen) return prev
        val isNewReading = incoming.lastSeen > prev.lastSeen
        val history = if (isNewReading && incoming.rssi != null) {
            (prev.history + incoming.rssi).takeLast(HISTORY_SIZE)
        } else {
            prev.history
        }
        return incoming.copy(firstSeen = prev.firstSeen, history = history)
    }

    fun remove(id: String) {
        _signals.update { it - id }
    }

    /** Drops signals that haven't been heard from for a while. */
    fun prune(now: Long) {
        _signals.update { current ->
            if (current.values.none { now - it.lastSeen > it.kind.forgetAfterMs }) {
                current
            } else {
                current.filterValues { now - it.lastSeen <= it.kind.forgetAfterMs }
            }
        }
    }

    fun setSatellites(list: List<Satellite>) {
        _satellites.value = list
    }

    companion object {
        const val HISTORY_SIZE = 40
    }
}
