package org.orbo.store.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Catalog format version. v2 adds sequence/expires replay protection and a
 *  per-app signer certificate SHA-256. */
const val CATALOG_FORMAT_VERSION = 2
const val MAX_PACKAGE_NAME_LENGTH = 255

data class CatalogApp(
    val packageName: String,
    val name: String,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val signerSha256: String,
    val permissions: List<String>,
    val notes: String,
)

data class Catalog(
    val version: Int,
    val sequence: Long,
    val updated: String,
    val expires: String,
    val apps: List<CatalogApp>,
)

/** Thrown when a correctly signed catalog is refused because it is expired or
 *  its sequence is not newer than the last catalog accepted from that URL. */
class CatalogRejectedException(message: String) : SecurityException(message)

// Android application ids: two or more dot-separated segments, each starting
// with an ASCII letter, then letters/digits/underscore. The package name is
// also used as a cache file name, so this is validated before any file I/O.
private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
private val ISO_DATE = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")

fun validPackageName(value: String): Boolean =
    value.length <= MAX_PACKAGE_NAME_LENGTH && PACKAGE_NAME.matches(value)

fun validIsoDate(value: String): Boolean =
    ISO_DATE.matches(value) && runCatching { LocalDate.parse(value) }.isSuccess

/** Strict parse of the signed v2 catalog format; throws on bad/incomplete data. */
fun parseCatalog(json: String): Catalog {
    val root = JSONObject(json)
    val version = root.getInt("version")
    require(version == CATALOG_FORMAT_VERSION) { "Unsupported catalog version: $version" }
    val sequence = root.getLong("sequence")
    require(sequence >= 1) { "Catalog sequence must be a positive integer" }
    val updated = root.optString("updated", "")
    val expires = root.getString("expires")
    require(validIsoDate(expires)) { "Invalid catalog expires date: $expires" }
    val array: JSONArray = root.getJSONArray("apps")
    val apps = mutableListOf<CatalogApp>()
    val seen = mutableSetOf<String>()
    for (i in 0 until array.length()) {
        val obj = array.getJSONObject(i)
        val pkg = obj.getString("package")
        val apkUrl = obj.getString("apkUrl")
        val sha = obj.getString("sha256")
        val signer = obj.getString("signerSha256")
        require(validPackageName(pkg)) { "Invalid package name" }
        require(seen.add(pkg)) { "Duplicate package $pkg" }
        require(apkUrl.startsWith("http://") || apkUrl.startsWith("https://")) {
            "APK URL must be http(s)"
        }
        require(validSha256(sha)) { "Invalid SHA-256 for $pkg" }
        require(validSha256(signer)) { "Invalid signer SHA-256 for $pkg" }
        val perms = mutableListOf<String>()
        val permArray = obj.optJSONArray("permissions")
        if (permArray != null) {
            for (j in 0 until permArray.length()) perms += permArray.getString(j)
        }
        apps += CatalogApp(
            packageName = pkg,
            name = obj.optString("name", pkg).ifBlank { pkg },
            versionName = obj.optString("versionName", ""),
            apkUrl = apkUrl,
            sha256 = sha,
            signerSha256 = signer,
            permissions = perms,
            notes = obj.optString("notes", ""),
        )
    }
    return Catalog(version, sequence, updated, expires, apps)
}

/** Rejects catalogs past their UTC expiry date and catalogs whose sequence is
 *  not strictly newer than the last one accepted from the same URL. */
fun checkCatalogFreshness(catalog: Catalog, todayUtc: LocalDate, lastSequence: Long?) {
    val expiry = LocalDate.parse(catalog.expires)
    if (todayUtc.isAfter(expiry)) {
        throw CatalogRejectedException("Catalog expired on ${catalog.expires}")
    }
    if (lastSequence != null && catalog.sequence <= lastSequence) {
        throw CatalogRejectedException(
            "Catalog sequence ${catalog.sequence} is not newer than last accepted $lastSequence"
        )
    }
}
