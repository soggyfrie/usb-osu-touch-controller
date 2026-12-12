package com.osutouch.usbcontroller

/**
 * Decides which keyboard slot (0 = primary, 1 = secondary) each simultaneous
 * touchscreen pointer controls.
 *
 * Model (mirrors osu!'s OsuTouchInputMapper, see docs/OSU_TOUCH_RESEARCH.md):
 *  - Pointers are identified by Android pointerId, never by position.
 *  - The first finger to touch takes the lowest free slot (0, else 1).
 *  - A finger that goes down while both slots are busy is *tracked but
 *    unassigned*: it produces no key events, and it is NOT promoted later
 *    when a slot frees up while it is still held. (Same rule as osu!:
 *    a TrackedTouch whose Action is null stays null until it lifts.)
 *  - Lifting a finger releases only its own slot. Other held fingers keep theirs.
 *  - A new finger going down after a slot freed takes the lowest free slot.
 *
 * Position is deliberately ignored: everywhere on screen is equivalent.
 *
 * This class has no Android dependencies and is fully unit-tested on the JVM.
 * All methods are synchronized because touch events arrive on the UI thread
 * while lifecycle callbacks (pause / disconnect) may run elsewhere.
 */
class PointerSlotTracker(private val listener: Listener) {

    interface Listener {
        fun onSlotDown(slot: Int, pointerId: Int, timestampNs: Long)
        fun onSlotUp(slot: Int, pointerId: Int, timestampNs: Long)
    }

    companion object {
        const val SLOT_COUNT = 2
        const val NO_SLOT = -1
    }

    /** slot -> pointerId currently owning it, or -1. */
    private val slotOwner = IntArray(SLOT_COUNT) { -1 }

    /** pointerId -> slot for assigned pointers. */
    private val assigned = HashMap<Int, Int>()

    /** Pointers currently down that own no slot (both slots were busy). */
    private val unassigned = HashSet<Int>()

    /**
     * Registers a pointer going down.
     * @return the slot it took (0/1), or [NO_SLOT] if ignored (duplicate or both slots busy).
     */
    @Synchronized
    fun onPointerDown(pointerId: Int, timestampNs: Long): Int {
        if (assigned.containsKey(pointerId) || unassigned.contains(pointerId)) {
            return NO_SLOT // duplicate DOWN for a pointer we already track: ignore.
        }
        val slot = lowestFreeSlot()
        if (slot == NO_SLOT) {
            unassigned.add(pointerId)
            return NO_SLOT
        }
        slotOwner[slot] = pointerId
        assigned[pointerId] = slot
        listener.onSlotDown(slot, pointerId, timestampNs)
        return slot
    }

    /**
     * Registers a pointer going up.
     * @return the slot it freed, or [NO_SLOT] if the pointer owned no slot / was unknown.
     */
    @Synchronized
    fun onPointerUp(pointerId: Int, timestampNs: Long): Int {
        val slot = assigned.remove(pointerId)
        if (slot != null) {
            slotOwner[slot] = -1
            listener.onSlotUp(slot, pointerId, timestampNs)
            return slot
        }
        unassigned.remove(pointerId)
        return NO_SLOT
    }

    /**
     * Releases every held pointer (ACTION_CANCEL, pause, disconnect ...).
     * Firings happen through the listener in slot order (slot 0 first).
     * @return number of slots that were released.
     */
    @Synchronized
    fun onAllPointersUp(timestampNs: Long): Int {
        var released = 0
        for (slot in 0 until SLOT_COUNT) {
            val pointerId = slotOwner[slot]
            if (pointerId != -1) {
                assigned.remove(pointerId)
                slotOwner[slot] = -1
                listener.onSlotUp(slot, pointerId, timestampNs)
                released++
            }
        }
        assigned.clear()
        unassigned.clear()
        return released
    }

    /**
     * Drops all state without firing events. Used when the USB link is gone:
     * the companion releases its keys on EOF, and the phone must not believe
     * a finger is still "holding" a key it can no longer report.
     */
    @Synchronized
    fun clearSilently() {
        slotOwner.fill(-1)
        assigned.clear()
        unassigned.clear()
    }

    @Synchronized
    fun slotForPointer(pointerId: Int): Int = assigned[pointerId] ?: NO_SLOT

    @Synchronized
    fun isSlotPressed(slot: Int): Boolean = slotOwner[slot] != -1

    @Synchronized
    fun pressedSlots(): BooleanArray = BooleanArray(SLOT_COUNT) { slotOwner[it] != -1 }

    @Synchronized
    fun trackedPointerCount(): Int = assigned.size + unassigned.size

    private fun lowestFreeSlot(): Int {
        for (slot in 0 until SLOT_COUNT) {
            if (slotOwner[slot] == -1) return slot
        }
        return NO_SLOT
    }
}
