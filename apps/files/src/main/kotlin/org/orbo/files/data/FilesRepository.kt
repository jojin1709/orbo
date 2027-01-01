package org.orbo.files.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest

/**
 * SAF-only file access. Everything goes through the user-picked tree URI
 * and DocumentsContract/ContentResolver — no storage permissions, no
 * direct file paths, no network.
 */
class FilesRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    companion object {
        private const val PREFS = "orbo_files"
        private const val KEY_TREE_URI = "tree_uri"
        private const val KEY_TREE_NAME = "tree_name"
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

    fun rootFolder(treeUri: Uri): FolderRef {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        return FolderRef(docId, displayName(treeUri, docId) ?: docId.substringAfterLast('/'))
    }

    fun displayName(treeUri: Uri, documentId: String): String? {
        return runCatching {
            resolver
                .query(
                    documentUri(treeUri, documentId),
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null,
                )
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(0)
                    } else {
                        null
                    }
                }
        }.getOrNull()
    }

    suspend fun loadChildren(treeUri: Uri, parentDocumentId: String): Result<List<FileEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val childrenUri =
                    DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
                val projection =
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    )
                val result = mutableListOf<FileEntry>()
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val mime = cursor.getString(2) ?: ""
                        result += FileEntry(
                            documentId = cursor.getString(0),
                            name = cursor.getString(1) ?: "",
                            mimeType = mime,
                            size = cursor.getLong(3),
                            lastModified = cursor.getLong(4),
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        )
                    }
                }
                result
            }
        }

    suspend fun createFolder(treeUri: Uri, parentDocumentId: String, name: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                DocumentsContract.createDocument(
                    resolver,
                    documentUri(treeUri, parentDocumentId),
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    name,
                ) != null
            }.getOrDefault(false)
        }

    suspend fun rename(treeUri: Uri, entry: FileEntry, newName: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                DocumentsContract.renameDocument(
                    resolver,
                    documentUri(treeUri, entry.documentId),
                    newName,
                ) != null
            }.getOrElse {
                runCatching {
                    val uri = documentUri(treeUri, entry.documentId)
                    val values = ContentValues()
                    values.put(DocumentsContract.Document.COLUMN_DISPLAY_NAME, newName)
                    resolver.update(uri, values, null, null) > 0
                }.getOrDefault(false)
            }
        }

    /** Names present in a folder's children (for never-overwrite naming). */
    private suspend fun childNames(treeUri: Uri, folderDocumentId: String): Set<String> {
        val result = loadChildren(treeUri, folderDocumentId)
        return if (result.isSuccess) result.getOrThrow().map { it.name }.toSet() else emptySet()
    }

    private class CopiedFile(val uri: Uri, val sha256: String)

    private fun sha256Hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    /** SHA-256 of a document's current contents, or null if it can't be read. */
    private fun sha256Of(uri: Uri): String? {
        return runCatching {
            val input = resolver.openInputStream(uri) ?: return null
            input.use { stream ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(8192)
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
                sha256Hex(digest.digest())
            }
        }.getOrNull()
    }

    /**
     * Streams [source] into a NEW document in the destination folder.
     * The destination name is uniquified (never overwrites) and the
     * copy is verified by size; on any failure (including a null output
     * stream) the partial copy is deleted and the source is untouched.
     */
    private suspend fun copyFileInternal(
        treeUri: Uri,
        source: FileEntry,
        destinationTreeUri: Uri,
        destinationFolderDocumentId: String,
    ): CopiedFile? =
        withContext(Dispatchers.IO) {
            runCatching {
                val sourceUri = documentUri(treeUri, source.documentId)
                val sourceStream = resolver.openInputStream(sourceUri) ?: return@runCatching null
                sourceStream.use { input ->
                    val destParentUri = documentUri(destinationTreeUri, destinationFolderDocumentId)
                    val destName =
                        uniqueName(
                            childNames(destinationTreeUri, destinationFolderDocumentId),
                            source.name,
                        )
                    val newUri =
                        DocumentsContract.createDocument(
                            resolver,
                            destParentUri,
                            source.mimeType.ifEmpty { "application/octet-stream" },
                            destName,
                        ) ?: return@runCatching null
                    var copied = 0L
                    val digest = MessageDigest.getInstance("SHA-256")
                    try {
                        // A null output stream means the destination cannot be
                        // written: fail the copy instead of reporting success.
                        val output = resolver.openOutputStream(newUri)
                            ?: throw IOException("destination cannot be opened")
                        output.use { out ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                digest.update(buffer, 0, n)
                                copied += n.toLong()
                            }
                            out.flush()
                        }
                    } catch (e: Exception) {
                        runCatching { DocumentsContract.deleteDocument(resolver, newUri) }
                        return@runCatching null
                    }
                    if (copied != source.size) {
                        runCatching { DocumentsContract.deleteDocument(resolver, newUri) }
                        return@runCatching null
                    }
                    CopiedFile(newUri, sha256Hex(digest.digest()))
                }
            }.getOrNull()
        }

    suspend fun copyFile(
        treeUri: Uri,
        source: FileEntry,
        destinationTreeUri: Uri,
        destinationFolderDocumentId: String,
    ): Boolean = copyFileInternal(treeUri, source, destinationTreeUri, destinationFolderDocumentId) != null

    /**
     * Copies like [copyFile], then verifies the stored copy's SHA-256 against
     * the bytes read from the source, and deletes the original ONLY when they
     * match. If verification fails the bad copy is removed and the source
     * stays in place.
     */
    suspend fun moveFile(
        treeUri: Uri,
        source: FileEntry,
        destinationTreeUri: Uri,
        destinationFolderDocumentId: String,
    ): Boolean {
        val copied = copyFileInternal(treeUri, source, destinationTreeUri, destinationFolderDocumentId)
            ?: return false
        return withContext(Dispatchers.IO) {
            runCatching {
                if (sha256Of(copied.uri) != copied.sha256) {
                    runCatching { DocumentsContract.deleteDocument(resolver, copied.uri) }
                    return@runCatching false
                }
                DocumentsContract.deleteDocument(
                    resolver,
                    documentUri(treeUri, source.documentId),
                )
            }.getOrDefault(false)
        }
    }

    suspend fun deleteDocument(treeUri: Uri, documentId: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                DocumentsContract.deleteDocument(
                    resolver,
                    documentUri(treeUri, documentId),
                )
            }.getOrDefault(false)
        }
}
