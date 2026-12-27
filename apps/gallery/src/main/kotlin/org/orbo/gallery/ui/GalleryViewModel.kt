package org.orbo.gallery.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import org.orbo.gallery.data.GalleryRepository
import org.orbo.gallery.data.MediaItem

class GalleryViewModel(private val repository: GalleryRepository) : ViewModel() {

    fun loadSavedTree(): Pair<Uri, String>? = repository.loadSavedTree()

    fun saveTree(uri: Uri, name: String) = repository.saveTree(uri, name)

    fun clearTree() = repository.clearTree()

    fun rootFolder(treeUri: Uri): Pair<String, String> = repository.rootFolder(treeUri)

    fun documentUri(treeUri: Uri, documentId: String): Uri =
        repository.documentUri(treeUri, documentId)

    fun queryMedia(): Result<List<MediaItem>> = repository.queryMedia()

    fun querySafFolder(treeUri: Uri, folderDocumentId: String): Result<List<MediaItem>> =
        repository.querySafFolder(treeUri, folderDocumentId)

    suspend fun bitmap(item: MediaItem, maxDimension: Int) =
        repository.bitmap(item, maxDimension)

    companion object {
        const val THUMB_DIMENSION = GalleryRepository.THUMB_DIMENSION
        const val FULL_DIMENSION = GalleryRepository.FULL_DIMENSION
    }
}
