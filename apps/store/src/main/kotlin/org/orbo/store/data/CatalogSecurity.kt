package org.orbo.store.data

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Production Store catalog keypair (ECDSA P-256), public half only. The
 *  private half is kept offline outside the repo (`E:\dev\orbo-keys\catalog-private.pem`);
 *  it is a separate key from the OS-image release key. Tests pass the
 *  throwaway test key explicitly instead of using this default. */
const val CATALOG_PUBLIC_KEY_BASE64 =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAExyopbkloc2GkwHZVGn0SEClRUQrrFHR45Rezh+mA2IKNsedTqKEzSXm1MxM21qC/TN054lqomnggbdWOlmQMTw=="
const val CATALOG_PUBLIC_KEY_SHA256 =
    "98e427aabfc1130a57c504225eef3e9e7c99d476c2f2e17bb85ad3ff6fad51bb"

const val MAX_CATALOG_BYTES = 1_000_000L
const val MAX_SIGNATURE_BYTES = 4_096L
const val MAX_APK_BYTES = 100_000_000L

fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

fun validSha256(value: String): Boolean =
    value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

/** Verifies ECDSA P-256 / SHA256withECDSA over the exact raw catalog bytes. */
fun verifyCatalogSignature(
    rawCatalogBytes: ByteArray,
    signatureBase64: String,
    publicKeyBase64: String = CATALOG_PUBLIC_KEY_BASE64,
): Boolean =
    runCatching {
        val key = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64)))
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initVerify(key)
        sig.update(rawCatalogBytes)
        sig.verify(Base64.getDecoder().decode(signatureBase64))
    }.getOrDefault(false)

/** Detached signature sits beside the catalog as `<catalog>.sig`. */
fun catalogSignatureUrl(catalogUrl: String): String {
    require(catalogUrl.startsWith("http://") || catalogUrl.startsWith("https://")) {
        "Catalog URL must be http(s)"
    }
    return "$catalogUrl.sig"
}
