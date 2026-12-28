package org.orbo.store.ui

import androidx.lifecycle.ViewModel
import org.orbo.store.data.Catalog
import org.orbo.store.data.CatalogApp
import org.orbo.store.data.StoreRepository
import java.io.File

class StoreViewModel(private val repository: StoreRepository) : ViewModel() {

    fun loadSavedUrl(): String = repository.loadSavedUrl()

    fun saveUrl(url: String) = repository.saveUrl(url)

    fun installedVersion(packageName: String): String? = repository.installedVersion(packageName)

    suspend fun loadCatalog(url: String): Result<Catalog> = repository.loadCatalog(url)

    suspend fun downloadVerifiedApk(app: CatalogApp): Result<File> =
        repository.downloadVerifiedApk(app)

    fun apkUri(file: File) = repository.apkUri(file)
}
