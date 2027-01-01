package org.orbo.link

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.orbo.link.data.LinkStore
import org.orbo.link.data.StoredInboxFile
import org.orbo.link.data.StoredText
import org.orbo.link.link.HandshakeOutcome
import org.orbo.link.link.HelloInfo
import org.orbo.link.link.IncomingHandle
import org.orbo.link.link.LinkCrypto
import org.orbo.link.link.LinkInbox
import org.orbo.link.link.LinkLimits
import org.orbo.link.link.LinkProtocol
import org.orbo.link.link.LinkSession
import org.orbo.link.link.PairingPrompt
import org.orbo.link.link.PairingRecord
import org.orbo.link.link.PhoneHandshake
import org.orbo.link.link.SessionEvents
import org.orbo.link.link.StoredFile
import org.orbo.link.server.LanAddress
import org.orbo.link.server.LinkConnection
import org.orbo.link.server.LinkServer
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class OutgoingPhase { PREPARING, WAITING_FOR_PC, SENDING }

data class PairingUi(
    val pcName: String,
    val code: String,
    val alreadyPaired: Boolean,
    val proofVerified: Boolean,
    val decided: Boolean,
)

data class IncomingUi(val name: String, val received: Long, val size: Long)

data class OutgoingUi(val name: String, val phase: OutgoingPhase)

data class LinkUiState(
    val enabled: Boolean = false,
    val listening: Boolean = false,
    val notice: String? = null,
    val connectedName: String? = null,
    val pairing: PairingUi? = null,
    /** True after the user tapped "Pair new PC"; allows one pairing handshake. */
    val pairingOpen: Boolean = false,
    val pairings: List<PairingRecord> = emptyList(),
    val texts: List<StoredText> = emptyList(),
    val files: List<StoredInboxFile> = emptyList(),
    val incoming: IncomingUi? = null,
    val outgoing: OutgoingUi? = null,
    /** e.g. "LAN: 192.168.1.20:47821" while the LAN listener is up. */
    val lanStatus: String? = null,
)

/**
 * App-scoped link engine: owns the USB + LAN listeners, pairing prompt state
 * and the inbox. The listeners exist only while the Orbo Link screen is
 * visible (or its file picker is open) and the PC Link switch is on.
 */
class LinkEngine(context: Context) {
    private val app = context.applicationContext
    private val store = LinkStore(app)
    private val deviceName = LinkProtocol.sanitizeName(Build.MODEL ?: "Phone").ifEmpty { "Phone" }

    private val lock = Any()
    private var screenVisible = false
    private var pickerOpen = false
    private var server: LinkServer? = null
    private val activeConnections = HashSet<LinkConnection>()
    private val sessions = LinkedHashMap<Long, ActiveSession>()
    private var nextSessionId = 1L

    private val pairLock = Any()
    private var pendingPairing: PendingPairing? = null
    private var pairingOpen = false
    private val pairingAttempts = ArrayList<Long>()

    private val sendExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "orbo-link-send").apply { isDaemon = true }
    }

    private val _state = MutableStateFlow(
        LinkUiState(
            enabled = store.isEnabled(),
            pairings = store.loadPairings(),
            texts = store.loadTexts(),
            files = store.loadFiles(),
        ),
    )
    val state: StateFlow<LinkUiState> = _state.asStateFlow()

    private val inbox = object : LinkInbox {
        override fun beginIncoming(from: String, name: String, size: Long): IncomingHandle =
            store.beginIncoming(from, name, size)

        override fun saveText(text: String, from: String): Boolean {
            val added = store.addText(text, from) != null
            if (added) _state.update { it.copy(texts = store.loadTexts()) }
            return added
        }
    }

    private class ActiveSession(val id: Long, val peerName: String, val session: LinkSession)

    private class PendingPairing(val pcName: String, val code: String, val alreadyPaired: Boolean) {
        val latch = CountDownLatch(1)

        @Volatile var approved = false

        @Volatile var cancelled = false

        fun approve() {
            approved = true
            latch.countDown()
        }

        fun reject() {
            approved = false
            latch.countDown()
        }

        fun cancel() {
            cancelled = true
            approved = false
            latch.countDown()
        }
    }

    // ----- screen lifecycle / switch --------------------------------------------------------------

    fun onScreenVisible() {
        synchronized(lock) { screenVisible = true }
        if (_state.value.enabled) startServer()
    }

    fun onScreenHidden() {
        // While the system file picker is in front of Orbo Link (the user
        // tapped "Send a file to PC"), keep the listener and session alive so
        // the picked file can still be offered to the connected PC.
        val shouldStop = synchronized(lock) {
            screenVisible = false
            !pickerOpen
        }
        if (shouldStop) {
            stopServer()
            _state.update { it.copy(notice = null) }
        }
    }

    /** The SAF file picker is about to cover the Orbo Link screen. */
    fun onFilePickerLaunched() {
        synchronized(lock) { pickerOpen = true }
    }

    /** The SAF file picker returned (with a file or cancelled). */
    fun onFilePickerFinished() {
        val shouldStop = synchronized(lock) {
            pickerOpen = false
            !screenVisible
        }
        if (shouldStop) {
            stopServer()
            _state.update { it.copy(notice = null) }
        }
    }

    fun setEnabled(enabled: Boolean) {
        store.setEnabled(enabled)
        _state.update { it.copy(enabled = enabled, notice = null) }
        if (!enabled) {
            stopServer()
        } else if (isScreenVisible()) {
            startServer()
        }
    }

    private fun isScreenVisible(): Boolean = synchronized(lock) { screenVisible }

    private fun startServer() {
        synchronized(lock) {
            if (server != null) return
            try {
                val deviceId = LinkCrypto.deviceId(store.identity().publicKey)
                lateinit var created: LinkServer
                created = LinkServer(
                    context = app,
                    deviceId = deviceId,
                    advertiseLabel = LinkProtocol.lanServiceLabel(deviceName),
                    handler = ::handleConnection,
                    onLanPort = { port ->
                        synchronized(lock) {
                            // Ignore late callbacks from a server that was already stopped/replaced.
                            if (server === created) {
                                val text = port?.let { LanAddress.statusText(it, LanAddress.localIpv4()) }
                                _state.update { it.copy(lanStatus = text) }
                            }
                        }
                    },
                )
                server = created
                created.start()
                _state.update { it.copy(listening = true, lanStatus = null) }
            } catch (e: Exception) {
                server = null
                Log.w(TAG, "Could not open the link listener", e)
                _state.update { it.copy(listening = false, notice = "Could not open the link listener.") }
            }
        }
    }

    private fun stopServer() {
        val s: LinkServer?
        synchronized(lock) {
            s = server
            server = null
        }
        runCatching { s?.close() }
        val p: PendingPairing?
        synchronized(pairLock) {
            p = pendingPairing
            pendingPairing = null
        }
        p?.cancel()
        val sockets = synchronized(lock) { activeConnections.toList() }
        for (sock in sockets) {
            runCatching { sock.close() }
        }
        _state.update {
            it.copy(
                listening = false,
                lanStatus = null,
                pairing = null,
                pairingOpen = false,
                connectedName = null,
                incoming = null,
                outgoing = null,
            )
        }
    }

    // ----- connections ----------------------------------------------------------------------------

    private fun handleConnection(conn: LinkConnection) {
        synchronized(lock) { activeConnections.add(conn) }
        try {
            conn.readTimeoutMs = HANDSHAKE_READ_TIMEOUT_MS
            val input = conn.input
            val output = conn.output
            val prompt = EnginePrompt()
            val outcome = PhoneHandshake.respond(
                input = input,
                output = output,
                identity = store.identity(),
                phoneName = deviceName,
                knownPcs = store.loadPairings(),
                prompt = prompt,
                storePairing = { pc ->
                    store.savePairing(PairingRecord(pc.id, pc.name, System.currentTimeMillis()))
                    refreshPairings()
                },
                setReadTimeout = { ms -> conn.readTimeoutMs = ms },
            )
            when (outcome) {
                is HandshakeOutcome.Session -> runSession(conn, outcome)
                is HandshakeOutcome.Paired -> Unit
                is HandshakeOutcome.Refused -> Unit
            }
        } catch (_: Exception) {
            // The connection dropped: USB unplugged, screen closed, PC Link
            // turned off or the network went away.
        } finally {
            synchronized(lock) { activeConnections.remove(conn) }
            conn.close()
        }
    }

    private fun runSession(conn: LinkConnection, outcome: HandshakeOutcome.Session) {
        conn.readTimeoutMs = 0
        val listener = SessionListener(outcome.pc.name)
        val session = LinkSession(
            stream = outcome.stream,
            inbox = inbox,
            events = listener,
            phoneName = deviceName,
            appVersion = APP_VERSION,
            peerName = outcome.pc.name,
        )
        val id = synchronized(lock) {
            val newId = nextSessionId++
            sessions[newId] = ActiveSession(newId, outcome.pc.name, session)
            newId
        }
        _state.update { it.copy(connectedName = outcome.pc.name) }
        try {
            session.run()
        } finally {
            val remaining = synchronized(lock) {
                sessions.remove(id)
                sessions.values.lastOrNull()?.peerName
            }
            _state.update { it.copy(connectedName = remaining, incoming = null) }
        }
    }

    private inner class SessionListener(private val peerName: String) : SessionEvents {
        override fun onIncomingProgress(name: String, received: Long, size: Long) {
            _state.update { it.copy(incoming = IncomingUi(name, received, size)) }
        }

        override fun onIncomingFile(file: StoredFile) {
            _state.update { it.copy(incoming = null, files = store.loadFiles(), notice = "Received ${file.name}") }
        }

        override fun onOutgoingStarted(name: String) {
            _state.update { it.copy(outgoing = OutgoingUi(name, OutgoingPhase.SENDING)) }
        }

        override fun onOutgoingDone(name: String, sha256: String) {
            _state.update { it.copy(outgoing = null, notice = "Sent $name to $peerName") }
        }

        override fun onOutgoingFailed(name: String, reason: String) {
            _state.update { it.copy(outgoing = null, notice = "Could not send $name: ${friendlyReason(reason)}") }
        }

        override fun onClosed(reason: String?) {
            _state.update {
                it.copy(
                    incoming = null,
                    outgoing = null,
                    notice = if (reason != null) "Disconnected: ${friendlyReason(reason)}" else it.notice,
                )
            }
        }
    }

    // ----- pairing prompt -------------------------------------------------------------------------

    /**
     * Lets the user start pairing from the phone UI. Unsolicited LAN
     * connections cannot open pairing on their own; this opens a single-use
     * window and the allowance is consumed by [EnginePrompt.allowPairing].
     */
    fun openPairing() {
        val st = _state.value
        if (!st.enabled || !st.listening) {
            postNotice("Turn PC Link on first.")
            return
        }
        synchronized(pairLock) {
            if (pendingPairing != null) return
            pairingOpen = true
        }
        _state.update { it.copy(pairingOpen = true, notice = null) }
    }

    private inner class EnginePrompt : PairingPrompt {
        private var mine: PendingPairing? = null

        override fun allowPairing(): String? {
            synchronized(pairLock) {
                val now = SystemClock.elapsedRealtime()
                pairingAttempts.removeAll { now - it > PAIR_ATTEMPT_WINDOW_MS }
                if (pairingAttempts.size >= MAX_PAIR_ATTEMPTS) return "rate_limited"
                // Never displace an in-progress prompt: one pairing at a time.
                if (pendingPairing != null) return "pairing_busy"
                if (!pairingOpen) return "pairing_not_open"
                pairingOpen = false
                pairingAttempts.add(now)
            }
            _state.update { it.copy(pairingOpen = false) }
            return null
        }

        override fun onChallenge(pc: HelloInfo, code: String, alreadyPaired: Boolean) {
            val p = PendingPairing(pc.name, code, alreadyPaired)
            synchronized(pairLock) {
                pendingPairing?.cancel()
                pendingPairing = p
            }
            mine = p
            _state.update {
                it.copy(pairing = PairingUi(pc.name, code, alreadyPaired, proofVerified = false, decided = false))
            }
        }

        override fun onProofVerified() {
            val p = mine ?: return
            _state.update { cur ->
                val shown = cur.pairing
                if (shown != null && shown.pcName == p.pcName && shown.code == p.code) {
                    cur.copy(pairing = shown.copy(proofVerified = true))
                } else {
                    cur
                }
            }
        }

        override fun awaitDecision(timeoutMs: Long): Boolean {
            val p = mine ?: return false
            val signalled = try {
                p.latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                false
            }
            if (!signalled) p.cancel()
            return signalled && p.approved && !p.cancelled
        }

        override fun onFinished(stored: Boolean, message: String?) {
            val p = mine
            mine = null
            val otherPending: Boolean
            synchronized(pairLock) {
                if (pendingPairing === p) pendingPairing = null
                otherPending = pendingPairing != null
            }
            if (p != null) {
                _state.update { cur ->
                    val notice = when {
                        stored -> "Paired with ${p.pcName}."
                        message != null && isScreenVisible() -> message
                        else -> cur.notice
                    }
                    cur.copy(pairing = if (otherPending) cur.pairing else null, notice = notice)
                }
            } else {
                _state.update { if (otherPending) it else it.copy(pairing = null) }
            }
            refreshPairings()
        }
    }

    fun approvePairing() {
        val p = synchronized(pairLock) { pendingPairing } ?: return
        _state.update { it.copy(pairing = it.pairing?.copy(decided = true)) }
        p.approve()
    }

    fun rejectPairing() {
        val p = synchronized(pairLock) { pendingPairing } ?: return
        _state.update { it.copy(pairing = it.pairing?.copy(decided = true)) }
        p.reject()
    }

    // ----- inbox / pairings / notices -------------------------------------------------------------

    fun refreshPairings() {
        _state.update { it.copy(pairings = store.loadPairings()) }
    }

    fun forgetPairing(publicKey: ByteArray) {
        val list = store.removePairing(publicKey)
        _state.update { it.copy(pairings = list, notice = "Forgot the paired PC.") }
    }

    fun deleteText(id: String) {
        _state.update { it.copy(texts = store.deleteText(id)) }
    }

    fun deleteFile(id: String) {
        _state.update { it.copy(files = store.deleteFile(id)) }
    }

    fun fileOf(record: StoredInboxFile): File = store.inboxFile(record)

    fun clearNotice() {
        _state.update { it.copy(notice = null) }
    }

    fun postNotice(message: String) {
        _state.update { it.copy(notice = message) }
    }

    // ----- sending a picked file to the PC --------------------------------------------------------

    fun sendPickedFile(uri: Uri) {
        val session = synchronized(lock) { sessions.values.lastOrNull()?.session }
        if (session == null) {
            postNotice("Connect a paired PC to send a file.")
            return
        }
        if (_state.value.outgoing != null) {
            postNotice("A file is already being sent.")
            return
        }
        _state.update { it.copy(outgoing = OutgoingUi("file", OutgoingPhase.PREPARING), notice = null) }
        sendExecutor.execute {
            var displayName = "file"
            try {
                val resolver = app.contentResolver
                var declaredSize = -1L
                resolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) displayName = cursor.getString(nameIdx) ?: displayName
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) declaredSize = cursor.getLong(sizeIdx)
                    }
                }
                val cleanName = LinkProtocol.sanitizeFileName(displayName) ?: "file"
                if (declaredSize > LinkLimits.MAX_FILE_BYTES) {
                    failOutgoingUi("File is larger than 200 MiB.")
                    return@execute
                }
                _state.update { it.copy(outgoing = OutgoingUi(cleanName, OutgoingPhase.PREPARING)) }
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                val input = resolver.openInputStream(uri) ?: throw IOException("The picked file cannot be opened")
                input.use { stream ->
                    val buf = ByteArray(LinkLimits.CHUNK_SIZE)
                    while (true) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > LinkLimits.MAX_FILE_BYTES) {
                            failOutgoingUi("File is larger than 200 MiB.")
                            return@execute
                        }
                        digest.update(buf, 0, n)
                    }
                }
                val sha = LinkCryptoHex(digest.digest())
                _state.update { it.copy(outgoing = OutgoingUi(cleanName, OutgoingPhase.WAITING_FOR_PC)) }
                session.offerOutgoing(cleanName, total, sha) {
                    resolver.openInputStream(uri) ?: throw IOException("The picked file cannot be opened")
                }
            } catch (e: Exception) {
                val shown = _state.value.outgoing?.name ?: displayName
                failOutgoingUi("Could not send $shown.")
            }
        }
    }

    private fun LinkCryptoHex(bytes: ByteArray): String = org.orbo.link.link.LinkCrypto.hex(bytes)

    private fun failOutgoingUi(message: String) {
        _state.update { it.copy(outgoing = null, notice = message) }
    }

    companion object {
        const val APP_VERSION = "1.0"
        private const val HANDSHAKE_READ_TIMEOUT_MS = 15_000
        private const val MAX_PAIR_ATTEMPTS = 5
        private const val PAIR_ATTEMPT_WINDOW_MS = 60_000L
        private const val TAG = "OrboLink"

        fun friendlyReason(reason: String): String = when {
            reason == "size_mismatch" -> "the file size did not match"
            reason == "hash_mismatch" -> "the file check failed"
            reason == "busy" -> "the PC is busy"
            reason == "too_large" -> "the file is larger than 200 MiB"
            reason == "bad_name" -> "the file name could not be used"
            reason == "io_error" || reason == "write_failed" -> "storage error"
            reason == "not_paired" -> "this PC is not paired"
            reason == "pair_rejected" -> "pairing was rejected"
            reason == "bad_proof" -> "the pairing check failed"
            reason == "timeout" -> "timed out"
            reason.startsWith("bad_message") -> "the link was closed after a protocol error"
            reason.contains(":") -> "the PC reported an error"
            else -> reason
        }
    }
}
