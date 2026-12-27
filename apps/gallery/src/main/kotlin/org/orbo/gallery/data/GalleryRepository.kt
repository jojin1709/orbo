package org.orbo.gallery.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Read-only local media access: MediaStore, with a SAF folder fallback. */
class GalleryRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val cache =
        object : LruCache<String, Bitmap>(16 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                maxOf(1, value.byteCount / 1024)
        }

    companion object {
        private const val PREFS = "orbo_gallery"
        private const val KEY_TREE_URI = "tree_uri"
        private const val KEY_TREE_NAME = "tree_name"
        const val THUMB_DIMENSION = 320
        const val FULL_DIMENSION = 2048
    }

    fun loadSavedTree(): Pair<Uri, String>? {
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val uriString = prefs.getString(KEY_TREE_URI, null) ?: return null
        val name = prefs.getString(KEY_TREE_NAME, "") ?: ""
        return Uri.parse(uriString) to name
    }

    fun saveTree(uri: Uri, name: String) {
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TREE_URI, uri.toString())
            .putString(KEY_TREE_NAME, name)
            .apply()
    }

    fun clearTree() {
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_TREE_URI)
            .remove(KEY_TREE_NAME)
            .apply()
    }

    fun documentUri(treeUri: Uri, documentId: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    fun rootFolder(treeUri: Uri): Pair<String, String> {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        return docId to (displayName(treeUri, docId) ?: docId.substringAfterLast('/'))
    }

    fun displayName(treeUri: Uri, documentId: String): String? =
        runCatching {
            resolver.query(
                documentUri(treeUri, documentId),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()

    /** Queries both images and videos from MediaStore, newest first. */
    fun queryMedia(): Result<List<MediaItem>> =
        runCatching {
            val result = mutableListOf<MediaItem>()
            val projection =
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_TAKEN,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.WIDTH,
                    MediaStore.MediaColumns.HEIGHT,
                )
            val sort = "${MediaStore.MediaColumns.DATE_TAKEN} DESC"
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sort,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    result += MediaItem(
                        id = "i$id",
                        uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                        name = cursor.getString(1).orEmpty(),
                        album = cursor.getString(2) ?: "Photos",
                        dateTaken = maxOf(cursor.getLong(3), cursor.getLong(4) * 1000L),
                        mimeType = cursor.getString(5) ?: "image/jpeg",
                        size = cursor.getLong(6),
                        width = cursor.getInt(7),
                        height = cursor.getInt(8),
                    )
                }
            }
            val videoProjection = projection + MediaStore.Video.Media.DURATION
            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                videoProjection,
                null,
                null,
                sort,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    result += MediaItem(
                        id = "v$id",
                        uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                        name = cursor.getString(1).orEmpty(),
                        album = cursor.getString(2) ?: "Videos",
                        dateTaken = maxOf(cursor.getLong(3), cursor.getLong(4) * 1000L),
                        mimeType = cursor.getString(5) ?: "video/mp4",
                        size = cursor.getLong(6),
                        width = cursor.getInt(7),
                        height = cursor.getInt(8),
                        durationMs = cursor.getLong(9),
                        isVideo = true,
                    )
                }
            }
            sortMediaItems(result)
        }

    /** SAF folder listing used when media permission is denied. */
    fun querySafFolder(treeUri: Uri, folderDocumentId: String): Result<List<MediaItem>> =
        runCatching {
            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderDocumentId)
            val projection =
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                )
            val album = displayName(treeUri, folderDocumentId) ?: folderDocumentId.substringAfterLast('/')
            val result = mutableListOf<MediaItem>()
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0)
                    val mime = cursor.getString(2) ?: ""
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    if (isDir || mime.startsWith("image/") || mime.startsWith("video/")) {
                        result += MediaItem(
                            id = docId,
                            uri = documentUri(treeUri, docId),
                            name = cursor.getString(1).orEmpty(),
                            album = album,
                            dateTaken = cursor.getLong(4),
                            mimeType = mime,
                            size = cursor.getLong(3),
                            isVideo = mime.startsWith("video/"),
                            isDirectory = isDir,
                            safDocumentId = docId,
                        )
                    }
                }
            }
            val (dirs, media) = result.partition { it.isDirectory }
            dirs.sortedBy { it.name.lowercase(Locale.ROOT) } + sortMediaItems(media)
        }

    /** Bounded bitmap decode with an LRU cache (thumbnails and viewer). */
    suspend fun bitmap(item: MediaItem, maxDimension: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            val uri = item.uri ?: return@withContext null
            val key = "$uri|$maxDimension"
            cache.get(key)?.let { return@withContext it }
            val decoded =
                runCatching {
                    if (Build.VERSION.SDK_INT >= 29 && !item.isDirectory) {
                        resolver.loadThumbnail(uri, Size(maxDimension, maxDimension), null)
                    } else {
                        decodeBounded(uri, maxDimension)
                    }
                }.getOrElse { e ->
                    Log.e("OrboGallery", "decode failed for ${item.name}", e)
                    null
                }
            if (decoded != null) cache.put(key, decoded)
            decoded
        }

    private fun decodeBounded(uri: Uri, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / sample > maxDimension) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}
