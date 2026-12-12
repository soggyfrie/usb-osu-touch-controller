package com.osutouch.usbcontroller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LatencyStatsTest {

    @Test
    fun emptySnapshot() {
        val s = LatencyStats().snapshot()
        assertEquals(0, s.count)
        assertTrue(s.isEmpty())
        assertEquals("RTT: no samples yet", s.summary())
    }

    @Test
    fun singleSample() {
        val stats = LatencyStats()
        stats.record(3.5)
        val s = stats.snapshot()
        assertEquals(1, s.count)
        assertEquals(3.5, s.minMs, 1e-9)
        assertEquals(3.5, s.avgMs, 1e-9)
        assertEquals(3.5, s.p50Ms, 1e-9)
        assertEquals(3.5, s.p95Ms, 1e-9)
        assertEquals(3.5, s.maxMs, 1e-9)
        assertEquals(0.0, s.jitterSdMs, 1e-9)
    }

    @Test
    fun knownDistributionPercentiles() {
        val stats = LatencyStats()
        // 1..20 ms in 1ms steps: p50 nearest-rank = ceil(.5*20)=10th = 10.0, p95 = 19th = 19.0
        for (i in 1..20) stats.record(i.toDouble())
        val s = stats.snapshot()
        assertEquals(20, s.count)
        assertEquals(1.0, s.minMs, 1e-9)
        assertEquals(20.0, s.maxMs, 1e-9)
        assertEquals(10.5, s.avgMs, 1e-9)
        assertEquals(10.0, s.p50Ms, 1e-9)
        assertEquals(19.0, s.p95Ms, 1e-9)
        // population sd of 1..20 = sqrt((20^2-1)/12) = sqrt(33.25) ≈ 5.766
        assertEquals(5.766, s.jitterSdMs, 0.01)
    }

    @Test
    fun invalidSamplesIgnored() {
        val stats = LatencyStats()
        stats.record(-1.0)
        stats.record(Double.NaN)
        stats.record(Double.POSITIVE_INFINITY)
        assertEquals(0, stats.count())
    }

    @Test
    fun ringCapacityDropsOldest() {
        val stats = LatencyStats(maxSamples = 5)
        for (i in 1..8) stats.record(i.toDouble()) // keeps 4..8
        val s = stats.snapshot()
        assertEquals(5, s.count)
        assertEquals(4.0, s.minMs, 1e-9)
        assertEquals(8.0, s.maxMs, 1e-9)
    }

    @Test
    fun resetClears() {
        val stats = LatencyStats()
        stats.record(2.0); stats.record(4.0)
        stats.reset()
        assertTrue(stats.snapshot().isEmpty())
        stats.record(9.0)
        assertEquals(9.0, stats.snapshot().avgMs, 1e-9)
    }
}
