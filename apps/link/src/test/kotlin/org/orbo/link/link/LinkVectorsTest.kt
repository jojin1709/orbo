package org.orbo.link.link

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Cross-language known-answer test. The values come from
 * `tools/pc-link/tests/vectors.rs`; if the Android app and the desktop CLI
 * drift apart on transcript, labels, HKDF info, proofs, framing or AEAD,
 * this test fails.
 */
class LinkVectorsTest {
    private fun unhex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private val pcStatic = IdentityKeys.fromSecret(
        unhex("101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f"),
    )
    private val pcEph = IdentityKeys.fromSecret(
        unhex("303132333435363738393a3b3c3d3e3f404142434445464748494a4b4c4d4e4f"),
    )
    private val phStatic = IdentityKeys.fromSecret(
        unhex("505152535455565758595a5b5c5d5e5f606162636465666768696a6b6c6d6e6f"),
    )
    private val phEph = IdentityKeys.fromSecret(
        unhex("707172737475767778797a7b7c7d7e7f808182838485868788898a8b8c8d8e8f"),
    )
    private val pcNonce = unhex("0102030405060708090a0b0c0d0e0f10")
    private val phNonce = unhex("100f0e0d0c0b0a090807060504030201")

    private fun pc() = HelloInfo("Test PC", pcStatic.publicKey.copyOf(), pcEph.publicKey.copyOf(), pcNonce.copyOf())
    private fun ph() = HelloInfo("Test Phone", phStatic.publicKey.copyOf(), phEph.publicKey.copyOf(), phNonce.copyOf())

    @Test
    fun identitiesMatchDesktopVectors() {
        assertEquals("11b4faea1ce3f8f7", pcStatic.deviceId)
        assertEquals("bab920b09953f134", phStatic.deviceId)
        assertEquals("NOQtSvXvlKB6OoQgG4idTNGnQ8snsRtqEEOKj+uOWEc=", LinkCrypto.b64(pcEph.publicKey))
        assertEquals("I7e7jJGuAIcR+xKEZ4C83x4GX4Ib3+xJ9X58fc1MSCM=", LinkCrypto.b64(phEph.publicKey))
        assertEquals("AQIDBAUGBwgJCgsMDQ4PEA==", LinkCrypto.b64(pcNonce))
        assertEquals("EA8ODQwLCgkIBwYFBAMCAQ==", LinkCrypto.b64(phNonce))
    }

    @Test
    fun pairingDerivationsMatchDesktopVectors() {
        val phoneSide = LinkProtocol.computePairing(Role.PHONE, phStatic, phEph, pc(), ph())
        val pcSide = LinkProtocol.computePairing(Role.PC, pcStatic, pcEph, pc(), ph())
        assertEquals("203 116", phoneSide.sas)
        assertEquals(phoneSide.sas, pcSide.sas)
        val pairKey = "2ee24b62b3ebe6973d4ddc5c774cde1ea4d958bdccf74d8d4cae15797f5e2a42"
        assertEquals(pairKey, LinkCrypto.hex(phoneSide.pairKey))
        assertEquals(pairKey, LinkCrypto.hex(pcSide.pairKey))
        assertEquals("4189d5761c4bd392300c59d500e0a88490cf94c3419253d8dddbce245cf6ddaa", LinkCrypto.hex(LinkProtocol.pcProof(phoneSide.pairKey)))
        assertEquals("5b8f1a68e5383a3d43bf80fcd93364de41eb0bf51f62ecee82175a0ee544ebba", LinkCrypto.hex(LinkProtocol.phoneProof(phoneSide.pairKey)))
    }

    @Test
    fun sessionDerivationsMatchDesktopVectors() {
        val phoneKeys = LinkProtocol.computeSession(Role.PHONE, phStatic, phEph, pc(), ph())
        val pcKeys = LinkProtocol.computeSession(Role.PC, pcStatic, pcEph, pc(), ph())
        assertEquals("a0f63855e05860006f374b5348cfcbc770a9c7dfa0feb7e4e4c13b162e55d015", LinkCrypto.hex(phoneKeys.recvKey))
        assertEquals("469f28e7575d6772022017613bb11d1638346d8242a86625ebde60587683c080", LinkCrypto.hex(phoneKeys.sendKey))
        assertEquals(LinkCrypto.hex(phoneKeys.recvKey), LinkCrypto.hex(pcKeys.sendKey))
        assertEquals(LinkCrypto.hex(phoneKeys.sendKey), LinkCrypto.hex(pcKeys.recvKey))
    }

    @Test
    fun phoneDecryptsTheReadyFrameProducedByTheDesktopCli() {
        // Wire bytes produced by Rust `SecureStream::send_json(Ready{v:1})`.
        val wire = unhex("00000024237577c72bdbdfb6ac79bf259a8e61b05b3594ba2edae90ffaa192c183763017860a7035")
        val keys = LinkProtocol.computeSession(Role.PHONE, phStatic, phEph, pc(), ph())
        val stream = LinkSecureStream(ByteArrayInputStream(wire), ByteArrayOutputStream(), keys.sendKey, keys.recvKey)
        val frame = stream.recv()
        val obj = (frame as SecureFrame.Json).obj
        assertEquals("ready", obj.getString("t"))
        assertEquals(1, obj.getInt("v"))
    }

    @Test
    fun phoneHandshakeJsonHasTheExpectedShape() {
        val hello = ph().toHelloJson(false)
        assertEquals("hello", hello.getString("t"))
        assertEquals(1, hello.getInt("v"))
        assertEquals("Test Phone", hello.getString("name"))
        assertEquals("I7e7jJGuAIcR+xKEZ4C83x4GX4Ib3+xJ9X58fc1MSCM=", hello.getString("eph"))
        assertEquals("EA8ODQwLCgkIBwYFBAMCAQ==", hello.getString("nonce"))
        assertEquals(false, hello.getBoolean("pair"))
        assertEquals(32, ph().id.size)
        assertEquals(44, LinkCrypto.b64(ph().id).length)
    }

    @Test
    fun readyFrameEncodedByPhoneIsReadableByDesktopRules() {
        // The phone encrypts with send_key = phone->pc and counter 0; the
        // desktop decrypts with recv_key = phone->pc (same key).
        val keys = LinkProtocol.computeSession(Role.PHONE, phStatic, phEph, pc(), ph())
        val out = ByteArrayOutputStream()
        val tx = LinkSecureStream(ByteArrayInputStream(ByteArray(0)), out, keys.sendKey, keys.recvKey)
        tx.sendJson(JSONObject().put("t", "ready").put("v", 1))
        val wire = out.toByteArray()
        assertEquals(4 + 1 + 19 + 16, wire.size)
        // First 4 bytes are the big-endian frame length.
        assertEquals(1 + 19 + 16, ((wire[0].toInt() and 0xff) shl 24) or ((wire[1].toInt() and 0xff) shl 16) or
            ((wire[2].toInt() and 0xff) shl 8) or (wire[3].toInt() and 0xff))
    }
}
