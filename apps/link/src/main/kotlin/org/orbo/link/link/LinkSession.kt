package org.orbo.link.link

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.security.SecureRandom

/** A file that was received and stored (or verified) by the receiver. */
class StoredFile(val name: String, val size: Long, val sha256: String, val path: String? = null)

class LinkFileException(val reason: String, message: String) : IOException(message)

/** Handle for one incoming file while its bytes are being received. */
interface IncomingHandle {
    /** Append bytes to the temporary file. Throws [LinkFileException] on write failure. */
    fun write(data: ByteArray, off: Int, len: Int)

    /**
     * Finish the file: check the byte count, compute SHA-256, compare with
     * [expectedSha256] when it is not null, pick a unique name and move the
     * file into the inbox. Throws [LinkFileException] on any failure.
     */
    fun commit(expectedSha256: String?): StoredFile

    /** Delete the temporary file; safe to call after a failed commit. */
    fun abort()
}

/** Storage hooks the session needs; implemented by the app's store and by test fakes. */
interface LinkInbox {
    /**
     * Start receiving a file from [from] (the paired PC's display name).
     * Throws [LinkFileException] when it cannot be created.
     */
    fun beginIncoming(from: String, name: String, size: Long): IncomingHandle

    /** Persist a received text or link from [from]. Returns false when it could not be saved. */
    fun saveText(text: String, from: String): Boolean
}

/** Notifications from a running session. Called from the session threads. */
interface SessionEvents {
    fun onIncomingProgress(name: String, received: Long, size: Long) {}
    fun onIncomingFile(file: StoredFile) {}
    fun onOutgoingStarted(name: String) {}
    fun onOutgoingDone(name: String, sha256: String) {}
    fun onOutgoingFailed(name: String, reason: String) {}

    /** The session ended; [reason] is null for a clean `bye` or peer close. */
    fun onClosed(reason: String?)
}

/** True when [text] starts with http:// or https:// after trimming. */
fun isLinkText(text: String): Boolean {
    val t = text.trim()
    return t.startsWith("http://") || t.startsWith("https://")
}

/**
 * Phone side of one encrypted session. [run] must be called on one thread
 * (the reader); [offerOutgoing] may be called from any other thread while
 * the session is open.
 */
class LinkSession(
    private val stream: LinkSecureStream,
    private val inbox: LinkInbox,
    private val events: SessionEvents,
    private val phoneName: String,
    private val appVersion: String,
    private val peerName: String,
) {
    private val lock = Object()
    private var closed = false
    private var incoming: Incoming? = null
    private var discardedIncomingId: String? = null
    private var outgoing: Outgoing? = null

    private class Incoming(
        val id: String,
        val name: String,
        val size: Long,
        val expectedSha: String?,
        val handle: IncomingHandle,
    ) {
        var received = 0L
        var lastProgressBucket = -1L
    }

    private class Outgoing(
        val id: String,
        val name: String,
        val size: Long,
        val sha256: String,
        val open: () -> InputStream,
    ) {
        var accepted = false
        var finished = false
    }

    /** True while the connection is open. */
    val isOpen: Boolean get() = synchronized(lock) { !closed }

    /**
     * Offer a file to the paired PC. The file is read from [open] once the
     * PC accepts. Throws [LinkProtocolException] with code `busy` when
     * another outgoing file is already active.
     */
    fun offerOutgoing(displayName: String, size: Long, sha256: String, open: () -> InputStream): String {
        if (size < 0 || size > LinkLimits.MAX_FILE_BYTES) {
            throw LinkProtocolException("too_large", "Files are limited to 200 MiB")
        }
        if (!HEX64.matches(sha256)) throw LinkProtocolException("bad_message", "invalid sha256")
        val name = LinkProtocol.sanitizeFileName(displayName) ?: "file"
        val id = randomFileId()
        val out = Outgoing(id, name, size, sha256, open)
        synchronized(lock) {
            if (closed) throw IOException("Not connected")
            if (outgoing != null) throw LinkProtocolException("busy", "Another file is already being sent")
            outgoing = out
        }
        try {
            stream.sendJson(
                JSONObject().put("t", "file_offer").put("id", id).put("name", name).put("size", size).put("sha256", sha256),
            )
        } catch (e: Exception) {
            synchronized(lock) { if (outgoing === out) outgoing = null }
            throw e
        }
        return id
    }

    /** Runs the receive loop until the peer closes, says bye, or breaks the protocol. */
    fun run() {
        var reason: String? = null
        try {
            loop@ while (true) {
                val frame = stream.recv()
                val keep = when (frame) {
                    is SecureFrame.Chunk -> handleChunk(frame.data)
                    is SecureFrame.Json -> handleJson(frame.obj)
                }
                if (!keep.keep) {
                    // A clean bye has keep.reason == null; errors carry a message.
                    reason = keep.reason
                    break@loop
                }
            }
        } catch (e: LinkProtocolException) {
            reason = e.message ?: e.code
            try {
                stream.sendJson(LinkProtocol.errorJson(e.code, e.message ?: "protocol error"))
            } catch (_: Exception) {
                // Peer is gone; nothing to send.
            }
        } catch (e: Exception) {
            // Ordinary disconnect or socket error: the peer closed.
            reason = null
        } finally {
            finish(reason)
        }
    }

    private class Keep(val keep: Boolean, val reason: String? = null)

    private fun bad(message: String): Nothing = throw LinkProtocolException("bad_message", message)

    private fun requireString(obj: JSONObject, key: String): String =
        obj.opt(key) as? String ?: bad("missing or invalid $key")

    private fun requireUInt(obj: JSONObject, key: String): Long {
        val v = obj.opt(key)
        val n = when (v) {
            is Int -> v.toLong()
            is Long -> v
            else -> bad("missing or invalid $key")
        }
        if (n < 0 || n > 0xFFFF_FFFFL) bad("invalid $key")
        return n
    }

    private fun requireFileId(obj: JSONObject): String {
        val id = requireString(obj, "id")
        if (!HEX16.matches(id)) bad("invalid file id")
        return id
    }

    private fun requireSha256(obj: JSONObject, key: String, allowNull: Boolean): String? {
        if (allowNull && (!obj.has(key) || obj.isNull(key))) return null
        val s = requireString(obj, key)
        if (!HEX64.matches(s)) bad("invalid $key")
        return s
    }

    private fun handleJson(obj: JSONObject): Keep {
        when (val t = requireString(obj, "t")) {
            "ping" -> {
                val n = requireUInt(obj, "n")
                stream.sendJson(JSONObject().put("t", "pong").put("n", n))
                return Keep(true)
            }
            "pong" -> return Keep(true)
            "info" -> {
                stream.sendJson(
                    JSONObject().put("t", "info_ok").put("name", phoneName).put("platform", "android")
                        .put("app", "Orbo Link").put("version", appVersion),
                )
                return Keep(true)
            }
            "text" -> {
                val text = requireString(obj, "text")
                val bytes = text.toByteArray(Charsets.UTF_8)
                if (bytes.isEmpty() || bytes.size > LinkLimits.MAX_TEXT_BYTES) bad("text length out of range")
                if (!inbox.saveText(text, peerName)) {
                    stream.sendJson(LinkProtocol.errorJson("storage", "Could not save the text"))
                    return Keep(false, "Could not save the text")
                }
                stream.sendJson(JSONObject().put("t", "text_ok"))
                return Keep(true)
            }
            "file_offer" -> {
                handleFileOffer(obj)
                return Keep(true)
            }
            "file_accept" -> return handleFileAccept(obj)
            "file_reject" -> return handleFileReject(obj)
            "file_done" -> return handleFileDone(obj)
            "file_error" -> return handleFileError(obj)
            "file_end" -> {
                handleFileEnd(obj)
                return Keep(true)
            }
            "bye" -> return Keep(false, null)
            "error" -> {
                val code = obj.optString("code", "error")
                val message = obj.optString("message", "The PC reported an error")
                return Keep(false, "$code: $message")
            }
            "ready" -> bad("unexpected ready")
            else -> bad("unknown control message: $t")
        }
    }

    private fun handleFileOffer(obj: JSONObject) {
        val id = requireFileId(obj)
        val rawName = requireString(obj, "name")
        val size = when (val v = obj.opt("size")) {
            is Int -> v.toLong()
            is Long -> v
            else -> bad("missing or invalid size")
        }
        if (size < 0) bad("invalid size")
        val sha = requireSha256(obj, "sha256", allowNull = true)

        val reject: String? = synchronized(lock) {
            if (closed) return
            if (incoming != null) return@synchronized "busy"
            if (size > LinkLimits.MAX_FILE_BYTES) return@synchronized "too_large"
            val name = LinkProtocol.sanitizeFileName(rawName) ?: return@synchronized "bad_name"
            val handle = try {
                inbox.beginIncoming(peerName, name, size)
            } catch (e: LinkFileException) {
                return@synchronized e.reason
            }
            incoming = Incoming(id, name, size, sha, handle)
            null
        }
        if (reject != null) {
            stream.sendJson(JSONObject().put("t", "file_reject").put("id", id).put("reason", reject))
        } else {
            stream.sendJson(JSONObject().put("t", "file_accept").put("id", id))
        }
    }

    private fun handleChunk(data: ByteArray): Keep {
        var progress: Triple<String, Long, Long>? = null
        var failure: Pair<String, String>? = null
        synchronized(lock) {
            val inc = incoming
            if (inc == null) {
                if (discardedIncomingId != null) return Keep(true)
                bad("unexpected file chunk")
            }
            try {
                inc.handle.write(data, 0, data.size)
            } catch (e: LinkFileException) {
                failIncomingLocked(inc, e.reason)
                failure = inc.id to e.reason
                return@synchronized
            }
            inc.received += data.size
            if (inc.received > inc.size) {
                failIncomingLocked(inc, "size_mismatch")
                failure = inc.id to "size_mismatch"
                return@synchronized
            }
            val bucket = inc.received / PROGRESS_BUCKET
            if (bucket != inc.lastProgressBucket) {
                inc.lastProgressBucket = bucket
                progress = Triple(inc.name, inc.received, inc.size)
            }
        }
        failure?.let { (id, reason) ->
            stream.sendJson(JSONObject().put("t", "file_error").put("id", id).put("reason", reason))
        }
        progress?.let { (name, received, size) -> events.onIncomingProgress(name, received, size) }
        return Keep(true)
    }

    /** Caller holds [lock]. Chunks still in flight for this id are dropped until its file_end. */
    private fun failIncomingLocked(inc: Incoming, reason: String) {
        incoming = null
        discardedIncomingId = inc.id
        inc.handle.abort()
    }

    private fun handleFileEnd(obj: JSONObject) {
        val id = requireFileId(obj)
        var event: StoredFile? = null
        var reply: JSONObject? = null
        synchronized(lock) {
            val inc = incoming
            if (inc != null && inc.id == id) {
                incoming = null
                if (inc.received != inc.size) {
                    inc.handle.abort()
                    reply = JSONObject().put("t", "file_error").put("id", id).put("reason", "size_mismatch")
                } else {
                    try {
                        val stored = inc.handle.commit(inc.expectedSha)
                        reply = JSONObject().put("t", "file_done").put("id", id).put("sha256", stored.sha256)
                        event = stored
                    } catch (e: LinkFileException) {
                        inc.handle.abort()
                        reply = JSONObject().put("t", "file_error").put("id", id).put("reason", e.reason)
                    }
                }
            } else if (discardedIncomingId == id) {
                // This transfer was already failed; chunks were dropped and
                // file_error was sent when the failure was detected.
                discardedIncomingId = null
            } else {
                bad("unexpected file_end")
            }
        }
        reply?.let { stream.sendJson(it) }
        event?.let { events.onIncomingFile(it) }
    }

    private fun handleFileAccept(obj: JSONObject): Keep {
        val id = requireFileId(obj)
        var started: String? = null
        synchronized(lock) {
            val out = outgoing
            if (out == null || out.id != id || out.accepted || out.finished) bad("unexpected file_accept")
            out.accepted = true
            started = out.name
            Thread({ sendOutgoing(out) }, "orbo-link-send").start()
        }
        started?.let { events.onOutgoingStarted(it) }
        return Keep(true)
    }

    private fun handleFileReject(obj: JSONObject): Keep {
        val id = requireFileId(obj)
        val reason = requireString(obj, "reason")
        val failedName: String? = synchronized(lock) {
            val out = outgoing
            if (out == null || out.id != id || out.finished) bad("unexpected file_reject")
            out.finished = true
            outgoing = null
            out.name
        }
        failedName?.let { events.onOutgoingFailed(it, reason) }
        return Keep(true)
    }

    private fun handleFileDone(obj: JSONObject): Keep {
        val id = requireFileId(obj)
        val sha = requireSha256(obj, "sha256", allowNull = false)!!
        val doneName: String? = synchronized(lock) {
            val out = outgoing
            if (out == null || out.id != id || !out.accepted || out.finished) bad("unexpected file_done")
            out.finished = true
            outgoing = null
            out.name
        }
        if (doneName != null) events.onOutgoingDone(doneName, sha)
        return Keep(true)
    }

    private fun handleFileError(obj: JSONObject): Keep {
        val id = requireFileId(obj)
        val reason = requireString(obj, "reason")
        val failedName: String? = synchronized(lock) {
            val out = outgoing
            if (out == null || out.id != id || out.finished) bad("unexpected file_error")
            out.finished = true
            outgoing = null
            out.name
        }
        failedName?.let { events.onOutgoingFailed(it, reason) }
        return Keep(true)
    }

    private fun sendOutgoing(out: Outgoing) {
        try {
            val input = try {
                out.open()
            } catch (e: Exception) {
                null
            }
            if (input != null) {
                try {
                    var remaining = out.size
                    while (remaining > 0) {
                        val want = minOf(LinkLimits.CHUNK_SIZE.toLong(), remaining).toInt()
                        val buf = ByteArray(want)
                        val n = readUpTo(input, buf, want)
                        if (n <= 0) break
                        stream.sendChunk(if (n == want) buf else buf.copyOf(n))
                        remaining -= n
                    }
                } catch (e: IOException) {
                    // The file could not be read to the end; fall through and
                    // send file_end early so the receiver answers size_mismatch.
                } finally {
                    try {
                        input.close()
                    } catch (_: IOException) {
                    }
                }
            }
            stream.sendJson(JSONObject().put("t", "file_end").put("id", out.id))
        } catch (e: Exception) {
            failOutgoing(out, "io_error")
        }
    }

    private fun readUpTo(input: InputStream, buf: ByteArray, want: Int): Int {
        var off = 0
        while (off < want) {
            val n = input.read(buf, off, want - off)
            if (n < 0) break
            off += n
        }
        return off
    }

    private fun failOutgoing(out: Outgoing, reason: String) {
        val notify: Boolean = synchronized(lock) {
            if (out.finished) {
                false
            } else {
                out.finished = true
                if (outgoing === out) outgoing = null
                true
            }
        }
        if (notify) events.onOutgoingFailed(out.name, reason)
    }

    private fun finish(reason: String?) {
        val inc: Incoming?
        val out: Outgoing?
        synchronized(lock) {
            if (closed) return
            closed = true
            inc = incoming
            incoming = null
            out = outgoing
            outgoing = null
        }
        inc?.handle?.abort()
        if (out != null && !out.finished) {
            out.finished = true
            events.onOutgoingFailed(out.name, "disconnected")
        }
        events.onClosed(reason)
    }

    companion object {
        private const val PROGRESS_BUCKET = 256L * 1024
        private val HEX16 = Regex("^[0-9a-f]{16}$")
        private val HEX64 = Regex("^[0-9a-f]{64}$")
        private val rng = SecureRandom()

        fun randomFileId(): String {
            val bytes = ByteArray(8)
            rng.nextBytes(bytes)
            return LinkCrypto.hex(bytes)
        }
    }
}
