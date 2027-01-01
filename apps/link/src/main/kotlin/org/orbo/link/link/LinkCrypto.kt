package org.orbo.link.link

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.generators.X25519KeyPairGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.X25519KeyGenerationParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class LinkCryptoException(message: String) : Exception(message)

/**
 * Cryptographic primitives for Orbo Link protocol v2 (docs/PC_LINK_PROTOCOL.md):
 * X25519 (RFC 7748), HKDF-SHA-256 (RFC 5869), HMAC-SHA-256 (RFC 2104/4231) and
 * ChaCha20-Poly1305 (RFC 8439). Every construction is a standard one.
 */
object LinkCrypto {
    const val LABEL = "orbo-link/v2"
    val LABEL_BYTES: ByteArray = LABEL.toByteArray(Charsets.UTF_8)

    private val secureRandom = SecureRandom()

    fun randomBytes(size: Int): ByteArray {
        val out = ByteArray(size)
        secureRandom.nextBytes(out)
        return out
    }

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun sha256Hex(data: ByteArray): String = hex(sha256(data))

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun unb64(text: String, what: String): ByteArray =
        try {
            Base64.getDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            throw LinkCryptoException("invalid base64 for $what")
        }

    fun unb64Exact(text: String, size: Int, what: String): ByteArray {
        val bytes = unb64(text, what)
        if (bytes.size != size) throw LinkCryptoException("wrong length for $what")
        return bytes
    }

    /** First 8 bytes of SHA-256("orbo-link/v2 device" ‖ public key), lowercase hex. */
    fun deviceId(publicKey: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("orbo-link/v2 device".toByteArray(Charsets.UTF_8))
        md.update(publicKey)
        return hex(md.digest().copyOfRange(0, 8))
    }

    fun generateX25519(): Pair<X25519PrivateKeyParameters, X25519PublicKeyParameters> {
        val generator = X25519KeyPairGenerator()
        generator.init(X25519KeyGenerationParameters(secureRandom))
        val pair = generator.generateKeyPair()
        return (pair.private as X25519PrivateKeyParameters) to (pair.public as X25519PublicKeyParameters)
    }

    fun x25519Private(secret: ByteArray): X25519PrivateKeyParameters {
        if (secret.size != 32) throw LinkCryptoException("bad X25519 secret length")
        return X25519PrivateKeyParameters(secret, 0)
    }

    fun x25519Public(public: ByteArray): X25519PublicKeyParameters {
        if (public.size != 32) throw LinkCryptoException("bad X25519 public key length")
        return X25519PublicKeyParameters(public, 0)
    }

    /** X25519 agreement; rejects the all-zero output (low-order peer key). */
    fun agree(private: X25519PrivateKeyParameters, peerPublic: ByteArray): ByteArray {
        val agreement = X25519Agreement()
        agreement.init(private)
        val out = ByteArray(agreement.agreementSize)
        try {
            agreement.calculateAgreement(x25519Public(peerPublic), out, 0)
        } catch (e: IllegalStateException) {
            // BouncyCastle reports a low-order peer key (all-zero output) this way.
            throw LinkCryptoException("all-zero shared secret")
        }
        if (out.all { it == 0.toByte() }) throw LinkCryptoException("all-zero shared secret")
        return out
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun hkdfSha256(salt: ByteArray, ikm: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..(255 * 32)) { "invalid HKDF length" }
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(actualSalt, ikm)
        val okm = ByteArray(length)
        var t = ByteArray(0)
        var pos = 0
        var counter = 1
        while (pos < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val take = minOf(t.size, length - pos)
            System.arraycopy(t, 0, okm, pos, take)
            pos += take
            counter++
        }
        return okm
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    /** 12-byte nonce: 4 zero bytes + 8-byte big-endian counter. */
    fun counterNonce(counter: Long): ByteArray {
        val nonce = ByteArray(12)
        for (i in 0 until 8) {
            nonce[4 + i] = ((counter ushr (8 * (7 - i))) and 0xff).toByte()
        }
        return nonce
    }

    fun aeadSeal(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = ChaCha20Poly1305()
        cipher.init(true, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(cipher.getOutputSize(plaintext.size))
        val len = cipher.processBytes(plaintext, 0, plaintext.size, out, 0)
        val fin = cipher.doFinal(out, len)
        return out.copyOf(len + fin)
    }

    fun aeadOpen(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = ChaCha20Poly1305()
        cipher.init(false, AEADParameters(KeyParameter(key), 128, nonce, aad))
        return try {
            val out = ByteArray(cipher.getOutputSize(ciphertext.size))
            val len = cipher.processBytes(ciphertext, 0, ciphertext.size, out, 0)
            val fin = cipher.doFinal(out, len)
            out.copyOf(len + fin)
        } catch (e: InvalidCipherTextException) {
            throw LinkCryptoException("message authentication failed")
        }
    }
}
