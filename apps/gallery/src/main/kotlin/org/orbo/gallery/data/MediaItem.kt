package org.orbo.gallery.data

import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** One local photo/video, or a browsable directory in SAF fallback mode. */
data class MediaItem(
    val id: String,
    val uri: Uri? = null,
    val name: String,
    val album: String,
    val dateTaken: Long,
    val mimeType: String,
    val size: Long,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val isVideo: Boolean = false,
    val isDirectory: Boolean = false,
    val safDocumentId: String? = null,
)

data class MonthSection(
    val label: String,
    val items: List<MediaItem>,
)

data class Album(
    val name: String,
    val items: List<MediaItem>,
) {
    val cover: MediaItem? get() = items.firstOrNull()
}

/** Newest first, then name A–Z, then id for stable ordering. */
fun sortMediaItems(items: List<MediaItem>): List<MediaItem> =
    items.sortedWith(
        compareByDescending<MediaItem> { it.dateTaken }
            .thenBy { it.name.lowercase(Locale.ROOT) }
            .thenBy { it.id },
    )

/** Groups media by calendar month (newest month first). */
fun groupByMonth(items: List<MediaItem>, locale: Locale = Locale.getDefault()): List<MonthSection> {
    if (items.isEmpty()) return emptyList()
    val formatter = SimpleDateFormat("MMMM yyyy", locale)
    val groups = LinkedHashMap<Pair<Int, Int>, MutableList<MediaItem>>()
    for (item in sortMediaItems(items)) {
        val cal = Calendar.getInstance(locale).apply { timeInMillis = item.dateTaken }
        val key = cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH)
        groups.getOrPut(key) { mutableListOf() } += item
    }
    return groups.toSortedMap(compareByDescending<Pair<Int, Int>> { it.first }.thenByDescending { it.second })
        .map { (key, list) ->
            val cal = Calendar.getInstance(locale).apply {
                set(key.first, key.second, 1, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
            MonthSection(formatter.format(Date(cal.timeInMillis)), list)
        }
}

/** Groups media by folder name; largest albums first, then A–Z. */
fun groupByAlbum(items: List<MediaItem>): List<Album> =
    items.groupBy { it.album }
        .map { (name, list) -> Album(name, sortMediaItems(list)) }
        .sortedWith(compareByDescending<Album> { it.items.size }.thenBy { it.name.lowercase(Locale.ROOT) })
