package com.osutouch.usbcontroller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProtocolTest {

    @Test
    fun roundTripDownFrame() {
        val bytes = Protocol.encode(Protocol.TYPE_DOWN, 7, 1, 123456, 9876543210L)
        assertEquals(16, bytes.size)
        assertEquals(Protocol.MAGIC, bytes[0])
        val f = Protocol.decode(bytes)!!
        assertEquals(Protocol.TYPE_DOWN, f.type)
        assertEquals(7, f.pointerId)
        assertEquals(1, f.slot)
        assertEquals(123456, f.seq)
        assertEquals(9876543210L, f.timestampNs)
    }

    @Test
    fun littleEndianLayoutIsStable() {
        // seq 0x01020304 and ts 0x0102030405060708 must appear little-endian.
        val bytes = Protocol.encode(Protocol.TYPE_PING, 255, 255, 0x01020304, 0x0102030405060708L)
        assertEquals(0x04.toByte(), bytes[4])
        assertEquals(0x03.toByte(), bytes[5])
        assertEquals(0x02.toByte(), bytes[6])
        assertEquals(0x01.toByte(), bytes[7])
        assertEquals(0x08.toByte(), bytes[8])
        assertEquals(0x07.toByte(), bytes[9])
        assertEquals(0x01.toByte(), bytes[15])
        val f = Protocol.decode(bytes)!!
        assertEquals(0x01020304, f.seq)
        assertEquals(0x0102030405060708L, f.timestampNs)
    }

    @Test
    fun helloCarriesVkCodesInPointerAndSlotBytes() {
        val bytes = Protocol.encode(Protocol.TYPE_HELLO, KeyCatalog.VK_D, KeyCatalog.VK_F, Protocol.VERSION, 42L)
        val f = Protocol.decode(bytes)!!
        assertEquals(Protocol.TYPE_HELLO, f.type)
        assertEquals(KeyCatalog.VK_D, f.pointerId)
        assertEquals(KeyCatalog.VK_F, f.slot)
        assertEquals(Protocol.VERSION, f.seq)
    }

    @Test
    fun decodeRejectsBadMagicAndShortBuffers() {
        val bytes = Protocol.encode(Protocol.TYPE_UP, 1, 0, 5, 5L)
        bytes[0] = 0
        assertNull(Protocol.decode(bytes))
        assertNull(Protocol.decode(ByteArray(8)))
    }

    @Test
    fun negativeNanoTimeRoundTrips() {
        // System.nanoTime() may be negative on some devices; encoding must cope.
        val bytes = Protocol.encode(Protocol.TYPE_PONG, 255, 255, 77, -12345L)
        assertEquals(-12345L, Protocol.decode(bytes)!!.timestampNs)
    }
}
