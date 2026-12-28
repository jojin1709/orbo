package org.orbo.store.data

import org.json.JSONArray
import org.json.JSONObject

data class CatalogApp(
    val packageName: String,
    val name: String,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val permissions: List<String>,
    val notes: String,
)

data class Catalog(
    val version: Int,
    val updated: String,
    val apps: List<CatalogApp>,
)

/** Strict parse of the signed v1 catalog format; throws on bad/incomplete data. */
fun parseCatalog(json: String): Catalog {
    val root = JSONObject(json)
    val version = root.getInt("version")
    require(version == 1) { "Unsupported catalog version: $version" }
    val updated = root.optString("updated", "")
    val array: JSONArray = root.getJSONArray("apps")
    val apps = mutableListOf<CatalogApp>()
    for (i in 0 until array.length()) {
        val obj = array.getJSONObject(i)
        val pkg = obj.getString("package")
        val apkUrl = obj.getString("apkUrl")
        val sha = obj.getString("sha256")
        require(pkg.isNotBlank()) { "Empty package" }
        require(apkUrl.startsWith("http://") || apkUrl.startsWith("https://")) {
            "APK URL must be http(s)"
        }
        require(validSha256(sha)) { "Invalid SHA-256 for $pkg" }
        val perms = mutableListOf<String>()
        val permArray = obj.optJSONArray("permissions")
        if (permArray != null) {
            for (j in 0 until permArray.length()) perms += permArray.getString(j)
        }
        apps += CatalogApp(
            packageName = pkg,
            name = obj.optString("name", pkg),
            versionName = obj.optString("versionName", ""),
            apkUrl = apkUrl,
            sha256 = sha,
            permissions = perms,
            notes = obj.optString("notes", ""),
        )
    }
    return Catalog(version, updated, apps)
}
