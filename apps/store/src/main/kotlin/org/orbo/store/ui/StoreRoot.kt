package org.orbo.store.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.orbo.designkit.ui.OrboCircleBackground
import org.orbo.store.R
import org.orbo.store.data.Catalog
import org.orbo.store.data.CatalogApp
import org.orbo.store.data.CatalogRejectedException
import org.orbo.store.data.StoreRepository

@Composable
fun StoreRoot(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val viewModel: StoreViewModel =
    viewModel { StoreViewModel(StoreRepository(context.applicationContext)) }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val canInstall =
    if (Build.VERSION.SDK_INT >= 26) context.packageManager.canRequestPackageInstalls() else true
  val invalidCatalogText = stringResource(R.string.invalid_catalog)
  val invalidSignatureText = stringResource(R.string.invalid_signature)
  val catalogRejectedText = stringResource(R.string.catalog_rejected)
  val hashMismatchText = stringResource(R.string.hash_mismatch)
  val apkRejectedText = stringResource(R.string.apk_rejected)
  val downloadFailedText = stringResource(R.string.download_failed)
  val installNeededText = stringResource(R.string.install_permission_needed)
  val loadingText = stringResource(R.string.downloading)
  val loadText = stringResource(R.string.load_catalog)

  var url by rememberSaveable { mutableStateOf(viewModel.loadSavedUrl()) }
  var catalog by remember { mutableStateOf<Catalog?>(null) }
  var busy by remember { mutableStateOf<String?>(null) }
  var message by remember { mutableStateOf<String?>(null) }

  fun show(msg: String) {
    message = msg
    scope.launch { snackbarHostState.showSnackbar(msg) }
  }

  fun load() {
    val target = url.trim()
    if (target.isEmpty()) {
      show(invalidCatalogText)
      return
    }
    viewModel.saveUrl(target)
    busy = "__catalog__"
    scope.launch {
      val result = viewModel.loadCatalog(target)
      busy = null
      result.onSuccess { loaded ->
        catalog = loaded
        show("${loaded.apps.size} apps")
      }.onFailure { error ->
        Log.e("OrboStore", "catalog load failed", error)
        catalog = null
        show(
          when {
            error is CatalogRejectedException -> catalogRejectedText
            error is SecurityException -> invalidSignatureText
            else -> invalidCatalogText
          }
        )
      }
    }
  }

  fun downloadAndInstall(app: CatalogApp) {
    if (!canInstall) {
      show(installNeededText)
      return
    }
    busy = app.packageName
    scope.launch {
      val result = viewModel.downloadVerifiedApk(app)
      busy = null
      result.onSuccess { file ->
        try {
          val uri = viewModel.apkUri(file)
          val intent =
            Intent(Intent.ACTION_VIEW).apply {
              setDataAndType(uri, "application/vnd.android.package-archive")
              addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
          context.startActivity(intent)
        } catch (_: Exception) {
          show(installNeededText)
        }
      }.onFailure { error ->
        show(
          when {
            error is SecurityException -> apkRejectedText
            error.message?.contains("SHA-256", ignoreCase = true) == true -> hashMismatchText
            else -> downloadFailedText
          }
        )
      }
    }
  }

  fun openInstallSettings() {
    try {
      val intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
          .setData(Uri.parse("package:${context.packageName}"))
      context.startActivity(intent)
    } catch (_: Exception) {
      try {
        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
      } catch (_: Exception) {
        show(installNeededText)
      }
    }
  }

  Scaffold(
    modifier = modifier,
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { padding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding),
    ) {
      OrboCircleBackground()
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 20.dp),
      ) {
        Spacer(modifier = Modifier.height(24.dp))
        Text(
          text = stringResource(R.string.store_title),
          style = MaterialTheme.typography.headlineLarge,
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
          value = url,
          onValueChange = { url = it },
          label = { Text(stringResource(R.string.catalog_url_label)) },
          placeholder = { Text(stringResource(R.string.catalog_url_hint)) },
          singleLine = true,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth(),
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
              unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
              focusedBorderColor = MaterialTheme.colorScheme.onBackground,
              unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
          onClick = { load() },
          enabled = busy == null,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text(if (busy == "__catalog__") loadingText else loadText)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = stringResource(R.string.privacy_note),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onBackground,
          modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
        )
        if (!canInstall) {
          Spacer(modifier = Modifier.height(8.dp))
          TextButton(
            onClick = { openInstallSettings() },
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text(
              stringResource(R.string.install_permission_needed),
              color = MaterialTheme.colorScheme.onBackground,
            )
          }
        }
        Spacer(modifier = Modifier.height(12.dp))
        val current = catalog
        if (current == null) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = message ?: stringResource(R.string.empty_catalog),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onBackground,
              modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            )
          }
        } else {
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
          ) {
            items(current.apps, key = { it.packageName }) { app ->
              val installed = viewModel.installedVersion(app.packageName)
              StoreAppRow(
                app = app,
                installed = installed,
                busy = busy == app.packageName,
                onDownload = { downloadAndInstall(app) },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StoreAppRow(
  app: CatalogApp,
  installed: String?,
  busy: Boolean,
  onDownload: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .padding(16.dp),
  ) {
    Text(
      text = app.name,
      style = MaterialTheme.typography.titleMedium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Text(
      text = app.packageName,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = stringResource(R.string.version_label, app.versionName),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = stringResource(
        R.string.installed_label,
        installed ?: stringResource(R.string.not_installed),
      ),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onBackground,
    )
    Text(
      text = stringResource(R.string.permissions_label, app.permissions.joinToString(", ").ifEmpty { "none" }),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Button(
      onClick = onDownload,
      enabled = !busy,
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp),
      shape = RoundedCornerShape(8.dp),
    ) {
      Text(if (busy) stringResource(R.string.downloading) else stringResource(R.string.download_install))
    }
  }
}
