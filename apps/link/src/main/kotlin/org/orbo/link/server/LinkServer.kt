package org.orbo.link.server

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import org.orbo.link.link.LinkLimits
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * USB transport listener: an Android abstract-namespace local socket named
 * [LinkLimits.SOCKET_NAME]. The desktop CLI reaches it through
 * `adb forward tcp:127.0.0.1:<port> localabstract:orbo_link_v1`; no network
 * permission is involved. The socket exists only while this server is open.
 */
class LinkServer(private val handler: (LocalSocket) -> Unit) {
    private val serverSocket = LocalServerSocket(LinkLimits.SOCKET_NAME)
    private val running = AtomicBoolean(true)
    private val workers: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "orbo-link-conn").apply { isDaemon = true }
    }
    private val acceptThread: Thread = Thread({
        try {
            while (running.get()) {
                val client = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                if (!running.get() || client == null) {
                    runCatching { client?.close() }
                    break
                }
                try {
                    workers.execute {
                        try {
                            handler(client)
                        } catch (_: Exception) {
                            runCatching { client.close() }
                        }
                    }
                } catch (_: Exception) {
                    runCatching { client.close() }
                }
            }
        } finally {
            // Closing the listening socket only after accept() has returned
            // releases the abstract name reliably. Closing it while another
            // thread is still blocked in accept() can leave the name bound
            // until a connection arrives, which breaks turning PC Link off/on.
            runCatching { serverSocket.close() }
        }
    }, "orbo-link-accept").apply { isDaemon = true }

    fun start() {
        acceptThread.start()
    }

    /** Stops accepting, closes the listening socket and interrupts active handlers. */
    fun close() {
        if (!running.compareAndSet(true, false)) return
        // Wake the blocking accept() with a throwaway connection.
        runCatching {
            val wake = LocalSocket()
            wake.connect(LocalSocketAddress(LinkLimits.SOCKET_NAME))
            wake.close()
        }
        runCatching { acceptThread.join(WAKE_JOIN_MS) }
        workers.shutdownNow()
    }

    private companion object {
        const val WAKE_JOIN_MS = 1_000L
    }
}
