package org.orbo.link.link

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Result of the phone side of one incoming connection's handshake. */
sealed class HandshakeOutcome {
    /** Authenticated session with a paired PC. */
    class Session(val pc: HelloInfo, val pairing: PairingRecord, val stream: LinkSecureStream) : HandshakeOutcome()

    /** Pairing completed and stored. The connection is finished. */
    class Paired(val pc: HelloInfo) : HandshakeOutcome()

    /** Handshake declined or failed; the connection should be closed. */
    class Refused(val code: String, val message: String) : HandshakeOutcome()
}

/**
 * UI side of a pairing request. [onChallenge] and [onProofVerified] may be
 * called from a background thread; [awaitDecision] blocks that thread until
 * the user taps Approve/Reject, the request is cancelled, or the timeout
 * passes.
 */
interface PairingPrompt {
    fun onChallenge(pc: HelloInfo, code: String, alreadyPaired: Boolean)
    fun onProofVerified()

    /** Returns true to approve. False on reject, cancel or timeout. */
    fun awaitDecision(timeoutMs: Long): Boolean

    /** The flow ended; [stored] is true only when the pairing was saved. */
    fun onFinished(stored: Boolean, message: String?)
}

object PhoneHandshake {
    const val PAIR_PROMPT_TIMEOUT_MS = 120_000L
    const val PAIR_PROOF_TIMEOUT_MS = 130_000
    const val PAIR_FINISH_TIMEOUT_MS = 10_000

    /**
     * Runs the phone side of the handshake on [input]/[output]: reads the
     * PC's `hello` and either runs pairing (when `pair` is true) or opens an
     * encrypted session with a known PC.
     */
    fun respond(
        input: InputStream,
        output: OutputStream,
        identity: IdentityKeys,
        phoneName: String,
        knownPcs: List<PairingRecord>,
        prompt: PairingPrompt,
        storePairing: (HelloInfo) -> Unit,
        setReadTimeout: (Int) -> Unit = {},
    ): HandshakeOutcome {
        val first = try {
            LinkProtocol.readHandshake(input)
        } catch (e: LinkProtocolException) {
            trySendHandshake(output, LinkProtocol.errorJson(e.code, e.message ?: "bad handshake"))
            return HandshakeOutcome.Refused(e.code, e.message ?: "bad handshake")
        } catch (e: IOException) {
            return HandshakeOutcome.Refused("io_error", e.message ?: "connection closed")
        }

        val type = first.optString("t", "")
        if (type != "hello") {
            val message = "expected hello"
            trySendHandshake(output, LinkProtocol.errorJson("bad_message", message))
            return HandshakeOutcome.Refused("bad_message", message)
        }
        val pc = try {
            LinkProtocol.parseHelloLike(first, "hello")
        } catch (e: LinkProtocolException) {
            trySendHandshake(output, LinkProtocol.errorJson(e.code, e.message ?: "bad hello"))
            return HandshakeOutcome.Refused(e.code, e.message ?: "bad hello")
        }
        val wantsPair = first.optBoolean("pair", false)
        val name = LinkProtocol.sanitizeName(phoneName).ifEmpty { "Phone" }
        return if (wantsPair) {
            pair(input, output, identity, name, pc, knownPcs, prompt, storePairing, setReadTimeout)
        } else {
            session(input, output, identity, name, pc, knownPcs)
        }
    }

    private fun pair(
        input: InputStream,
        output: OutputStream,
        identity: IdentityKeys,
        phoneName: String,
        pc: HelloInfo,
        knownPcs: List<PairingRecord>,
        prompt: PairingPrompt,
        storePairing: (HelloInfo) -> Unit,
        setReadTimeout: (Int) -> Unit,
    ): HandshakeOutcome {
        val eph = IdentityKeys.generate()
        val ph = HelloInfo(phoneName, identity.publicKey, eph.publicKey, LinkCrypto.randomBytes(16))
        val alreadyPaired = knownPcs.any { LinkCrypto.constantTimeEquals(it.publicKey, pc.id) }
        val keys = LinkProtocol.computePairing(Role.PHONE, identity, eph, pc, ph)
        try {
            LinkProtocol.writeHandshake(output, ph.toChallengeJson())
        } catch (e: IOException) {
            prompt.onFinished(false, "Connection lost")
            return HandshakeOutcome.Refused("io_error", e.message ?: "connection lost")
        }
        prompt.onChallenge(pc, keys.sas, alreadyPaired)

        // The PC user types the code shown above; give them up to 120 s.
        setReadTimeout(PAIR_PROOF_TIMEOUT_MS)
        val second = try {
            LinkProtocol.readHandshake(input)
        } catch (e: Exception) {
            val message = if (e is java.net.SocketTimeoutException) "Timed out waiting for the PC" else "Connection lost"
            prompt.onFinished(false, message)
            return HandshakeOutcome.Refused(if (e is java.net.SocketTimeoutException) "timeout" else "io_error", message)
        }
        when (second.optString("t", "")) {
            "pair_proof" -> {
                val proof = try {
                    LinkProtocol.b64DecodeExact(second.opt("proof"), 32, "proof")
                } catch (e: LinkProtocolException) {
                    trySendHandshake(output, JSONObject().put("t", "pair_reject"))
                    prompt.onFinished(false, "The PC sent an invalid confirmation")
                    return HandshakeOutcome.Refused("bad_message", "invalid pair_proof")
                }
                if (!LinkCrypto.constantTimeEquals(proof, LinkProtocol.pcProof(keys.pairKey))) {
                    trySendHandshake(output, JSONObject().put("t", "pair_reject"))
                    prompt.onFinished(false, "The PC could not confirm the code")
                    return HandshakeOutcome.Refused("bad_proof", "pairing proof did not verify")
                }
            }
            "pair_reject" -> {
                prompt.onFinished(false, "The PC cancelled pairing")
                return HandshakeOutcome.Refused("pair_rejected", "pairing rejected on the PC")
            }
            "error" -> {
                val code = second.optString("code", "error")
                val message = second.optString("message", "The PC reported an error")
                prompt.onFinished(false, message)
                return HandshakeOutcome.Refused(code, message)
            }
            else -> {
                trySendHandshake(output, LinkProtocol.errorJson("bad_message", "expected pair_proof"))
                prompt.onFinished(false, "Unexpected message from the PC")
                return HandshakeOutcome.Refused("bad_message", "expected pair_proof")
            }
        }

        prompt.onProofVerified()
        val approved = prompt.awaitDecision(PAIR_PROMPT_TIMEOUT_MS)
        if (!approved) {
            trySendHandshake(output, JSONObject().put("t", "pair_reject"))
            prompt.onFinished(false, "Pairing rejected")
            return HandshakeOutcome.Refused("pair_rejected", "pairing rejected on the phone")
        }
        try {
            LinkProtocol.writeHandshake(
                output,
                JSONObject().put("t", "pair_confirm").put("proof", LinkCrypto.b64(LinkProtocol.phoneProof(keys.pairKey))),
            )
        } catch (e: IOException) {
            prompt.onFinished(false, "Connection lost")
            return HandshakeOutcome.Refused("io_error", e.message ?: "connection lost")
        }

        setReadTimeout(PAIR_FINISH_TIMEOUT_MS)
        val third = try {
            LinkProtocol.readHandshake(input)
        } catch (e: Exception) {
            prompt.onFinished(false, "The PC did not finish pairing")
            return HandshakeOutcome.Refused("timeout", "no pair_finish from the PC")
        }
        if (third.optString("t", "") != "pair_finish") {
            prompt.onFinished(false, "Pairing was not finished by the PC")
            return HandshakeOutcome.Refused("bad_message", "expected pair_finish")
        }
        // Store only after pair_finish, so a PC that never confirmed leaves no record.
        storePairing(pc)
        prompt.onFinished(true, null)
        return HandshakeOutcome.Paired(pc)
    }

    private fun session(
        input: InputStream,
        output: OutputStream,
        identity: IdentityKeys,
        phoneName: String,
        pc: HelloInfo,
        knownPcs: List<PairingRecord>,
    ): HandshakeOutcome {
        val pairing = knownPcs.firstOrNull { LinkCrypto.constantTimeEquals(it.publicKey, pc.id) }
        if (pairing == null) {
            val message = "Run orbo-link pair on the PC."
            trySendHandshake(output, LinkProtocol.errorJson("not_paired", message))
            return HandshakeOutcome.Refused("not_paired", message)
        }
        val eph = IdentityKeys.generate()
        val ph = HelloInfo(phoneName, identity.publicKey, eph.publicKey, LinkCrypto.randomBytes(16))
        val keys = LinkProtocol.computeSession(Role.PHONE, identity, eph, pc, ph)
        val stream = LinkSecureStream(input, output, keys.sendKey, keys.recvKey)
        try {
            LinkProtocol.writeHandshake(output, ph.toHelloJson(false))
            stream.sendJson(JSONObject().put("t", "ready").put("v", LinkProtocol.PROTOCOL_VERSION))
            when (val first = stream.recv()) {
                is SecureFrame.Chunk -> {
                    trySendHandshake(output, LinkProtocol.errorJson("bad_message", "expected ready"))
                    return HandshakeOutcome.Refused("bad_message", "expected ready")
                }
                is SecureFrame.Json -> {
                    when (first.obj.optString("t", "")) {
                        "ready" -> {
                            val v = first.obj.optInt("v", -1)
                            if (v != LinkProtocol.PROTOCOL_VERSION) {
                                return HandshakeOutcome.Refused("unsupported_version", "Unsupported protocol version $v")
                            }
                            return HandshakeOutcome.Session(pc, pairing, stream)
                        }
                        "error" -> {
                            val code = first.obj.optString("code", "error")
                            val message = first.obj.optString("message", "The PC reported an error")
                            return HandshakeOutcome.Refused(code, message)
                        }
                        else -> {
                            trySendHandshake(output, LinkProtocol.errorJson("bad_message", "expected ready"))
                            return HandshakeOutcome.Refused("bad_message", "expected ready")
                        }
                    }
                }
            }
        } catch (e: IOException) {
            return HandshakeOutcome.Refused("io_error", e.message ?: "connection lost")
        }
    }

    private fun trySendHandshake(output: OutputStream, obj: JSONObject) {
        try {
            LinkProtocol.writeHandshake(output, obj)
        } catch (_: IOException) {
            // The peer may already be gone; there is nobody left to tell.
        }
    }
}
