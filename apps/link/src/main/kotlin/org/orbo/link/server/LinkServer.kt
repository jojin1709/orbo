package org.orbo.link.server

import android.net.LocalServerSocket
import android.net.LocalSocket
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
    private val running = AtomicBoolean(false)
    private val workers: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "orbo-link-conn").apply { isDaemon = true }
    }
    private var acceptThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acceptThread = Thread({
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
        }, "orbo-link-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun close() {
        running.set(false)
        runCatching { serverSocket.close() }
        workers.shutdownNow()
    }
}
