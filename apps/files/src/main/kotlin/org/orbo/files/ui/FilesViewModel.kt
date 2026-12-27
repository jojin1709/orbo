package org.orbo.files.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import org.orbo.files.data.FileEntry
import org.orbo.files.data.FilesRepository
import org.orbo.files.data.FolderRef

class FilesViewModel(private val repository: FilesRepository) : ViewModel() {

    fun loadSavedTree(): Pair<Uri, String>? = repository.loadSavedTree()

    fun saveTree(uri: Uri, name: String) = repository.saveTree(uri, name)

    fun clearTree() = repository.clearTree()

    fun rootFolder(treeUri: Uri): FolderRef = repository.rootFolder(treeUri)

    fun documentUri(treeUri: Uri, documentId: String): Uri =
        repository.documentUri(treeUri, documentId)

    suspend fun loadChildren(treeUri: Uri, parentDocumentId: String): Result<List<FileEntry>> =
        repository.loadChildren(treeUri, parentDocumentId)

    suspend fun createFolder(treeUri: Uri, parentDocumentId: String, name: String): Boolean =
        repository.createFolder(treeUri, parentDocumentId, name)

    suspend fun rename(treeUri: Uri, entry: FileEntry, newName: String): Boolean =
        repository.rename(treeUri, entry, newName)

    suspend fun copyFile(
        treeUri: Uri,
        source: FileEntry,
        destinationTreeUri: Uri,
        destinationFolderDocumentId: String,
    ): Boolean =
        repository.copyFile(treeUri, source, destinationTreeUri, destinationFolderDocumentId)

    suspend fun moveFile(
        treeUri: Uri,
        source: FileEntry,
        destinationTreeUri: Uri,
        destinationFolderDocumentId: String,
    ): Boolean =
        repository.moveFile(treeUri, source, destinationTreeUri, destinationFolderDocumentId)

    suspend fun deleteDocument(treeUri: Uri, documentId: String): Boolean =
        repository.deleteDocument(treeUri, documentId)
}
