package org.orbo.store.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.util.Base64

class CatalogSecurityTest {
    // Throwaway fixture key: only the public half lives in the repo; the
    // private half stays outside it and is never used for a real catalog.
    private val testPublicKey =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElXSBikqF+kPhn33awvSdibrX1FXlWDJ/IYgX1yXZQX8munG+P7D+nGfjtS7PSKzEZGS/yNSMpt5nWixYNsbwYg=="
    private val fixtureJson =
        """{"version":2,"sequence":7,"updated":"2027-01-01","expires":"2099-12-31","apps":[{"package":"org.orbo.dummy","name":"Dummy App","versionName":"1.0","apkUrl":"http://10.0.2.2:8099/dummy.apk","sha256":"07510fd27a5df04a4efc2da6b3068576b2dd0d5441e8a4ebe8999015223f3a7e","signerSha256":"b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2","permissions":["none"],"notes":"test"}]}"""
    private val fixtureSig =
        "MEQCIDAo29IxLgDLXLDS9JN6WZzXcroZ91gzbvkop9LUYG7eAiAP5l6iptqfD/0Om/hR8kYRjbA1bpcfx8iH8QWBle0c0Q=="

    @Test
    fun sha256Hex_matchesKnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc".toByteArray()),
        )
    }

    @Test
    fun verifyCatalogSignature_acceptsSignedRejectsTampered() {
        assertTrue(verifyCatalogSignature(fixtureJson.toByteArray(), fixtureSig, testPublicKey))
        assertFalse(
            verifyCatalogSignature(
                fixtureJson.replace("1.0", "2.0").toByteArray(),
                fixtureSig,
                testPublicKey,
            )
        )
        assertFalse(verifyCatalogSignature(fixtureJson.toByteArray(), "not-base64-sig", testPublicKey))
    }

    @Test
    fun productionCatalogKeyDoesNotTrustTheFixture() {
        assertFalse(verifyCatalogSignature(fixtureJson.toByteArray(), fixtureSig))
        assertEquals(
            CATALOG_PUBLIC_KEY_SHA256,
            sha256Hex(Base64.getDecoder().decode(CATALOG_PUBLIC_KEY_BASE64)),
        )
        assertTrue(CATALOG_PUBLIC_KEY_BASE64 != testPublicKey)
    }

    @Test
    fun parsesV2Catalog() {
        val c = parseCatalog(fixtureJson)
        assertEquals(2, c.version)
        assertEquals(7L, c.sequence)
        assertEquals("2027-01-01", c.updated)
        assertEquals("2099-12-31", c.expires)
        val app = c.apps.single()
        assertEquals("org.orbo.dummy", app.packageName)
        assertEquals(
            "b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2",
            app.signerSha256,
        )
    }

    @Test
    fun rejectsLegacyIncompleteAndUnsafeCatalogs() {
        val bad = listOf(
            fixtureJson.replace("\"version\":2", "\"version\":1"),
            fixtureJson.replace("\"sequence\":7,", ""),
            fixtureJson.replace("\"sequence\":7", "\"sequence\":0"),
            fixtureJson.replace("\"expires\":\"2099-12-31\",", ""),
            fixtureJson.replace("2099-12-31", "31-12-2099"),
            fixtureJson.replace("b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2", "not-a-hash"),
            fixtureJson.replace("org.orbo.dummy", "../../evil"),
            fixtureJson.replace("org.orbo.dummy", "nodots"),
            fixtureJson.replace("org.orbo.dummy", "org..dummy"),
            fixtureJson.replace(
                "\"apps\":[",
                "\"apps\":[{\"package\":\"org.orbo.dummy\",\"apkUrl\":\"https://example.org/x.apk\",\"sha256\":\"07510fd27a5df04a4efc2da6b3068576b2dd0d5441e8a4ebe8999015223f3a7e\",\"signerSha256\":\"b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2\"},",
            ),
        )
        for ((index, json) in bad.withIndex()) {
            val failed = runCatching { parseCatalog(json) }.isFailure
            assertTrue("bad catalog #$index should be rejected", failed)
        }
    }

    @Test
    fun packageNamesAndDatesAreValidated() {
        assertTrue(validPackageName("org.orbo.dummy"))
        assertTrue(validPackageName("org.orbo.a_b2"))
        assertFalse(validPackageName("../../etc/passwd"))
        assertFalse(validPackageName("org/orbo/dummy"))
        assertFalse(validPackageName("org..dummy"))
        assertFalse(validPackageName("org.1dummy"))
        assertFalse(validPackageName("dummy"))
        assertFalse(validPackageName("org.orbo.dummy\n"))
        assertFalse(validPackageName("org.orbo." + "a".repeat(250)))
        assertTrue(validIsoDate("2027-01-01"))
        assertFalse(validIsoDate("2027-02-30"))
        assertFalse(validIsoDate("2027-1-1"))
    }

    @Test
    fun freshnessRejectsExpiredAndReplayedCatalogs() {
        val c = parseCatalog(fixtureJson)
        checkCatalogFreshness(c, LocalDate.parse("2099-12-31"), 6L)
        expectRejected { checkCatalogFreshness(c, LocalDate.parse("2100-01-01"), null) }
        expectRejected { checkCatalogFreshness(c, LocalDate.parse("2027-01-01"), 7L) }
        expectRejected { checkCatalogFreshness(c, LocalDate.parse("2027-01-01"), 8L) }
    }

    private fun expectRejected(block: () -> Unit) {
        try {
            block()
            fail("expected CatalogRejectedException")
        } catch (_: CatalogRejectedException) {
        }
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
