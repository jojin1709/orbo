package org.orbo.store.data

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Test keypair public half only — private key lives offline, never in repo.
 *  Replace with the production public key before publishing an actual catalog. */
const val CATALOG_PUBLIC_KEY_BASE64 =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElKutHNubycg0ypTns1r165576J7oKqD8DiM6FC7Pja8FtHjRMPtIqA6svyFikfZoER9jCQTLXWbkfAJlZjsIzg=="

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
