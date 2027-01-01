package org.orbo.store.data

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneOffset

/** User-initiated catalog/APK fetching with signature, freshness and APK
 *  package/signer verification. */
class StoreRepository(context: Context) {
    private val appContext = context.applicationContext

    companion object {
        private const val PREFS = "orbo_store"
        private const val KEY_URL = "catalog_url"
        private const val KEY_SEQ_URL = "catalog_sequence_url"
        private const val KEY_SEQ = "catalog_sequence"
    }

    fun loadSavedUrl(): String =
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_URL, "") ?: ""

    fun saveUrl(url: String) {
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_URL, url.trim())
            .apply()
    }

    fun installedVersion(packageName: String): String? =
        runCatching {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull()

    suspend fun loadCatalog(url: String): Result<Catalog> =
        withContext(Dispatchers.IO) {
            runCatching {
                val raw = fetchBytes(url, MAX_CATALOG_BYTES)
                val sigBytes = fetchBytes(catalogSignatureUrl(url), MAX_SIGNATURE_BYTES)
                val sig = String(sigBytes, Charsets.UTF_8).trim()
                if (!verifyCatalogSignature(raw, sig)) {
                    throw SecurityException("Catalog signature verification failed")
                }
                val catalog = parseCatalog(String(raw, Charsets.UTF_8))
                val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val lastSequence =
                    if (prefs.getString(KEY_SEQ_URL, "") == url) {
                        prefs.getLong(KEY_SEQ, 0L).takeIf { it > 0L }
                    } else {
                        null
                    }
                checkCatalogFreshness(catalog, LocalDate.now(ZoneOffset.UTC), lastSequence)
                // Only a verified, fresh catalog advances the replay high-water mark.
                prefs.edit()
                    .putString(KEY_SEQ_URL, url)
                    .putLong(KEY_SEQ, catalog.sequence)
                    .apply()
                catalog
            }
        }

    suspend fun downloadVerifiedApk(app: CatalogApp): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!validPackageName(app.packageName)) {
                    throw SecurityException("Invalid package name in catalog")
                }
                if (!validSha256(app.sha256) || !validSha256(app.signerSha256)) {
                    throw SecurityException("Invalid hashes in catalog entry")
                }
                val dir = File(appContext.cacheDir, "apks").apply { mkdirs() }
                val tmp = File(dir, "${app.packageName}.apk.tmp")
                val connection = URL(app.apkUrl).openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                try {
                    if (connection.responseCode != 200) {
                        throw IllegalStateException("HTTP ${connection.responseCode}")
                    }
                    val length = connection.contentLengthLong
                    require(length < 0 || length <= MAX_APK_BYTES) { "APK too large" }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var total = 0L
                    connection.inputStream.use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                require(total <= MAX_APK_BYTES) { "APK too large" }
                                digest.update(buffer, 0, n)
                                output.write(buffer, 0, n)
                            }
                        }
                    }
                    val hex = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    require(hex == app.sha256) { "APK SHA-256 mismatch" }
                    verifyArchiveIdentity(tmp, app)
                    val finalFile = File(dir, "${app.packageName}.apk")
                    if (finalFile.exists()) finalFile.delete()
                    require(tmp.renameTo(finalFile)) { "Could not finalize APK" }
                    finalFile
                } finally {
                    connection.disconnect()
                    if (tmp.exists()) tmp.delete()
                }
            }
        }

    /** Checks that the downloaded archive really is `app.packageName`, signed by
     *  the certificate whose SHA-256 the signed catalog pins. */
    private fun verifyArchiveIdentity(apk: File, app: CatalogApp) {
        val pm = appContext.packageManager
        if (Build.VERSION.SDK_INT >= 28) {
            val info =
                pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
                    ?: throw SecurityException("Downloaded APK could not be parsed")
            if (info.packageName != app.packageName) {
                throw SecurityException(
                    "APK package mismatch: expected ${app.packageName}, got ${info.packageName}"
                )
            }
            val signing = info.signingInfo ?: throw SecurityException("Downloaded APK is not signed")
            val certs =
                (if (signing.hasMultipleSigners()) signing.apkContentsSigners
                 else signing.signingCertificateHistory)
                    ?.map { it.toByteArray() } ?: emptyList()
            if (certs.none { sha256Hex(it) == app.signerSha256 }) {
                throw SecurityException("APK signer does not match the catalog")
            }
        } else {
            @Suppress("DEPRECATION")
            val info =
                pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNATURES)
                    ?: throw SecurityException("Downloaded APK could not be parsed")
            if (info.packageName != app.packageName) {
                throw SecurityException(
                    "APK package mismatch: expected ${app.packageName}, got ${info.packageName}"
                )
            }
            @Suppress("DEPRECATION")
            val certs = info.signatures?.map { it.toByteArray() } ?: emptyList()
            if (certs.none { sha256Hex(it) == app.signerSha256 }) {
                throw SecurityException("APK signer does not match the catalog")
            }
        }
    }

    fun apkUri(file: File): Uri =
        FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)

    private fun fetchBytes(url: String, maxBytes: Long): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        try {
            if (connection.responseCode != 200) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val length = connection.contentLengthLong
            require(length < 0 || length <= maxBytes) { "Response too large" }
            return connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= maxBytes) { "Response too large" }
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }
}
