package org.orbo.link.server

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.util.Log
import org.orbo.link.link.LinkLimits
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phone-side listeners for the two transports of the same protocol:
 *
 * - **USB:** an Android abstract-namespace local socket named
 *   [LinkLimits.SOCKET_NAME]. The desktop CLI reaches it through
 *   `adb forward tcp:127.0.0.1:<port> localabstract:orbo_link_v2`.
 * - **LAN:** a TCP listener on [LinkLimits.LAN_PORT] (or an ephemeral port if
 *   that port is busy) advertised over NSD/mDNS as `_orbolink._tcp.` with TXT
 *   `v=2` and `id=<device_id>`. Only the user's own network is involved; the
 *   Android `INTERNET` permission is declared solely for this socket.
 *
 * Both listeners exist only while this server is open (the Orbo Link screen
 * is visible or its file picker is open, and PC Link is on).
 */
class LinkServer(
    context: Context,
    private val deviceId: String,
    private val advertiseLabel: String,
    private val handler: (LinkConnection) -> Unit,
    private val onLanPort: (Int?) -> Unit = {},
) {
    private val appContext = context.applicationContext

    // Created eagerly: a failure here fails the whole listener (reported by the engine).
    private val usbSocket = LocalServerSocket(LinkLimits.SOCKET_NAME)
    private val running = AtomicBoolean(true)
    // At most MAX_CONNECTIONS handlers at once (any transport). A LAN peer
    // cannot exhaust threads or queue unbounded work; excess connections are
    // closed immediately.
    private val connectionSlots = Semaphore(MAX_CONNECTIONS)
    private val workers: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "orbo-link-conn").apply { isDaemon = true }
    }

    @Volatile
    private var lanSocket: ServerSocket? = null

    @Volatile
    private var advertiser: LanAdvertiser? = null

    private val usbThread = Thread({ acceptUsb() }, "orbo-link-usb").apply { isDaemon = true }
    private val lanThread = Thread({ acceptLan() }, "orbo-link-lan").apply { isDaemon = true }

    fun start() {
        usbThread.start()
        lanThread.start()
    }

    private fun submit(conn: LinkConnection) {
        if (!connectionSlots.tryAcquire()) {
            conn.close()
            return
        }
        try {
            workers.execute {
                try {
                    handler(conn)
                } catch (_: Exception) {
                    conn.close()
                } finally {
                    connectionSlots.release()
                }
            }
        } catch (_: Exception) {
            connectionSlots.release()
            conn.close()
        }
    }

    private fun acceptUsb() {
        try {
            while (running.get()) {
                val client = try {
                    usbSocket.accept()
                } catch (_: Exception) {
                    break
                }
                if (!running.get() || client == null) {
                    runCatching { client?.close() }
                    break
                }
                val conn = try {
                    LocalLinkConnection(client)
                } catch (_: Exception) {
                    runCatching { client.close() }
                    continue
                }
                submit(conn)
            }
        } finally {
            // Closing the listening socket only after accept() has returned
            // releases the abstract name reliably. Closing it while another
            // thread is still blocked in accept() can leave the name bound
            // until a connection arrives, which breaks turning PC Link off/on.
            runCatching { usbSocket.close() }
        }
    }

    private fun acceptLan() {
        val server = openLanSocket() ?: return
        lanSocket = server
        try {
            server.soTimeout = ACCEPT_POLL_MS
            val adv = LanAdvertiser(appContext, advertiseLabel, server.localPort, deviceId)
            advertiser = adv
            if (running.get()) {
                adv.start()
                onLanPort(server.localPort)
            }
            while (running.get()) {
                val client: Socket = try {
                    server.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                }
                if (!running.get()) {
                    runCatching { client.close() }
                    break
                }
                val conn = try {
                    TcpLinkConnection(client)
                } catch (_: Exception) {
                    runCatching { client.close() }
                    continue
                }
                submit(conn)
            }
        } finally {
            advertiser?.stop()
            advertiser = null
            lanSocket = null
            onLanPort(null)
            runCatching { server.close() }
        }
    }

    private fun openLanSocket(): ServerSocket? {
        try {
            val s = ServerSocket()
            s.reuseAddress = true
            s.bind(InetSocketAddress(LinkLimits.LAN_PORT))
            return s
        } catch (e: Exception) {
            Log.w(TAG, "LAN port ${LinkLimits.LAN_PORT} unavailable; using an ephemeral port", e)
        }
        return try {
            ServerSocket(0)
        } catch (e: Exception) {
            Log.w(TAG, "Could not open the LAN listener", e)
            null
        }
    }

    /** Stops accepting, releases both listening sockets and interrupts active handlers. */
    fun close() {
        if (!running.compareAndSet(true, false)) return
        advertiser?.stop()
        // Wake the blocking USB accept() with a throwaway connection; the
        // accept thread itself closes usbSocket after returning.
        runCatching {
            val wake = LocalSocket()
            wake.connect(LocalSocketAddress(LinkLimits.SOCKET_NAME))
            wake.close()
        }
        runCatching { lanSocket?.close() }
        runCatching { usbThread.join(WAKE_JOIN_MS) }
        runCatching { lanThread.join(WAKE_JOIN_MS) }
        workers.shutdownNow()
    }

    private companion object {
        const val WAKE_JOIN_MS = 1_000L
        const val ACCEPT_POLL_MS = 500
        const val MAX_CONNECTIONS = 4
        const val TAG = "OrboLink"
    }
}
