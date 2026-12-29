package org.orbo.link.server

import android.net.LocalSocket
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket

/** One accepted connection, from either the USB abstract socket or the LAN TCP listener. */
interface LinkConnection {
    val input: InputStream
    val output: OutputStream
    var readTimeoutMs: Int
    fun close()
}

/** Android abstract-namespace local socket (reached through `adb forward`). */
class LocalLinkConnection(private val socket: LocalSocket) : LinkConnection {
    override val input: InputStream = socket.inputStream
    override val output: OutputStream = socket.outputStream
    override var readTimeoutMs: Int
        get() = runCatching { socket.soTimeout }.getOrDefault(0)
        set(value) {
            runCatching { socket.soTimeout = value }
        }

    override fun close() {
        runCatching { socket.close() }
    }
}

/** TCP connection on the user's local network. */
class TcpLinkConnection(private val socket: Socket) : LinkConnection {
    override val input: InputStream = socket.getInputStream()
    override val output: OutputStream = socket.getOutputStream()
    override var readTimeoutMs: Int
        get() = runCatching { socket.soTimeout }.getOrDefault(0)
        set(value) {
            runCatching { socket.soTimeout = value }
        }

    init {
        runCatching { socket.tcpNoDelay = true }
    }

    override fun close() {
        runCatching { socket.close() }
    }
}
