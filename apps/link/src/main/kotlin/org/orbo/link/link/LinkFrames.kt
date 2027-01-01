package org.orbo.link.link

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

object LinkLimits {
    const val PROTOCOL_VERSION = 2
    const val MAX_HANDSHAKE_FRAME = 8_192
    const val MAX_FRAME = 131_072
    const val TAG_BYTES = 16
    const val MAX_PLAINTEXT = MAX_FRAME - TAG_BYTES
    const val KIND_JSON = 1
    const val KIND_CHUNK = 2
    const val CHUNK_SIZE = 64 * 1024
    const val MAX_TEXT_BYTES = 64 * 1024
    const val MAX_FILE_BYTES = 200L * 1024 * 1024
    const val MAX_FILE_NAME_CHARS = 200
    const val SOCKET_NAME = "orbo_link_v2"
    const val LAN_PORT = 47821
    const val LAN_SERVICE_TYPE = "_orbolink._tcp."
}

class LinkFrameException(message: String) : IOException(message)

/** u32 big-endian length followed by that many payload bytes. */
fun writeFrame(out: OutputStream, payload: ByteArray) {
    if (payload.isEmpty() || payload.size > LinkLimits.MAX_FRAME) {
        throw LinkFrameException("invalid frame length ${payload.size}")
    }
    val len = payload.size
    out.write(byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte()))
    out.write(payload)
    out.flush()
}

fun readFrame(input: InputStream, max: Int): ByteArray {
    val header = ByteArray(4)
    readFully(input, header, 0, 4)
    val len = ((header[0].toInt() and 0xff) shl 24) or
        ((header[1].toInt() and 0xff) shl 16) or
        ((header[2].toInt() and 0xff) shl 8) or
        (header[3].toInt() and 0xff)
    if (len <= 0) throw LinkFrameException("invalid frame length")
    if (len > max) throw LinkFrameException("frame too large: $len")
    val buf = ByteArray(len)
    readFully(input, buf, 0, len)
    return buf
}

fun readFully(input: InputStream, buf: ByteArray, off: Int, len: Int) {
    var filled = 0
    while (filled < len) {
        val n = input.read(buf, off + filled, len - filled)
        if (n < 0) throw EOFException("connection closed mid-frame")
        filled += n
    }
}
