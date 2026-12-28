package org.orbo.store.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSecurityTest {
    // Fixture signed by the ephemeral test key (private key outside the repo).
    private val fixtureJson = """{"version":1,"updated":"2026-12-28","apps":[{"package":"org.orbo.dummy","name":"Dummy App","versionName":"1.0","apkUrl":"http://10.0.2.2:8099/dummy.apk","sha256":"07510fd27a5df04a4efc2da6b3068576b2dd0d5441e8a4ebe8999015223f3a7e","permissions":["none"],"notes":"test"}]}"""
    private val fixtureSig = "MEYCIQDN5a8TGRty8Lt2Y/cDNIQRzmZE39oiCTsezz6x+xSzjwIhAJwOTajTRapCDFhYK9mChsvb9BN8v0Nm9pFrURL3rnHx"

    @Test
    fun sha256Hex_matchesKnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc".toByteArray()),
        )
    }

    @Test
    fun verifyCatalogSignature_acceptsSignedRejectsTampered() {
        assertTrue(verifyCatalogSignature(fixtureJson.toByteArray(), fixtureSig))
        assertFalse(verifyCatalogSignature(fixtureJson.replace("1.0", "2.0").toByteArray(), fixtureSig))
        assertFalse(verifyCatalogSignature(fixtureJson.toByteArray(), "not-base64-sig"))
    }

    @Test
    fun validSha256_and_signatureUrl() {
        assertTrue(validSha256("07510fd27a5df04a4efc2da6b3068576b2dd0d5441e8a4ebe8999015223f3a7e"))
        assertFalse(validSha256("ABC"))
        assertEquals(
            "https://example.org/catalog.json.sig",
            catalogSignatureUrl("https://example.org/catalog.json"),
        )
    }
}
