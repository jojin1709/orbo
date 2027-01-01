package org.orbo.link.link

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * End-to-end JVM tests of the phone side (PhoneHandshake + LinkSession +
 * LinkInbox) against a mock PC built from the same protocol primitives.
 */
class PhoneFlowTest {
    private val phoneIdentity = IdentityKeys.generate()
    private val pcIdentity = IdentityKeys.generate()

    private class TestPrompt(private val autoApprove: Boolean, private val refusal: String? = null) : PairingPrompt {
        val events = CopyOnWriteArrayList<String>()
        val codes = CopyOnWriteArrayList<String>()
        val verified = CountDownLatch(1)
        private val decision = CountDownLatch(1)

        @Volatile private var approve = autoApprove

        override fun allowPairing(): String? = refusal

        override fun onChallenge(pc: HelloInfo, code: String, alreadyPaired: Boolean) {
            codes.add(code)
            events.add("challenge:$alreadyPaired")
        }

        override fun onProofVerified() {
            events.add("verified")
            verified.countDown()
            if (autoApprove) decision.countDown()
        }

        override fun awaitDecision(timeoutMs: Long): Boolean {
            decision.await(timeoutMs, TimeUnit.MILLISECONDS)
            events.add("decision:$approve")
            return approve
        }

        override fun onFinished(stored: Boolean, message: String?) {
            events.add("finished:$stored")
        }

        fun reject() {
            approve = false
            decision.countDown()
        }
    }

    private class FakeHandle(val from: String, val name: String, val size: Long) : IncomingHandle {
        val bytes = ByteArrayOutputStream()

        @Volatile var aborted = false

        @Volatile var committed = false

        override fun write(data: ByteArray, off: Int, len: Int) {
            bytes.write(data, off, len)
        }

        override fun commit(expectedSha256: String?): StoredFile {
            val data = bytes.toByteArray()
            if (data.size.toLong() != size) throw LinkFileException("size_mismatch", "size mismatch")
            val sha = LinkCrypto.sha256Hex(data)
            if (expectedSha256 != null && sha != expectedSha256) throw LinkFileException("hash_mismatch", "hash mismatch")
            committed = true
            return StoredFile(name, size, sha, null)
        }

        override fun abort() {
            aborted = true
        }
    }

    private class FakeInbox : LinkInbox {
        val texts = CopyOnWriteArrayList<Pair<String, String>>()
        val handles = CopyOnWriteArrayList<FakeHandle>()

        override fun beginIncoming(from: String, name: String, size: Long): IncomingHandle =
            FakeHandle(from, name, size).also { handles.add(it) }

        override fun saveText(text: String, from: String): Boolean {
            texts.add(text to from)
            return true
        }
    }

    private class FakeEvents : SessionEvents {
        val closed = CountDownLatch(1)
        val outgoingDone = CountDownLatch(1)
        val outgoingFailed = CountDownLatch(1)
        val incomingFile = CountDownLatch(1)
        val progress = CopyOnWriteArrayList<Pair<Long, Long>>()

        @Volatile var closedReason: String? = "unset"

        @Volatile var doneName: String? = null

        @Volatile var doneSha: String? = null

        @Volatile var failReason: String? = null

        @Volatile var stored: StoredFile? = null

        @Volatile var started: String? = null

        override fun onIncomingProgress(name: String, received: Long, size: Long) {
            progress.add(received to size)
        }

        override fun onIncomingFile(file: StoredFile) {
            stored = file
            incomingFile.countDown()
        }

        override fun onOutgoingStarted(name: String) {
            started = name
        }

        override fun onOutgoingDone(name: String, sha256: String) {
            doneName = name
            doneSha = sha256
            outgoingDone.countDown()
        }

        override fun onOutgoingFailed(name: String, reason: String) {
            failReason = reason
            outgoingFailed.countDown()
        }

        override fun onClosed(reason: String?) {
            closedReason = reason
            closed.countDown()
        }
    }

    private class Harness(
        val port: Int,
        val outcomeRef: AtomicReference<HandshakeOutcome?>,
        val outcomeLatch: CountDownLatch,
        val sessionRef: AtomicReference<LinkSession?>,
        val sessionReady: CountDownLatch,
        val sessionDone: CountDownLatch,
    ) {
        fun connect(): Socket = Socket(InetAddress.getByName("127.0.0.1"), port).apply {
            soTimeout = 10_000
            tcpNoDelay = true
        }

        fun awaitOutcome(): HandshakeOutcome {
            assertTrue("handshake did not finish", outcomeLatch.await(10, TimeUnit.SECONDS))
            return outcomeRef.get()!!
        }

        fun awaitSession(): LinkSession {
            assertTrue("session did not start", sessionReady.await(10, TimeUnit.SECONDS))
            return sessionRef.get()!!
        }
    }

    private fun startPhone(
        knownPcs: List<PairingRecord> = emptyList(),
        prompt: PairingPrompt = TestPrompt(autoApprove = true),
        storedPairings: MutableList<HelloInfo>? = null,
        inbox: FakeInbox? = null,
        events: FakeEvents? = null,
    ): Harness {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val outcomeRef = AtomicReference<HandshakeOutcome?>(null)
        val outcomeLatch = CountDownLatch(1)
        val sessionRef = AtomicReference<LinkSession?>(null)
        val sessionReady = CountDownLatch(1)
        val sessionDone = CountDownLatch(1)
        Thread({
            try {
                server.accept().use { socket ->
                    socket.soTimeout = 10_000
                    val result = PhoneHandshake.respond(
                        input = socket.getInputStream(),
                        output = socket.getOutputStream(),
                        identity = phoneIdentity,
                        phoneName = "Test Phone",
                        knownPcs = knownPcs,
                        prompt = prompt,
                        storePairing = { pc -> storedPairings?.add(pc) },
                        setReadTimeout = { ms -> runCatching { socket.soTimeout = ms } },
                    )
                    outcomeRef.set(result)
                    outcomeLatch.countDown()
                    if (result is HandshakeOutcome.Session && inbox != null && events != null) {
                        runCatching { socket.soTimeout = 0 }
                        val session = LinkSession(result.stream, inbox, events, "Test Phone", "1.0", result.pc.name)
                        sessionRef.set(session)
                        sessionReady.countDown()
                        session.run()
                        sessionDone.countDown()
                    }
                }
            } catch (e: Exception) {
                outcomeRef.compareAndSet(null, HandshakeOutcome.Refused("test_error", e.toString()))
                outcomeLatch.countDown()
            } finally {
                runCatching { server.close() }
            }
        }, "phone-test").apply { isDaemon = true; start() }
        return Harness(server.localPort, outcomeRef, outcomeLatch, sessionRef, sessionReady, sessionDone)
    }

    private fun helloJson(pcIdentity: IdentityKeys, pcEph: IdentityKeys, pcNonce: ByteArray, pair: Boolean): JSONObject =
        if (pair) {
            // Protocol v2 pairing hello: commitment only, no id/eph/nonce yet.
            JSONObject()
                .put("t", "hello")
                .put("v", LinkLimits.PROTOCOL_VERSION)
                .put("name", "Test PC")
                .put("commit", LinkCrypto.b64(LinkProtocol.commit(pcIdentity.publicKey, pcEph.publicKey, pcNonce)))
                .put("pair", true)
        } else {
            JSONObject()
                .put("t", "hello")
                .put("v", LinkLimits.PROTOCOL_VERSION)
                .put("name", "Test PC")
                .put("id", LinkCrypto.b64(pcIdentity.publicKey))
                .put("eph", LinkCrypto.b64(pcEph.publicKey))
                .put("nonce", LinkCrypto.b64(pcNonce))
                .put("pair", false)
        }

    private fun pcHelloInfo(pcIdentity: IdentityKeys, pcEph: IdentityKeys, pcNonce: ByteArray) =
        HelloInfo("Test PC", pcIdentity.publicKey, pcEph.publicKey, pcNonce)

    /** PC side of the session handshake. */
    private fun openPcSession(socket: Socket, pcNonce: ByteArray = ByteArray(16) { 7 }): LinkSecureStream {
        val pcEph = IdentityKeys.generate()
        LinkProtocol.writeHandshake(socket.getOutputStream(), helloJson(pcIdentity, pcEph, pcNonce, pair = false))
        val phoneHello = LinkProtocol.readHandshake(socket.getInputStream())
        assertEquals("hello", phoneHello.getString("t"))
        val ph = LinkProtocol.parseHelloLike(phoneHello, "hello")
        assertEquals("Test Phone", ph.name)
        assertArrayEquals(phoneIdentity.publicKey, ph.id)
        val keys = LinkProtocol.computeSession(Role.PC, pcIdentity, pcEph, pcHelloInfo(pcIdentity, pcEph, pcNonce), ph)
        val stream = LinkSecureStream(socket.getInputStream(), socket.getOutputStream(), keys.sendKey, keys.recvKey)
        val ready = stream.recv() as SecureFrame.Json
        assertEquals("ready", ready.obj.getString("t"))
        assertEquals(LinkLimits.PROTOCOL_VERSION, ready.obj.getInt("v"))
        stream.sendJson(JSONObject().put("t", "ready").put("v", LinkLimits.PROTOCOL_VERSION))
        return stream
    }

    private fun matchingPairing() = listOf(PairingRecord(pcIdentity.publicKey.copyOf(), "Test PC", 1_767_000_000_000L))

    // ----- pairing ---------------------------------------------------------------------------------

    @Test
    fun pairingHappyPathStoresOnlyAfterPairFinish() {
        val stored = CopyOnWriteArrayList<HelloInfo>()
        val prompt = TestPrompt(autoApprove = true)
        val h = startPhone(prompt = prompt, storedPairings = stored)
        val sock = h.connect()
        val pcEph = IdentityKeys.generate()
        val pcNonce = ByteArray(16) { 1 }
        val out = sock.getOutputStream()
        val input = sock.getInputStream()
        LinkProtocol.writeHandshake(out, helloJson(pcIdentity, pcEph, pcNonce, pair = true))

        val challenge = LinkProtocol.readHandshake(input)
        assertEquals("pair_challenge", challenge.getString("t"))
        val ph = LinkProtocol.parseHelloLike(challenge, "pair_challenge")
        assertArrayEquals(phoneIdentity.publicKey, ph.id)
        val pcInfo = pcHelloInfo(pcIdentity, pcEph, pcNonce)
        LinkProtocol.writeHandshake(out, pcInfo.toRevealJson())
        assertEquals("pair_ready", LinkProtocol.readHandshake(input).getString("t"))
        val keys = LinkProtocol.computePairing(Role.PC, pcIdentity, pcEph, pcInfo, ph)
        // The phone shows the same code the PC computes.
        while (prompt.codes.isEmpty()) Thread.sleep(5)
        assertEquals(keys.sas, prompt.codes[0])

        LinkProtocol.writeHandshake(out, JSONObject().put("t", "pair_proof").put("proof", LinkCrypto.b64(LinkProtocol.pcProof(keys.pairKey))))
        val confirm = LinkProtocol.readHandshake(input)
        assertEquals("pair_confirm", confirm.getString("t"))
        assertArrayEquals(
            LinkProtocol.phoneProof(keys.pairKey),
            LinkCrypto.unb64Exact(confirm.getString("proof"), 32, "proof"),
        )
        // Nothing is stored on the phone before pair_finish.
        assertTrue(stored.isEmpty())
        LinkProtocol.writeHandshake(out, JSONObject().put("t", "pair_finish"))

        val outcome = h.awaitOutcome() as HandshakeOutcome.Paired
        assertEquals("Test PC", outcome.pc.name)
        assertArrayEquals(pcIdentity.publicKey, outcome.pc.id)
        assertEquals(1, stored.size)
        assertArrayEquals(pcIdentity.publicKey, stored[0].id)
        assertEquals(listOf("challenge:false", "verified", "decision:true", "finished:true"), prompt.events.toList())
        sock.close()
    }

    @Test
    fun pairingHelloRevealsNothingBeforeTheChallenge() {
        val stored = CopyOnWriteArrayList<HelloInfo>()
        val prompt = TestPrompt(autoApprove = true)
        val h = startPhone(prompt = prompt, storedPairings = stored)
        val sock = h.connect()
        val pcEph = IdentityKeys.generate()
        val pcNonce = ByteArray(16) { 9 }
        val hello = helloJson(pcIdentity, pcEph, pcNonce, pair = true)
        assertFalse(hello.has("id"))
        assertFalse(hello.has("eph"))
        assertFalse(hello.has("nonce"))
        assertEquals(44, hello.getString("commit").length)
        LinkProtocol.writeHandshake(sock.getOutputStream(), hello)
        val challenge = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("pair_challenge", challenge.getString("t"))
        // Before the PC reveals, the phone has not shown any code.
        Thread.sleep(100)
        assertTrue(prompt.codes.isEmpty())
        sock.close()
    }

    @Test
    fun pairingRefusedByGateSendsErrorWithoutChallengeOrCode() {
        val stored = CopyOnWriteArrayList<HelloInfo>()
        val prompt = TestPrompt(autoApprove = true, refusal = "pairing_not_open")
        val h = startPhone(prompt = prompt, storedPairings = stored)
        val sock = h.connect()
        val pcEph = IdentityKeys.generate()
        val pcNonce = ByteArray(16) { 5 }
        LinkProtocol.writeHandshake(
            sock.getOutputStream(),
            helloJson(pcIdentity, pcEph, pcNonce, pair = true),
        )
        val reply = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("error", reply.getString("t"))
        assertEquals("pairing_not_open", reply.getString("code"))
        val outcome = h.awaitOutcome() as HandshakeOutcome.Refused
        assertEquals("pairing_not_open", outcome.code)
        assertTrue(prompt.codes.isEmpty())
        assertTrue(prompt.events.isEmpty())
        assertTrue(stored.isEmpty())
        sock.close()
    }

    @Test
    fun badCommitIsRejectedBeforeShowingCode() {
        val stored = CopyOnWriteArrayList<HelloInfo>()
        val prompt = TestPrompt(autoApprove = true)
        val h = startPhone(prompt = prompt, storedPairings = stored)
        val sock = h.connect()
        val pcEph = IdentityKeys.generate()
        val pcNonce = ByteArray(16) { 6 }
        val hello = helloJson(pcIdentity, pcEph, pcNonce, pair = true)
        hello.put("commit", LinkCrypto.b64(ByteArray(32) { 9 }))
        LinkProtocol.writeHandshake(sock.getOutputStream(), hello)
        val challenge = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("pair_challenge", challenge.getString("t"))
        LinkProtocol.writeHandshake(sock.getOutputStream(), pcHelloInfo(pcIdentity, pcEph, pcNonce).toRevealJson())
        val reply = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("error", reply.getString("t"))
        assertEquals("bad_commit", reply.getString("code"))
        val outcome = h.awaitOutcome() as HandshakeOutcome.Refused
        assertEquals("bad_commit", outcome.code)
        assertTrue(prompt.codes.isEmpty())
        assertFalse(prompt.events.contains("verified"))
        assertTrue(stored.isEmpty())
        sock.close()
    }

    @Test
    fun protocolV1HelloIsRejected() {
        val prompt = TestPrompt(autoApprove = true)
        val h = startPhone(prompt = prompt)
        val sock = h.connect()
        val old = JSONObject()
            .put("t", "hello")
            .put("v", 1)
            .put("name", "Old PC")
            .put("id", LinkCrypto.b64(pcIdentity.publicKey))
            .put("eph", LinkCrypto.b64(IdentityKeys.generate().publicKey))
            .put("nonce", LinkCrypto.b64(ByteArray(16) { 1 }))
            .put("pair", false)
        LinkProtocol.writeHandshake(sock.getOutputStream(), old)
        val reply = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("error", reply.getString("t"))
        assertEquals("unsupported_version", reply.getString("code"))
        val outcome = h.awaitOutcome() as HandshakeOutcome.Refused
        assertEquals("unsupported_version", outcome.code)
        sock.close()
    }

    @Test
    fun wrongPcProofIsRejectedAndNothingIsStored() {
        val stored = CopyOnWriteArrayList<HelloInfo>()
        val prompt = TestPrompt(autoApprove = true)
        val h = startPhone(prompt = prompt, storedPairings = stored)
        val sock = h.connect()
        val pcEph = IdentityKeys.generate()
        val pcNonce = ByteArray(16) { 2 }
        LinkProtocol.writeHandshake(sock.getOutputStream(), helloJson(pcIdentity, pcEph, pcNonce, pair = true))
        val challenge = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("pair_challenge", challenge.getString("t"))
        LinkProtocol.writeHandshake(sock.getOutputStream(), pcHelloInfo(pcIdentity, pcEph, pcNonce).toRevealJson())
        assertEquals("pair_ready", LinkProtocol.readHandshake(sock.getInputStream()).getString("t"))
        // A proof that does not verify.
        LinkProtocol.writeHandshake(sock.getOutputStream(), JSONObject().put("t", "pair_proof").put("proof", LinkCrypto.b64(ByteArray(32))))
        val reply = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("pair_reject", reply.getString("t"))
        val outcome = h.awaitOutcome() as HandshakeOutcome.Refused
        assertEquals("bad_proof", outcome.code)
        assertTrue(stored.isEmpty())
        assertFalse(prompt.events.contains("verified"))
        assertEquals("finished:false", prompt.events.last())
        sock.close()
    }

    @Test
    fun rejectingAfterProofSendsPairRejectAndStoresNothing() {
        val stored = CopyOnWriteArrayList<HelloInfo>()
        val prompt = TestPrompt(autoApprove = false)
        val h = startPhone(prompt = prompt, storedPairings = stored)
        val sock = h.connect()
        val pcEph = IdentityKeys.generate()
        val pcNonce = ByteArray(16) { 3 }
        LinkProtocol.writeHandshake(sock.getOutputStream(), helloJson(pcIdentity, pcEph, pcNonce, pair = true))
        val challenge = LinkProtocol.readHandshake(sock.getInputStream())
        val ph = LinkProtocol.parseHelloLike(challenge, "pair_challenge")
        val pcInfo = pcHelloInfo(pcIdentity, pcEph, pcNonce)
        LinkProtocol.writeHandshake(sock.getOutputStream(), pcInfo.toRevealJson())
        assertEquals("pair_ready", LinkProtocol.readHandshake(sock.getInputStream()).getString("t"))
        val keys = LinkProtocol.computePairing(Role.PC, pcIdentity, pcEph, pcInfo, ph)
        LinkProtocol.writeHandshake(sock.getOutputStream(), JSONObject().put("t", "pair_proof").put("proof", LinkCrypto.b64(LinkProtocol.pcProof(keys.pairKey))))
        // Wait until the phone verified the PC proof, then the user taps Reject.
        assertTrue(prompt.verified.await(5, TimeUnit.SECONDS))
        prompt.reject()
        val reply = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("pair_reject", reply.getString("t"))
        val outcome = h.awaitOutcome() as HandshakeOutcome.Refused
        assertEquals("pair_rejected", outcome.code)
        assertTrue(stored.isEmpty())
        assertEquals("finished:false", prompt.events.last())
        sock.close()
    }

    @Test
    fun pcCancelBeforeProofIsReported() {
        val prompt = TestPrompt(autoApprove = false)
        val h = startPhone(prompt = prompt)
        val sock = h.connect()
        val pcEph = IdentityKeys.generate()
        LinkProtocol.writeHandshake(sock.getOutputStream(), helloJson(pcIdentity, pcEph, ByteArray(16) { 4 }, pair = true))
        val challenge = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("pair_challenge", challenge.getString("t"))
        LinkProtocol.writeHandshake(sock.getOutputStream(), JSONObject().put("t", "pair_reject"))
        val outcome = h.awaitOutcome() as HandshakeOutcome.Refused
        assertEquals("pair_rejected", outcome.code)
        assertFalse(prompt.events.contains("verified"))
        sock.close()
    }

    @Test
    fun unpairedPcGetsNotPairedErrorWithoutAPrompt() {
        val prompt = TestPrompt(autoApprove = true)
        val h = startPhone(prompt = prompt) // no known PCs
        val sock = h.connect()
        val pcEph = IdentityKeys.generate()
        LinkProtocol.writeHandshake(sock.getOutputStream(), helloJson(pcIdentity, pcEph, ByteArray(16) { 5 }, pair = false))
        val reply = LinkProtocol.readHandshake(sock.getInputStream())
        assertEquals("error", reply.getString("t"))
        assertEquals("not_paired", reply.getString("code"))
        val outcome = h.awaitOutcome() as HandshakeOutcome.Refused
        assertEquals("not_paired", outcome.code)
        assertTrue(prompt.codes.isEmpty())
        sock.close()
    }

    // ----- sessions --------------------------------------------------------------------------------

    @Test
    fun sessionAnswersInfoPingAndStoresTexts() {
        val inbox = FakeInbox()
        val events = FakeEvents()
        val h = startPhone(knownPcs = matchingPairing(), inbox = inbox, events = events)
        val sock = h.connect()
        val pc = openPcSession(sock)
        h.awaitSession()

        pc.sendJson(JSONObject().put("t", "ping").put("n", 42))
        val pong = (pc.recv() as SecureFrame.Json).obj
        assertEquals("pong", pong.getString("t"))
        assertEquals(42, pong.getInt("n"))

        pc.sendJson(JSONObject().put("t", "info"))
        val info = (pc.recv() as SecureFrame.Json).obj
        assertEquals("info_ok", info.getString("t"))
        assertEquals("Test Phone", info.getString("name"))
        assertEquals("android", info.getString("platform"))
        assertEquals("Orbo Link", info.getString("app"))
        assertEquals("1.0", info.getString("version"))

        pc.sendJson(JSONObject().put("t", "text").put("text", "  https://example.com/page "))
        assertEquals("text_ok", (pc.recv() as SecureFrame.Json).obj.getString("t"))
        pc.sendJson(JSONObject().put("t", "text").put("text", "plain note"))
        assertEquals("text_ok", (pc.recv() as SecureFrame.Json).obj.getString("t"))
        assertEquals(2, inbox.texts.size)
        assertEquals("  https://example.com/page " to "Test PC", inbox.texts[0])
        assertTrue(isLinkText(inbox.texts[0].first))
        assertFalse(isLinkText(inbox.texts[1].first))

        pc.sendJson(JSONObject().put("t", "bye"))
        assertTrue(events.closed.await(5, TimeUnit.SECONDS))
        assertNull(events.closedReason)
        sock.close()
        assertTrue(h.sessionDone.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun unknownControlMessageClosesTheSessionWithAnError() {
        val inbox = FakeInbox()
        val events = FakeEvents()
        val h = startPhone(knownPcs = matchingPairing(), inbox = inbox, events = events)
        val sock = h.connect()
        val pc = openPcSession(sock)
        h.awaitSession()
        pc.sendJson(JSONObject().put("t", "nonsense"))
        val reply = (pc.recv() as SecureFrame.Json).obj
        assertEquals("error", reply.getString("t"))
        assertEquals("bad_message", reply.getString("code"))
        assertTrue(events.closed.await(5, TimeUnit.SECONDS))
        assertNotNull(events.closedReason)
        // The phone stops listening to the dead session (the socket may reset).
        runCatching { sock.close() }
    }

    @Test
    fun pcToPhoneFileIsStoredAndVerified() {
        val inbox = FakeInbox()
        val events = FakeEvents()
        val h = startPhone(knownPcs = matchingPairing(), inbox = inbox, events = events)
        val sock = h.connect()
        val pc = openPcSession(sock)
        h.awaitSession()

        val data = ByteArray(150_000) { i -> (i * 7 + i / 256).toByte() }
        val sha = LinkCrypto.sha256Hex(data)
        val id = "0123456789abcdef"
        pc.sendJson(
            JSONObject().put("t", "file_offer").put("id", id).put("name", "C:\\temp\\photo.jpg")
                .put("size", data.size.toLong()).put("sha256", sha),
        )
        val accept = (pc.recv() as SecureFrame.Json).obj
        assertEquals("file_accept", accept.getString("t"))
        assertEquals(id, accept.getString("id"))

        var off = 0
        while (off < data.size) {
            val n = minOf(LinkLimits.CHUNK_SIZE, data.size - off)
            pc.sendChunk(data.copyOfRange(off, off + n))
            off += n
        }
        pc.sendJson(JSONObject().put("t", "file_end").put("id", id))
        val done = (pc.recv() as SecureFrame.Json).obj
        assertEquals("file_done", done.getString("t"))
        assertEquals(id, done.getString("id"))
        assertEquals(sha, done.getString("sha256"))

        assertTrue(events.incomingFile.await(5, TimeUnit.SECONDS))
        assertEquals("photo.jpg", events.stored?.name)
        assertEquals(sha, events.stored?.sha256)
        assertEquals(1, inbox.handles.size)
        assertTrue(inbox.handles[0].committed)
        assertEquals("Test PC", inbox.handles[0].from)
        assertArrayEquals(data, inbox.handles[0].bytes.toByteArray())
        assertTrue(events.progress.isNotEmpty())

        pc.sendJson(JSONObject().put("t", "bye"))
        assertTrue(events.closed.await(5, TimeUnit.SECONDS))
        sock.close()
    }

    @Test
    fun wrongHashOfferGetsFileErrorAndNoIncomingEvent() {
        val inbox = FakeInbox()
        val events = FakeEvents()
        val h = startPhone(knownPcs = matchingPairing(), inbox = inbox, events = events)
        val sock = h.connect()
        val pc = openPcSession(sock)
        h.awaitSession()
        val data = "hello".toByteArray()
        val id = "aaaaaaaaaaaaaaaa"
        pc.sendJson(
            JSONObject().put("t", "file_offer").put("id", id).put("name", "a.txt")
                .put("size", data.size.toLong()).put("sha256", LinkCrypto.sha256Hex("other".toByteArray())),
        )
        assertEquals("file_accept", (pc.recv() as SecureFrame.Json).obj.getString("t"))
        pc.sendChunk(data)
        pc.sendJson(JSONObject().put("t", "file_end").put("id", id))
        val err = (pc.recv() as SecureFrame.Json).obj
        assertEquals("file_error", err.getString("t"))
        assertEquals("hash_mismatch", err.getString("reason"))
        assertFalse(inbox.handles[0].committed)
        assertFalse(events.incomingFile.await(200, TimeUnit.MILLISECONDS))
        pc.sendJson(JSONObject().put("t", "bye"))
        assertTrue(events.closed.await(5, TimeUnit.SECONDS))
        sock.close()
    }

    @Test
    fun offerWhileBusyIsRejectedAndBadNamesAreRejected() {
        val inbox = FakeInbox()
        val events = FakeEvents()
        val h = startPhone(knownPcs = matchingPairing(), inbox = inbox, events = events)
        val sock = h.connect()
        val pc = openPcSession(sock)
        h.awaitSession()

        // Bad names are rejected before anything is allocated.
        for ((i, badName) in listOf("..", "dir/..", "   ", "..\\..").withIndex()) {
            val badId = "%016x".format(i + 1)
            pc.sendJson(JSONObject().put("t", "file_offer").put("id", badId).put("name", badName).put("size", 1).put("sha256", JSONObject.NULL))
            val rej = (pc.recv() as SecureFrame.Json).obj
            assertEquals("file_reject", rej.getString("t"))
            assertEquals(badId, rej.getString("id"))
            assertEquals("bad_name", rej.getString("reason"))
        }
        // Too large.
        pc.sendJson(JSONObject().put("t", "file_offer").put("id", "00000000000000aa").put("name", "big.bin").put("size", LinkLimits.MAX_FILE_BYTES + 1).put("sha256", JSONObject.NULL))
        assertEquals("too_large", (pc.recv() as SecureFrame.Json).obj.getString("reason"))
        assertTrue(inbox.handles.isEmpty())

        // First offer is accepted; a second offer meanwhile is answered busy.
        val data = ByteArray(10) { it.toByte() }
        val id1 = "00000000000000b1"
        val id2 = "00000000000000b2"
        pc.sendJson(JSONObject().put("t", "file_offer").put("id", id1).put("name", "one.bin").put("size", data.size.toLong()).put("sha256", LinkCrypto.sha256Hex(data)))
        assertEquals("file_accept", (pc.recv() as SecureFrame.Json).obj.getString("t"))
        pc.sendJson(JSONObject().put("t", "file_offer").put("id", id2).put("name", "two.bin").put("size", 1).put("sha256", LinkCrypto.sha256Hex(byteArrayOf(1))))
        val busy = (pc.recv() as SecureFrame.Json).obj
        assertEquals("file_reject", busy.getString("t"))
        assertEquals(id2, busy.getString("id"))
        assertEquals("busy", busy.getString("reason"))
        // The first transfer still completes.
        pc.sendChunk(data)
        pc.sendJson(JSONObject().put("t", "file_end").put("id", id1))
        val done = (pc.recv() as SecureFrame.Json).obj
        assertEquals("file_done", done.getString("t"))
        assertEquals(id1, done.getString("id"))
        assertTrue(events.incomingFile.await(5, TimeUnit.SECONDS))
        assertEquals("one.bin", events.stored?.name)
        pc.sendJson(JSONObject().put("t", "bye"))
        assertTrue(events.closed.await(5, TimeUnit.SECONDS))
        sock.close()
    }

    @Test
    fun phoneSendsAFileToThePc() {
        val inbox = FakeInbox()
        val events = FakeEvents()
        val h = startPhone(knownPcs = matchingPairing(), inbox = inbox, events = events)
        val sock = h.connect()
        val pc = openPcSession(sock)
        val session = h.awaitSession()

        val data = ByteArray(140_000) { i -> (i * 13 + 5).toByte() }
        val sha = LinkCrypto.sha256Hex(data)
        val id = session.offerOutgoing("holiday photo.jpg", data.size.toLong(), sha) { ByteArrayInputStream(data) }
        assertEquals(16, id.length)

        val offer = (pc.recv() as SecureFrame.Json).obj
        assertEquals("file_offer", offer.getString("t"))
        assertEquals(id, offer.getString("id"))
        assertEquals("holiday photo.jpg", offer.getString("name"))
        assertEquals(data.size.toLong(), offer.getLong("size"))
        assertEquals(sha, offer.getString("sha256"))
        pc.sendJson(JSONObject().put("t", "file_accept").put("id", id))

        val out = ByteArrayOutputStream()
        while (true) {
            when (val frame = pc.recv()) {
                is SecureFrame.Chunk -> out.write(frame.data)
                is SecureFrame.Json -> {
                    assertEquals("file_end", frame.obj.getString("t"))
                    assertEquals(id, frame.obj.getString("id"))
                    break
                }
            }
        }
        assertArrayEquals(data, out.toByteArray())
        pc.sendJson(JSONObject().put("t", "file_done").put("id", id).put("sha256", sha))
        assertTrue(events.outgoingDone.await(5, TimeUnit.SECONDS))
        assertEquals("holiday photo.jpg", events.doneName)
        assertEquals(sha, events.doneSha)
        assertEquals("holiday photo.jpg", events.started)

        pc.sendJson(JSONObject().put("t", "bye"))
        assertTrue(events.closed.await(5, TimeUnit.SECONDS))
        sock.close()
    }

    @Test
    fun phoneOutgoingRejectionAndBusyAreReported() {
        val inbox = FakeInbox()
        val events = FakeEvents()
        val h = startPhone(knownPcs = matchingPairing(), inbox = inbox, events = events)
        val sock = h.connect()
        val pc = openPcSession(sock)
        val session = h.awaitSession()

        val data = "abc".toByteArray()
        val sha = LinkCrypto.sha256Hex(data)
        val id = session.offerOutgoing("a.txt", data.size.toLong(), sha) { ByteArrayInputStream(data) }
        // A second outgoing offer while the first is pending is refused locally.
        val busy = runCatching { session.offerOutgoing("b.txt", 1, sha) { ByteArrayInputStream(byteArrayOf(1)) } }.exceptionOrNull()
        assertTrue(busy is LinkProtocolException)
        assertEquals("busy", (busy as LinkProtocolException).code)

        val offer = (pc.recv() as SecureFrame.Json).obj
        assertEquals(id, offer.getString("id"))
        pc.sendJson(JSONObject().put("t", "file_reject").put("id", id).put("reason", "busy"))
        assertTrue(events.outgoingFailed.await(5, TimeUnit.SECONDS))
        assertEquals("busy", events.failReason)

        // A later offer works again.
        val id2 = session.offerOutgoing("c.txt", data.size.toLong(), sha) { ByteArrayInputStream(data) }
        val offer2 = (pc.recv() as SecureFrame.Json).obj
        assertEquals("c.txt", offer2.getString("name"))
        pc.sendJson(JSONObject().put("t", "file_reject").put("id", id2).put("reason", "too_large"))
        Thread.sleep(50)
        assertEquals("too_large", events.failReason)

        pc.sendJson(JSONObject().put("t", "bye"))
        assertTrue(events.closed.await(5, TimeUnit.SECONDS))
        sock.close()
    }
}
