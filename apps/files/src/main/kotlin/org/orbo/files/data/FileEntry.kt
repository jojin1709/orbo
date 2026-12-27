package org.orbo.files.data

import java.util.Locale

/** One SAF document in the currently browsed folder. */
data class FileEntry(
    val documentId: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val lastModified: Long,
    val isDirectory: Boolean,
)

/** One level of the folder navigation stack. */
data class FolderRef(
    val documentId: String,
    val name: String,
)

enum class SortMode {
    NAME,
    SIZE,
    DATE,
}

/** Pure helpers (unit-tested): filtering, sorting, conflict-free naming. */

fun filterEntries(entries: List<FileEntry>, query: String): List<FileEntry> {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return entries
    return entries.filter { it.name.lowercase(Locale.ROOT).contains(q) }
}

fun sortEntries(entries: List<FileEntry>, mode: SortMode): List<FileEntry> {
    val byName = compareBy<FileEntry> { it.name.lowercase(Locale.ROOT) }
    val comparator =
        when (mode) {
            SortMode.NAME -> compareByDescending<FileEntry> { it.isDirectory }.then(byName)
            SortMode.SIZE ->
                compareByDescending<FileEntry> { it.isDirectory }
                    .thenByDescending { it.size }
                    .then(byName)
            SortMode.DATE ->
                compareByDescending<FileEntry> { it.isDirectory }
                    .thenByDescending { it.lastModified }
                    .then(byName)
        }
    return entries.sortedWith(comparator)
}

/**
 * Returns [desired] if free, otherwise `base (1).ext`, `base (2).ext`, …
 * Never overwrites: callers create the file under the returned name.
 */
fun uniqueName(existingNames: Set<String>, desired: String): String {
    if (desired !in existingNames) return desired
    val dot = desired.lastIndexOf('.')
    val base = if (dot > 0) desired.substring(0, dot) else desired
    val ext = if (dot > 0) desired.substring(dot) else ""
    var i = 1
    while (true) {
        val candidate = "$base ($i)$ext"
        if (candidate !in existingNames) return candidate
        i++
    }
}
