package com.osutouch.usbcontroller

import java.io.IOException
import android.util.Log
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persistent TCP connection to the Windows companion, reached over USB via
 * `adb reverse tcp:27183 tcp:27183` (the phone dials its own loopback port;
 * adb forwards the bytes through the USB cable to the companion's listener).
 *
 * Threading: touch callbacks only enqueue a pre-encoded-free (type, ids, ts)
 * event into a bounded queue; a dedicated writer thread owns the socket so a
 * stalled companion can never block touch dispatch on the UI thread. The same
 * writer thread emits PINGs when idle and the reader thread turns PONGs into
 * round-trip measurements.
 *
 * Reconnect: on any failure the client retries every [RETRY_DELAY_MS] ms,
 * clears stale queued events, and re-sends RELEASE_ALL + HELLO so the
 * companion starts from "no keys held, bindings = X/Y".
 */
class AdbConnectionClient(private val listener: Listener) {

    interface Listener {
        fun onConnectionChanged(connected: Boolean)
        fun onLatencyUpdated(rttMs: Double)
    }

    private data class OutEvent(val type: Byte, val pointerId: Int, val slot: Int, val timestampNs: Long)

    @Volatile private var running = false
    @Volatile private var connected = false
    @Volatile private var primaryVk = KeyCatalog.VK_D
    @Volatile private var secondaryVk = KeyCatalog.VK_F

    private val queue = LinkedBlockingQueue<OutEvent>(QUEUE_CAPACITY)
    private val seq = AtomicInteger(1)

    /** Rolling PING/PONG round-trip distribution (see LatencyStats). */
    val latencyStats = LatencyStats()

    private var socket: Socket? = null
    private var connectionThread: Thread? = null
    private var writerThread: Thread? = null
    private var readerThread: Thread? = null

    fun start() {
        if (running) return
        running = true
        connectionThread = Thread({ connectionLoop() }, "adb-connection").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        // No goodbye frame from here: the writer thread owns the socket, and
        // a second unsynchronized writer could interleave bytes mid-frame.
        // Closing the socket is sufficient — the companion releases every
        // key on EOF, which is the path exercised on any abrupt teardown.
        closeSocket()
        writerThread?.interrupt()
        readerThread?.interrupt()
        connectionThread?.interrupt()
    }

    /** Updates the bindings advertised to the companion (effective immediately). */
    fun setBindings(primaryVk: Int, secondaryVk: Int) {
        this.primaryVk = primaryVk
        this.secondaryVk = secondaryVk
        if (connected) enqueueHello()
    }

    fun sendDown(pointerId: Int, slot: Int, timestampNs: Long) =
        enqueue(OutEvent(Protocol.TYPE_DOWN, pointerId, slot, timestampNs))

    fun sendUp(pointerId: Int, slot: Int, timestampNs: Long) =
        enqueue(OutEvent(Protocol.TYPE_UP, pointerId, slot, timestampNs))

    fun sendReleaseAll(timestampNs: Long = System.nanoTime()) =
        enqueue(OutEvent(Protocol.TYPE_RELEASE_ALL, Protocol.POINTER_NONE, Protocol.SLOT_NONE, timestampNs))

    val isConnected: Boolean get() = connected

    private fun enqueueHello() {
        queue.offer(
            OutEvent(Protocol.TYPE_HELLO, primaryVk, secondaryVk, System.nanoTime())
        )
    }

    private fun enqueue(event: OutEvent) {
        if (!connected) return
        // Bounded queue: never block the touch thread. If the companion fell
        // hopelessly behind, drop the oldest frame rather than unbounded lag.
        while (!queue.offer(event)) {
            queue.poll()
        }
    }

    private fun connectionLoop() {
        while (running) {
            var sock: Socket? = null
            try {
                sock = Socket()
                sock.tcpNoDelay = true
                sock.keepAlive = true
                sock.connect(InetSocketAddress("127.0.0.1", Protocol.PORT), CONNECT_TIMEOUT_MS)
                socket = sock
                connected = true
                queue.clear()
                // Clean slate on the companion, then advertise bindings.
                enqueue(OutEvent(Protocol.TYPE_RELEASE_ALL, Protocol.POINTER_NONE, Protocol.SLOT_NONE, System.nanoTime()))
                enqueueHello()
                listener.onConnectionChanged(true)

                writerThread = Thread({ writerLoop(sock!!) }, "adb-writer").apply { isDaemon = true; start() }
                readerThread = Thread({ readerLoop(sock!!) }, "adb-reader").apply { isDaemon = true; start() }
                readerThread?.join()
            } catch (_: Exception) {
                // connect failed or reader died: fall through to retry
            } finally {
                val wasConnected = connected
                connected = false
                queue.clear()
                try { sock?.close() } catch (_: Exception) { }
                writerThread?.interrupt()
                if (wasConnected) listener.onConnectionChanged(false)
            }
            if (!running) break
            try {
                Thread.sleep(RETRY_DELAY_MS)
            } catch (_: InterruptedException) {
                // stop() interrupts us; loop condition handles the rest.
            }
        }
    }

    private fun writerLoop(sock: Socket) {
        val out = sock.getOutputStream()
        var lastPingNs = 0L
        try {
            while (running && connected && !sock.isClosed) {
                val event = queue.poll(50, TimeUnit.MILLISECONDS)
                val frame: ByteArray
                if (event != null) {
                    val s = if (event.type == Protocol.TYPE_HELLO) Protocol.VERSION else seq.getAndIncrement()
                    frame = Protocol.encode(event.type, event.pointerId, event.slot, s, event.timestampNs)
                } else {
                    val now = System.nanoTime()
                    if (now - lastPingNs < PING_INTERVAL_NS) continue
                    lastPingNs = now
                    frame = Protocol.encode(Protocol.TYPE_PING, Protocol.POINTER_NONE, Protocol.SLOT_NONE, seq.getAndIncrement(), now)
                }
                // Raw socket stream: no BufferedOutputStream means each write
                // goes straight to the kernel. Flush is a harmless no-op kept
                // for clarity.
                out.write(frame)
                out.flush()
            }
        } catch (_: Exception) {
            // Socket died; connectionLoop (blocked on reader join) will notice
            // via the reader failing too, then close and retry.
            closeSocket()
        }
    }

    private fun readerLoop(sock: Socket) {
        val input = sock.getInputStream()
        val buf = ByteArray(Protocol.FRAME_SIZE)
        try {
            while (running && connected && !sock.isClosed) {
                var read = 0
                while (read < Protocol.FRAME_SIZE) {
                    val n = input.read(buf, read, Protocol.FRAME_SIZE - read)
                    if (n == -1) throw IOException("EOF from companion")
                    read += n
                }
                val frame = Protocol.decode(buf) ?: continue
                if (frame.type == Protocol.TYPE_PONG) {
                    val rttMs = (System.nanoTime() - frame.timestampNs) / 1_000_000.0
                    if (rttMs >= 0.0) {
                        latencyStats.record(rttMs)
                        // Per-sample line for external measurement scripts
                        // (`adb logcat -s UsbOsuLatency`), summary every ~10 s.
                        Log.d(LATENCY_TAG, "rtt_ms=%.3f".format(rttMs))
                        if (latencyStats.count() % 20 == 0) {
                            Log.i(LATENCY_TAG, latencyStats.snapshot().summary())
                        }
                        listener.onLatencyUpdated(rttMs)
                    }
                }
            }
        } catch (_: Exception) {
            // EOF / reset: handled by connectionLoop
        }
    }

    private fun closeSocket() {
        try { socket?.close() } catch (_: Exception) { }
    }

    companion object {
        const val LATENCY_TAG = "UsbOsuLatency"
        private const val QUEUE_CAPACITY = 256
        private const val CONNECT_TIMEOUT_MS = 1500
        private const val RETRY_DELAY_MS = 750L
        private const val PING_INTERVAL_NS = 500_000_000L // 500 ms
    }
}
