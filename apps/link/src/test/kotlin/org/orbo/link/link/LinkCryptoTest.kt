package org.orbo.link.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCryptoTest {
    private fun unhex(s: String): ByteArray {
        require(s.length % 2 == 0)
        return ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun hex(b: ByteArray): String = LinkCrypto.hex(b)

    @Test
    fun sha256KnownVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", LinkCrypto.sha256Hex("abc".toByteArray()))
    }

    @Test
    fun x25519Rfc7748Vector() {
        val alice = IdentityKeys.fromSecret(unhex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))
        val bob = IdentityKeys.fromSecret(unhex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"))
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", hex(alice.publicKey))
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", hex(bob.publicKey))
        val shared = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742"
        assertEquals(shared, hex(alice.agree(bob.publicKey)))
        assertEquals(shared, hex(bob.agree(alice.publicKey)))
    }

    @Test
    fun x25519RejectsLowOrderPublicKey() {
        val me = IdentityKeys.generate()
        assertThrows(LinkCryptoException::class.java) { me.agree(ByteArray(32)) }
    }

    @Test
    fun hkdfRfc5869Case1() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = unhex("000102030405060708090a0b0c")
        val info = unhex("f0f1f2f3f4f5f6f7f8f9")
        val okm = LinkCrypto.hkdfSha256(salt, ikm, info, 42)
        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
            hex(okm),
        )
    }

    @Test
    fun hmacRfc4231Case1() {
        val key = ByteArray(20) { 0x0b }
        assertEquals(
            "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7",
            hex(LinkCrypto.hmacSha256(key, "Hi There".toByteArray())),
        )
        assertTrue(LinkCrypto.constantTimeEquals(byteArrayOf(1, 2), byteArrayOf(1, 2)))
        assertFalse(LinkCrypto.constantTimeEquals(byteArrayOf(1, 2), byteArrayOf(1, 3)))
    }

    @Test
    fun chacha20Poly1305Rfc8439Vector() {
        val key = unhex("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f")
        val nonce = unhex("070000004041424344454647")
        val aad = unhex("50515253c0c1c2c3c4c5c6c7")
        val plaintext = "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.".toByteArray()
        val expected = unhex(
            "d31a8d34648e60db7b86afbc53ef7ec2a4aded51296e08fea9e2b5a736ee62d6" +
                "3dbea45e8ca9671282fafb69da92728b1a71de0a9e060b2905d6a5b67ecd3b36" +
                "92ddbd7f2d778b8c9803aee328091b58fab324e4fad675945585808b4831d7bc" +
                "3ff4def08e4b7a9de576d26586cec64b61161ae10b594f09e26a7e902ecbd0600691",
        )
        val sealed = LinkCrypto.aeadSeal(key, nonce, plaintext, aad)
        assertArrayEquals(expected, sealed)
        assertArrayEquals(plaintext, LinkCrypto.aeadOpen(key, nonce, sealed, aad))
        val bad = sealed.copyOf()
        bad[0] = (bad[0].toInt() xor 1).toByte()
        assertThrows(LinkCryptoException::class.java) { LinkCrypto.aeadOpen(key, nonce, bad, aad) }
        assertThrows(LinkCryptoException::class.java) { LinkCrypto.aeadOpen(key, nonce, sealed, "other".toByteArray()) }
    }

    @Test
    fun counterNonceLayout() {
        assertEquals("000000000000000000000000", hex(LinkCrypto.counterNonce(0)))
        assertEquals("000000000000000000000001", hex(LinkCrypto.counterNonce(1)))
        assertEquals("000000000102030405060708", hex(LinkCrypto.counterNonce(0x0102030405060708L)))
    }
}
