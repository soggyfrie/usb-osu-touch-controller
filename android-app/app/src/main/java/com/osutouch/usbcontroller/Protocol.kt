package com.osutouch.usbcontroller

/**
 * Wire protocol shared with the Windows companion. See docs/PROTOCOL.md.
 *
 * Every frame is exactly [FRAME_SIZE] bytes, little-endian:
 *   offset 0: u8  magic (0x4F, 'O')
 *   offset 1: u8  type  (see TYPE_* constants)
 *   offset 2: u8  pointerId  (Android pointer id for DOWN/UP, see per-type notes)
 *   offset 3: u8  slot       (0 = primary, 1 = secondary, 255 = n/a)
 *   offset 4: u32 sequence number (per-connection, increments per frame sent)
 *   offset 8: i64 timestamp, System.nanoTime() of the sender
 *
 * Per-type meaning of bytes 2/3:
 *   DOWN / UP      pointerId = Android pointer id, slot = 0/1
 *   HELLO          pointerId = primary Windows VK code, slot = secondary VK code,
 *                  sequence = protocol version
 *   PING           pointerId = 255, slot = 255 (PONG echoes seq + timestamp verbatim)
 *   PONG           pointerId = 255, slot = 255
 *   RELEASE_ALL    pointerId = 255, slot = 255
 *   BYE            pointerId = 255, slot = 255
 *
 * This class is pure Kotlin (no Android imports) so it is unit-testable on the JVM.
 */
object Protocol {
    const val MAGIC: Byte = 0x4F
    const val FRAME_SIZE = 16
    const val PORT = 27183
    const val VERSION = 1

    const val TYPE_DOWN: Byte = 1
    const val TYPE_UP: Byte = 2
    const val TYPE_HELLO: Byte = 3
    const val TYPE_PING: Byte = 4
    const val TYPE_PONG: Byte = 5
    const val TYPE_RELEASE_ALL: Byte = 6
    const val TYPE_BYE: Byte = 7

    const val SLOT_NONE = 255
    const val POINTER_NONE = 255

    data class Frame(
        val type: Byte,
        val pointerId: Int,
        val slot: Int,
        val seq: Int,
        val timestampNs: Long,
    )

    fun encode(
        type: Byte,
        pointerId: Int,
        slot: Int,
        seq: Int,
        timestampNs: Long,
        out: ByteArray,
        offset: Int = 0,
    ) {
        require(out.size - offset >= FRAME_SIZE) { "output buffer too small" }
        out[offset] = MAGIC
        out[offset + 1] = type
        out[offset + 2] = pointerId.toByte()
        out[offset + 3] = slot.toByte()
        out[offset + 4] = seq.toByte()
        out[offset + 5] = (seq ushr 8).toByte()
        out[offset + 6] = (seq ushr 16).toByte()
        out[offset + 7] = (seq ushr 24).toByte()
        var v = timestampNs
        for (i in 0 until 8) {
            out[offset + 8 + i] = v.toByte()
            v = v shr 8
        }
    }

    fun encode(type: Byte, pointerId: Int, slot: Int, seq: Int, timestampNs: Long): ByteArray {
        val out = ByteArray(FRAME_SIZE)
        encode(type, pointerId, slot, seq, timestampNs, out, 0)
        return out
    }

    /** Returns null if [data] at [offset] does not start with the magic byte. */
    fun decode(data: ByteArray, offset: Int = 0): Frame? {
        if (data.size - offset < FRAME_SIZE) return null
        if (data[offset] != MAGIC) return null
        val seq = (data[offset + 4].toInt() and 0xFF) or
            ((data[offset + 5].toInt() and 0xFF) shl 8) or
            ((data[offset + 6].toInt() and 0xFF) shl 16) or
            ((data[offset + 7].toInt() and 0xFF) shl 24)
        var ts = 0L
        for (i in 7 downTo 0) {
            ts = (ts shl 8) or (data[offset + 8 + i].toLong() and 0xFF)
        }
        return Frame(
            type = data[offset + 1],
            pointerId = data[offset + 2].toInt() and 0xFF,
            slot = data[offset + 3].toInt() and 0xFF,
            seq = seq,
            timestampNs = ts,
        )
    }
}
