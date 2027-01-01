package org.orbo.link.link

import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class LinkProtocolException(val code: String, message: String, cause: Throwable? = null) : IOException(message, cause)

enum class Role { PC, PHONE }

/** Long-term identity or per-connection ephemeral X25519 keypair. */
class IdentityKeys(val secret: ByteArray, val publicKey: ByteArray) {
    init {
        require(secret.size == 32) { "identity secret must be 32 bytes" }
        require(publicKey.size == 32) { "identity public key must be 32 bytes" }
    }

    val deviceId: String get() = LinkCrypto.deviceId(publicKey)

    private fun privateKey(): X25519PrivateKeyParameters = LinkCrypto.x25519Private(secret)

    fun agree(peerPublic: ByteArray): ByteArray = LinkCrypto.agree(privateKey(), peerPublic)

    fun secretCopy(): ByteArray = secret.copyOf()

    fun publicCopy(): ByteArray = publicKey.copyOf()

    override fun toString(): String = "IdentityKeys(${deviceId})"

    companion object {
        fun generate(): IdentityKeys {
            val (priv, pub) = LinkCrypto.generateX25519()
            return IdentityKeys(priv.encoded, pub.encoded)
        }

        fun fromSecret(secret: ByteArray): IdentityKeys {
            val priv = LinkCrypto.x25519Private(secret)
            return IdentityKeys(secret.copyOf(), priv.generatePublicKey().encoded)
        }
    }
}

/** Parsed hello / pair_challenge fields. */
class HelloInfo(
    val name: String,
    val id: ByteArray,
    val eph: ByteArray,
    val nonce: ByteArray,
) {
    val deviceId: String get() = LinkCrypto.deviceId(id)

    fun toJson(pair: Boolean = false): JSONObject = JSONObject()
        .put("v", LinkLimits.PROTOCOL_VERSION)
        .put("name", name)
        .put("id", LinkCrypto.b64(id))
        .put("eph", LinkCrypto.b64(eph))
        .put("nonce", LinkCrypto.b64(nonce))
        .put("pair", pair)

    fun toHelloJson(pair: Boolean = false): JSONObject = toJson(pair).put("t", "hello")

    fun toChallengeJson(): JSONObject = toJson(false).put("t", "pair_challenge")

    /** Protocol v2 `reveal`: opens the commitment sent in the pairing `hello`. */
    fun toRevealJson(): JSONObject = JSONObject()
        .put("t", "reveal")
        .put("id", LinkCrypto.b64(id))
        .put("eph", LinkCrypto.b64(eph))
        .put("nonce", LinkCrypto.b64(nonce))

    fun sameKeys(other: HelloInfo): Boolean =
        LinkCrypto.constantTimeEquals(id, other.id) &&
            LinkCrypto.constantTimeEquals(eph, other.eph) &&
            LinkCrypto.constantTimeEquals(nonce, other.nonce)
}

/** Parsed `reveal` fields (protocol v2 pairing). */
class RevealInfo(val id: ByteArray, val eph: ByteArray, val nonce: ByteArray)

/** Parsed `hello`: either a session hello (full fields) or a pairing hello (commitment only). */
class HelloEnvelope(val name: String, val pair: Boolean, val commit: ByteArray?, val info: HelloInfo?)

class PairingKeys(val sas: String, val pairKey: ByteArray)

class SessionKeys(val sendKey: ByteArray, val recvKey: ByteArray)

class PairingRecord(val publicKey: ByteArray, val name: String, val dateAdded: Long)

sealed class SecureFrame {
    class Json(val obj: JSONObject) : SecureFrame()
    class Chunk(val data: ByteArray) : SecureFrame()
}

object LinkProtocol {
    const val PROTOCOL_VERSION = LinkLimits.PROTOCOL_VERSION
    const val MAX_NAME_CHARS = 64
    const val MAX_LAN_LABEL_BYTES = 63
    val PAIR_LABEL = "orbo-link/v2 pair".toByteArray(Charsets.UTF_8)
    val SESSION_LABEL = "orbo-link/v2 session".toByteArray(Charsets.UTF_8)
    val SAS_LABEL = "orbo-link/v2 sas".toByteArray(Charsets.UTF_8)
    val PAIR_KEY_INFO = "orbo-link/v2 pair-key".toByteArray(Charsets.UTF_8)
    val KEY_PC_TO_PHONE = "orbo-link/v2 key pc->phone".toByteArray(Charsets.UTF_8)
    val KEY_PHONE_TO_PC = "orbo-link/v2 key phone->pc".toByteArray(Charsets.UTF_8)
    val COMMIT_LABEL = "orbo-link/v2 commit".toByteArray(Charsets.UTF_8)
    val PROOF_PC = "pc-confirm".toByteArray(Charsets.UTF_8)
    val PROOF_PHONE = "phone-approve".toByteArray(Charsets.UTF_8)
    val AEAD_AAD = LinkCrypto.LABEL_BYTES

    /** Strip control characters, trim and cap at 64 code points (same as the Rust side). */
    fun sanitizeName(raw: String): String = truncateCodePoints(stripControls(raw).trim(), MAX_NAME_CHARS).trim()

    /**
     * DNS-SD instance label advertised over NSD: "Orbo Link <phone name>",
     * stripped of control characters and capped at 63 UTF-8 bytes (one DNS
     * label) without splitting a code point.
     */
    fun lanServiceLabel(rawName: String): String {
        val clean = sanitizeName(rawName).ifEmpty { "Phone" }
        val full = "Orbo Link $clean"
        val out = StringBuilder()
        var bytes = 0
        for (cp in full.codePoints().toArray()) {
            val s = String(Character.toChars(cp))
            val size = s.toByteArray(Charsets.UTF_8).size
            if (bytes + size > MAX_LAN_LABEL_BYTES) break
            out.append(s)
            bytes += size
        }
        return out.toString().trimEnd().ifEmpty { "Orbo Link" }
    }

    /**
     * Receiver-side file name rule: keep the final path component (both `/`
     * and `\` separate), strip control characters, trim, reject empty, `.`
     * and `..`, cap at 200 code points. Returns null when the name is unusable.
     */
    fun sanitizeFileName(raw: String): String? {
        val base = raw.substring(raw.lastIndexOfAny(charArrayOf('/', '\\')) + 1)
        val cleaned = truncateCodePoints(stripControls(base).trim(), LinkLimits.MAX_FILE_NAME_CHARS).trim()
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return null
        return cleaned
    }

    fun stripControls(raw: String): String = buildString(raw.length) {
        for (c in raw) {
            if (!c.isISOControl()) append(c)
        }
    }

    fun truncateCodePoints(text: String, max: Int): String {
        val cps = text.codePoints().toArray()
        if (cps.size <= max) return text
        val sb = StringBuilder()
        for (i in 0 until max) sb.appendCodePoint(cps[i])
        return sb.toString()
    }

    fun b64DecodeExact(text: Any?, size: Int, what: String): ByteArray =
        try {
            LinkCrypto.unb64Exact(text as? String ?: throw LinkCryptoException("missing $what"), size, what)
        } catch (e: LinkCryptoException) {
            throw LinkProtocolException("bad_message", e.message ?: "invalid $what", e)
        }

    /**
     * Parses a `hello`. Session hellos (`pair` absent/false) carry id/eph/nonce;
     * pairing hellos (`pair` true) carry only `commit`, a 32-byte hash binding
     * the PC's identity key, ephemeral key and nonce.
     */
    fun parseHello(obj: JSONObject): HelloEnvelope {
        val t = obj.optString("t", "")
        if (t != "hello") throw LinkProtocolException("bad_message", "expected hello")
        val v = obj.optInt("v", -1)
        if (v != PROTOCOL_VERSION) throw LinkProtocolException("unsupported_version", "unsupported protocol version $v")
        val name = sanitizeName(obj.optString("name", ""))
        if (name.isEmpty()) throw LinkProtocolException("bad_message", "empty device name")
        val pairValue = obj.opt("pair")
        if (pairValue != null && pairValue !is Boolean) {
            throw LinkProtocolException("bad_message", "invalid pair flag")
        }
        val pair = pairValue == true
        return if (pair) {
            val commit = b64DecodeExact(obj.opt("commit"), 32, "commit")
            HelloEnvelope(name, true, commit, null)
        } else {
            val info = HelloInfo(
                name = name,
                id = b64DecodeExact(obj.opt("id"), 32, "identity key"),
                eph = b64DecodeExact(obj.opt("eph"), 32, "ephemeral key"),
                nonce = b64DecodeExact(obj.opt("nonce"), 16, "nonce"),
            )
            HelloEnvelope(name, false, null, info)
        }
    }

    fun parseReveal(obj: JSONObject): RevealInfo {
        val t = obj.optString("t", "")
        if (t != "reveal") throw LinkProtocolException("bad_message", "expected reveal")
        return RevealInfo(
            id = b64DecodeExact(obj.opt("id"), 32, "identity key"),
            eph = b64DecodeExact(obj.opt("eph"), 32, "ephemeral key"),
            nonce = b64DecodeExact(obj.opt("nonce"), 16, "nonce"),
        )
    }

    /** SHA-256("orbo-link/v2 commit" ‖ id ‖ eph ‖ nonce). */
    fun commit(id: ByteArray, eph: ByteArray, nonce: ByteArray): ByteArray {
        require(id.size == 32 && eph.size == 32 && nonce.size == 16) { "invalid commit fields" }
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update(COMMIT_LABEL)
        md.update(id)
        md.update(eph)
        md.update(nonce)
        return md.digest()
    }

    /** Constant-time check of the pairing commitment against the revealed fields. */
    fun verifyCommit(commit: ByteArray, info: HelloInfo): Boolean =
        commit.size == 32 && LinkCrypto.constantTimeEquals(commit, commit(info.id, info.eph, info.nonce))

    fun parseHelloLike(obj: JSONObject, expectedType: String): HelloInfo {
        val t = obj.optString("t", "")
        if (t != expectedType) throw LinkProtocolException("bad_message", "expected $expectedType")
        val v = obj.optInt("v", -1)
        if (v != PROTOCOL_VERSION) throw LinkProtocolException("unsupported_version", "unsupported protocol version $v")
        val name = sanitizeName(obj.optString("name", ""))
        if (name.isEmpty()) throw LinkProtocolException("bad_message", "empty device name")
        return HelloInfo(
            name = name,
            id = b64DecodeExact(obj.opt("id"), 32, "identity key"),
            eph = b64DecodeExact(obj.opt("eph"), 32, "ephemeral key"),
            nonce = b64DecodeExact(obj.opt("nonce"), 16, "nonce"),
        )
    }

    fun transcript(label: ByteArray, pc: HelloInfo, ph: HelloInfo): ByteArray {
        val out = ByteArray(label.size + 32 + 32 + 32 + 32 + 16 + 16)
        var pos = 0
        fun put(bytes: ByteArray) {
            System.arraycopy(bytes, 0, out, pos, bytes.size)
            pos += bytes.size
        }
        put(label)
        put(pc.id)
        put(ph.id)
        put(pc.eph)
        put(ph.eph)
        put(pc.nonce)
        put(ph.nonce)
        return out
    }

    /** 6-digit short authentication code from a transcript, formatted "XXX XXX". */
    fun sasCode(transcript: ByteArray): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        md.update(SAS_LABEL)
        md.update(transcript)
        val d = md.digest()
        val n = (((d[0].toLong() and 0xff) shl 24) or ((d[1].toLong() and 0xff) shl 16) or
            ((d[2].toLong() and 0xff) shl 8) or (d[3].toLong() and 0xff)) % 1_000_000L
        return "%03d %03d".format(n / 1000, n % 1000)
    }

    fun sasDigits(code: String): String = code.filter { it in '0'..'9' }

    private fun ikm(eph: ByteArray, stat: ByteArray): ByteArray = eph + stat

    fun computePairing(
        role: Role,
        myStatic: IdentityKeys,
        myEph: IdentityKeys,
        pc: HelloInfo,
        ph: HelloInfo,
    ): PairingKeys {
        val peerStatic = if (role == Role.PC) ph.id else pc.id
        val peerEph = if (role == Role.PC) ph.eph else pc.eph
        val s = myStatic.agree(peerStatic)
        val e = myEph.agree(peerEph)
        val t = transcript(PAIR_LABEL, pc, ph)
        val pairKey = LinkCrypto.hkdfSha256(t, ikm(e, s), PAIR_KEY_INFO, 32)
        return PairingKeys(sasCode(t), pairKey)
    }

    fun pcProof(pairKey: ByteArray): ByteArray = LinkCrypto.hmacSha256(pairKey, PROOF_PC)

    fun phoneProof(pairKey: ByteArray): ByteArray = LinkCrypto.hmacSha256(pairKey, PROOF_PHONE)

    fun computeSession(
        role: Role,
        myStatic: IdentityKeys,
        myEph: IdentityKeys,
        pc: HelloInfo,
        ph: HelloInfo,
    ): SessionKeys {
        val peerStatic = if (role == Role.PC) ph.id else pc.id
        val peerEph = if (role == Role.PC) ph.eph else pc.eph
        val s = myStatic.agree(peerStatic)
        val e = myEph.agree(peerEph)
        val t = transcript(SESSION_LABEL, pc, ph)
        val pcToPhone = LinkCrypto.hkdfSha256(t, ikm(e, s), KEY_PC_TO_PHONE, 32)
        val phoneToPc = LinkCrypto.hkdfSha256(t, ikm(e, s), KEY_PHONE_TO_PC, 32)
        return if (role == Role.PC) {
            SessionKeys(pcToPhone, phoneToPc)
        } else {
            SessionKeys(phoneToPc, pcToPhone)
        }
    }

    fun writeHandshake(out: OutputStream, obj: JSONObject) {
        writeFrame(out, obj.toString().toByteArray(Charsets.UTF_8))
    }

    fun readHandshake(input: InputStream): JSONObject {
        val bytes = readFrame(input, LinkLimits.MAX_HANDSHAKE_FRAME)
        return try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            throw LinkProtocolException("bad_message", "invalid handshake JSON", e)
        }
    }

    fun errorJson(code: String, message: String): JSONObject =
        JSONObject().put("t", "error").put("code", code).put("message", message)
}

/**
 * Encrypts and decrypts frames over a byte stream after the session
 * handshake. Sends are serialized; receives must come from one thread.
 */
class LinkSecureStream(
    private val input: InputStream,
    private val output: OutputStream,
    private val sendKey: ByteArray,
    private val recvKey: ByteArray,
) {
    private var sendCounter = 0L
    private var recvCounter = 0L
    private val sendLock = Any()

    private fun seal(plain: ByteArray): ByteArray {
        if (plain.isEmpty() || plain.size > LinkLimits.MAX_PLAINTEXT) {
            throw LinkProtocolException("bad_message", "frame exceeds size limit")
        }
        val nonce = LinkCrypto.counterNonce(sendCounter)
        sendCounter++
        if (sendCounter < 0) throw LinkCryptoException("nonce counter exhausted")
        return LinkCrypto.aeadSeal(sendKey, nonce, plain, LinkProtocol.AEAD_AAD)
    }

    fun sendJson(msg: JSONObject) {
        val json = msg.toString().toByteArray(Charsets.UTF_8)
        if (json.size + 1 > LinkLimits.MAX_PLAINTEXT) {
            throw LinkProtocolException("bad_message", "control message too large")
        }
        val plain = ByteArray(1 + json.size)
        plain[0] = LinkLimits.KIND_JSON.toByte()
        System.arraycopy(json, 0, plain, 1, json.size)
        synchronized(sendLock) {
            writeFrame(output, seal(plain))
        }
    }

    fun sendChunk(data: ByteArray) {
        if (data.isEmpty() || data.size > LinkLimits.CHUNK_SIZE) {
            throw LinkProtocolException("bad_message", "invalid chunk size")
        }
        val plain = ByteArray(1 + data.size)
        plain[0] = LinkLimits.KIND_CHUNK.toByte()
        System.arraycopy(data, 0, plain, 1, data.size)
        synchronized(sendLock) {
            writeFrame(output, seal(plain))
        }
    }

    fun recv(): SecureFrame {
        val ciphertext = readFrame(input, LinkLimits.MAX_FRAME)
        val nonce = LinkCrypto.counterNonce(recvCounter)
        recvCounter++
        if (recvCounter < 0) throw LinkCryptoException("nonce counter exhausted")
        val plain = try {
            LinkCrypto.aeadOpen(recvKey, nonce, ciphertext, LinkProtocol.AEAD_AAD)
        } catch (e: LinkCryptoException) {
            throw LinkProtocolException("bad_message", "message authentication failed", e)
        }
        if (plain.isEmpty()) throw LinkProtocolException("bad_message", "empty plaintext")
        val kind = plain[0].toInt() and 0xff
        val body = plain.copyOfRange(1, plain.size)
        return when (kind) {
            LinkLimits.KIND_JSON -> {
                val obj = try {
                    JSONObject(String(body, Charsets.UTF_8))
                } catch (e: Exception) {
                    throw LinkProtocolException("bad_message", "invalid control JSON", e)
                }
                SecureFrame.Json(obj)
            }
            LinkLimits.KIND_CHUNK -> {
                if (body.isEmpty() || body.size > LinkLimits.CHUNK_SIZE) {
                    throw LinkProtocolException("bad_message", "invalid file chunk length")
                }
                SecureFrame.Chunk(body)
            }
            else -> throw LinkProtocolException("bad_message", "unknown frame kind")
        }
    }
}
