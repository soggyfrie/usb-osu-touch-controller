package com.osutouch.usbcontroller

import kotlin.math.sqrt

/**
 * Rolling distribution statistics for PING/PONG round-trip samples.
 *
 * Keeps the most recent [maxSamples] samples (ring behaviour: oldest are
 * dropped when full). At the app's 2 samples/second ping rate the default
 * capacity covers 10 minutes. Percentiles use the nearest-rank method.
 *
 * Pure Kotlin, thread-safe, unit-tested on the JVM.
 */
class LatencyStats(private val maxSamples: Int = DEFAULT_MAX_SAMPLES) {

    data class Snapshot(
        val count: Int,
        val minMs: Double,
        val avgMs: Double,
        val p50Ms: Double,
        val p95Ms: Double,
        val maxMs: Double,
        val jitterSdMs: Double,
    ) {
        fun isEmpty(): Boolean = count == 0

        /** One-line summary used by the UI and logcat diagnostics. */
        fun summary(): String {
            if (isEmpty()) return "RTT: no samples yet"
            return "RTT n=$count avg=%.2f p50=%.2f p95=%.2f max=%.2f min=%.2f sd=%.2f ms"
                .format(avgMs, p50Ms, p95Ms, maxMs, minMs, jitterSdMs)
        }

        companion object {
            val EMPTY = Snapshot(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }
    }

    private val samples = ArrayList<Double>()

    @Synchronized
    fun record(rttMs: Double) {
        if (rttMs.isNaN() || rttMs.isInfinite() || rttMs < 0.0) return
        if (samples.size >= maxSamples) samples.removeAt(0)
        samples.add(rttMs)
    }

    @Synchronized
    fun snapshot(): Snapshot {
        if (samples.isEmpty()) return Snapshot.EMPTY
        val sorted = samples.sorted()
        val avg = samples.sum() / samples.size
        val variance = samples.sumOf { (it - avg) * (it - avg) } / samples.size
        return Snapshot(
            count = samples.size,
            minMs = sorted.first(),
            avgMs = avg,
            p50Ms = percentile(sorted, 50.0),
            p95Ms = percentile(sorted, 95.0),
            maxMs = sorted.last(),
            jitterSdMs = sqrt(variance),
        )
    }

    @Synchronized
    fun reset() = samples.clear()

    @Synchronized
    fun count(): Int = samples.size

    private fun percentile(sorted: List<Double>, pct: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val rank = kotlin.math.ceil(pct / 100.0 * sorted.size).toInt()
        val idx = rank.coerceIn(1, sorted.size) - 1
        return sorted[idx]
    }

    companion object {
        const val DEFAULT_MAX_SAMPLES = 1200 // 10 min at 2 samples/second
    }
}
