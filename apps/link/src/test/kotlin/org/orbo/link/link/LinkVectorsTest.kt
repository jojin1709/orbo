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
        assertEquals("7bc568f9ca814131", pcStatic.deviceId)
        assertEquals("e03f2c0a1af61569", phStatic.deviceId)
        assertEquals("NOQtSvXvlKB6OoQgG4idTNGnQ8snsRtqEEOKj+uOWEc=", LinkCrypto.b64(pcEph.publicKey))
        assertEquals("I7e7jJGuAIcR+xKEZ4C83x4GX4Ib3+xJ9X58fc1MSCM=", LinkCrypto.b64(phEph.publicKey))
        assertEquals("AQIDBAUGBwgJCgsMDQ4PEA==", LinkCrypto.b64(pcNonce))
        assertEquals("EA8ODQwLCgkIBwYFBAMCAQ==", LinkCrypto.b64(phNonce))
    }

    @Test
    fun pairingCommitMatchesDesktopVectors() {
        val commit = LinkProtocol.commit(pc().id, pc().eph, pc().nonce)
        assertEquals("7558c1bac3e1d21ccf8c2cd29fd1103399346d3a984f2855397b32bcb8df210e", LinkCrypto.hex(commit))
        assertEquals("dVjBusPh0hzPjCzSn9EQM5k0bTqYTyhVOXsyvLjfIQ4=", LinkCrypto.b64(commit))
        assertEquals(true, LinkProtocol.verifyCommit(commit, pc()))
        assertEquals(false, LinkProtocol.verifyCommit(commit, ph()))
        assertEquals(false, LinkProtocol.verifyCommit(ByteArray(32), pc()))
    }

    @Test
    fun pairingDerivationsMatchDesktopVectors() {
        val phoneSide = LinkProtocol.computePairing(Role.PHONE, phStatic, phEph, pc(), ph())
        val pcSide = LinkProtocol.computePairing(Role.PC, pcStatic, pcEph, pc(), ph())
        assertEquals("517 996", phoneSide.sas)
        assertEquals(phoneSide.sas, pcSide.sas)
        val pairKey = "0e084da80503153705173d0236d4e8a13f42b2dd55517b3c62c42b82c29fe1e3"
        assertEquals(pairKey, LinkCrypto.hex(phoneSide.pairKey))
        assertEquals(pairKey, LinkCrypto.hex(pcSide.pairKey))
        assertEquals("208cd5cc4b313364b5a7109061257247277cc6b8c6d5f36cd019fc3f255e9174", LinkCrypto.hex(LinkProtocol.pcProof(phoneSide.pairKey)))
        assertEquals("dbcb64419cda3e5c044591fc0fb42d27dbef9f740aa780b67bcc0a2b7950b306", LinkCrypto.hex(LinkProtocol.phoneProof(phoneSide.pairKey)))
    }

    @Test
    fun sessionDerivationsMatchDesktopVectors() {
        val phoneKeys = LinkProtocol.computeSession(Role.PHONE, phStatic, phEph, pc(), ph())
        val pcKeys = LinkProtocol.computeSession(Role.PC, pcStatic, pcEph, pc(), ph())
        assertEquals("61b90af936449e1d1e362407d7a7d5902e80e0037e4d0ec19697208e7ce5608b", LinkCrypto.hex(phoneKeys.recvKey))
        assertEquals("2d63d000fd1f88807517b8d0a81d445dcca4c309ae383aedda622fbf3265952b", LinkCrypto.hex(phoneKeys.sendKey))
        assertEquals(LinkCrypto.hex(phoneKeys.recvKey), LinkCrypto.hex(pcKeys.sendKey))
        assertEquals(LinkCrypto.hex(phoneKeys.sendKey), LinkCrypto.hex(pcKeys.recvKey))
    }

    @Test
    fun phoneDecryptsTheReadyFrameProducedByTheDesktopCli() {
        // Wire bytes produced by Rust `SecureStream::send_json(Ready{v:2})`.
        val wire = unhex("000000249e5f8abc8e45c1f5e0bf5e2678028f169c981a1a058e73daf523a9e7fec0aac6107b3912")
        val keys = LinkProtocol.computeSession(Role.PHONE, phStatic, phEph, pc(), ph())
        val stream = LinkSecureStream(ByteArrayInputStream(wire), ByteArrayOutputStream(), keys.sendKey, keys.recvKey)
        val frame = stream.recv()
        val obj = (frame as SecureFrame.Json).obj
        assertEquals("ready", obj.getString("t"))
        assertEquals(2, obj.getInt("v"))
    }

    @Test
    fun phoneHandshakeJsonHasTheExpectedShape() {
        val hello = ph().toHelloJson(false)
        assertEquals("hello", hello.getString("t"))
        assertEquals(2, hello.getInt("v"))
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
        tx.sendJson(JSONObject().put("t", "ready").put("v", LinkLimits.PROTOCOL_VERSION))
        val wire = out.toByteArray()
        assertEquals(4 + 1 + 19 + 16, wire.size)
        // First 4 bytes are the big-endian frame length.
        assertEquals(1 + 19 + 16, ((wire[0].toInt() and 0xff) shl 24) or ((wire[1].toInt() and 0xff) shl 16) or
            ((wire[2].toInt() and 0xff) shl 8) or (wire[3].toInt() and 0xff))
    }
}
