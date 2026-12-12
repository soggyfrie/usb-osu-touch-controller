package com.osutouch.usbcontroller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PointerSlotTrackerTest {

    private data class Ev(val slot: Int, val pointerId: Int)

    private class Recorder : PointerSlotTracker.Listener {
        val downs = mutableListOf<Ev>()
        val ups = mutableListOf<Ev>()
        override fun onSlotDown(slot: Int, pointerId: Int, timestampNs: Long) {
            downs.add(Ev(slot, pointerId))
        }

        override fun onSlotUp(slot: Int, pointerId: Int, timestampNs: Long) {
            ups.add(Ev(slot, pointerId))
        }
    }

    private fun newTracker(rec: Recorder) = PointerSlotTracker(rec)

    @Test
    fun firstFingerGetsSlot0_secondGetsSlot1() {
        val rec = Recorder(); val t = newTracker(rec)
        assertEquals(0, t.onPointerDown(7, 100))
        assertEquals(1, t.onPointerDown(3, 200))
        assertEquals(listOf(Ev(0, 7), Ev(1, 3)), rec.downs)
        assertTrue(t.isSlotPressed(0)); assertTrue(t.isSlotPressed(1))
    }

    @Test
    fun releasingFirstKeepsSecondPressed_specExample() {
        val rec = Recorder(); val t = newTracker(rec)
        t.onPointerDown(10, 0); t.onPointerDown(11, 1)
        assertEquals(0, t.onPointerUp(10, 2))
        // Second finger still owns slot 1, no spurious up/down for it.
        assertFalse(t.isSlotPressed(0)); assertTrue(t.isSlotPressed(1))
        assertEquals(listOf(Ev(0, 10)), rec.ups)
        assertEquals(1, t.onPointerUp(11, 3))
        assertEquals(listOf(Ev(0, 10), Ev(1, 11)), rec.ups)
    }

    @Test
    fun rapidAlternatingTapsSameFinger() {
        val rec = Recorder(); val t = newTracker(rec)
        repeat(50) { i ->
            assertEquals(0, t.onPointerDown(4, i * 2L))
            assertEquals(0, t.onPointerUp(4, i * 2L + 1))
        }
        assertEquals(50, rec.downs.size); assertEquals(50, rec.ups.size)
        assertEquals(0, t.trackedPointerCount())
    }

    @Test
    fun rapidAlternatingBetweenTwoFingers() {
        val rec = Recorder(); val t = newTracker(rec)
        // Classic osu! alternating stream: down A, up A, down B, up B, ...
        for (i in 0 until 25) {
            t.onPointerDown(1, i * 4L); t.onPointerUp(1, i * 4L + 1)
            t.onPointerDown(2, i * 4L + 2); t.onPointerUp(2, i * 4L + 3)
        }
        assertEquals(50, rec.downs.size); assertEquals(50, rec.ups.size)
        assertTrue(rec.downs.all { it.slot == 0 })
    }

    @Test
    fun thirdFingerIsIgnoredAndNotPromoted() {
        val rec = Recorder(); val t = newTracker(rec)
        t.onPointerDown(1, 0); t.onPointerDown(2, 1)
        assertEquals(PointerSlotTracker.NO_SLOT, t.onPointerDown(3, 2))
        // Freeing slot 0 must NOT promote finger 3 (still held).
        t.onPointerUp(1, 3)
        assertFalse(t.isSlotPressed(0))
        assertEquals(PointerSlotTracker.NO_SLOT, t.onPointerUp(3, 4)) // silent
        assertEquals(2, rec.downs.size); assertEquals(1, rec.ups.size)
        // A fresh fourth finger now takes the freed slot 0.
        assertEquals(0, t.onPointerDown(4, 5))
    }

    @Test
    fun newFingerAfterReleaseTakesLowestFreeSlot() {
        val rec = Recorder(); val t = newTracker(rec)
        t.onPointerDown(1, 0); t.onPointerDown(2, 1); t.onPointerUp(2, 2)
        assertEquals(1, t.onPointerDown(9, 3)) // slot 1 is the lowest free
        assertEquals(Ev(1, 9), rec.downs.last())
    }

    @Test
    fun duplicateDownAndUnknownUpAreIgnored() {
        val rec = Recorder(); val t = newTracker(rec)
        assertEquals(0, t.onPointerDown(5, 0))
        assertEquals(PointerSlotTracker.NO_SLOT, t.onPointerDown(5, 1))
        assertEquals(PointerSlotTracker.NO_SLOT, t.onPointerUp(99, 2))
        assertEquals(1, rec.downs.size); assertEquals(0, rec.ups.size)
        assertTrue(t.isSlotPressed(0))
    }

    @Test
    fun allUpReleasesBothSlotsInOrderAndClearsUnassigned() {
        val rec = Recorder(); val t = newTracker(rec)
        t.onPointerDown(1, 0); t.onPointerDown(2, 1); t.onPointerDown(3, 2) // 3 unassigned
        assertEquals(2, t.onAllPointersUp(9))
        assertEquals(listOf(Ev(0, 1), Ev(1, 2)), rec.ups)
        assertEquals(0, t.trackedPointerCount())
        // Previously unassigned finger lifting now is a no-op.
        assertEquals(PointerSlotTracker.NO_SLOT, t.onPointerUp(3, 10))
    }

    @Test
    fun pointerIdReuseAfterUpWorks() {
        val rec = Recorder(); val t = newTracker(rec)
        t.onPointerDown(8, 0); t.onPointerUp(8, 1)
        // Android may hand the same id to a later touch or a different finger.
        assertEquals(0, t.onPointerDown(8, 2))
        assertEquals(1, t.onPointerDown(9, 3))
        t.onPointerUp(9, 4)
        assertEquals(1, t.onPointerDown(9, 5))
    }

    @Test
    fun clearSilentlyFiresNothing() {
        val rec = Recorder(); val t = newTracker(rec)
        t.onPointerDown(1, 0); t.onPointerDown(2, 1)
        t.clearSilently()
        assertEquals(0, rec.ups.size)
        assertFalse(t.isSlotPressed(0)); assertFalse(t.isSlotPressed(1))
        assertEquals(0, t.onPointerDown(6, 2)) // usable again immediately
    }

    @Test
    fun slotForPointerTracksOwners() {
        val rec = Recorder(); val t = newTracker(rec)
        t.onPointerDown(42, 0); t.onPointerDown(43, 1); t.onPointerDown(44, 2)
        assertEquals(0, t.slotForPointer(42))
        assertEquals(1, t.slotForPointer(43))
        assertEquals(PointerSlotTracker.NO_SLOT, t.slotForPointer(44)) // unassigned
        assertEquals(PointerSlotTracker.NO_SLOT, t.slotForPointer(12345))
    }
}
