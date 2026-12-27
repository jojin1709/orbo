package org.orbo.gallery.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.orbo.designkit.ui.OrboCircleBackground
import org.orbo.gallery.R
import org.orbo.gallery.data.GalleryRepository
import org.orbo.gallery.data.MediaItem
import org.orbo.gallery.data.groupByAlbum
import org.orbo.gallery.data.groupByMonth
import org.orbo.gallery.ui.GalleryViewModel.Companion.FULL_DIMENSION
import org.orbo.gallery.ui.GalleryViewModel.Companion.THUMB_DIMENSION
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Mode { PERMISSION, MEDIA, SAF }
private enum class Tab { TIMELINE, ALBUMS }

private data class FolderRef(val documentId: String, val name: String)

private val folderStackSaver =
  listSaver<List<FolderRef>, String>(
    save = { list -> list.flatMap { listOf(it.documentId, it.name) } },
    restore = { saved -> saved.chunked(2).map { FolderRef(it[0], it[1]) } },
  )

@Composable
fun GalleryRoot(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val viewModel: GalleryViewModel =
    viewModel { GalleryViewModel(GalleryRepository(context.applicationContext)) }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val operationFailedText = stringResource(R.string.operation_failed)

  val requiredPermissions =
    remember {
      if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
      } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
      }
    }
  fun hasPermission(): Boolean =
    requiredPermissions.all {
      ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

  var mode by rememberSaveable {
    mutableStateOf(if (hasPermission()) Mode.MEDIA else Mode.PERMISSION)
  }
  var deniedOnce by rememberSaveable { mutableStateOf(false) }
  var tab by rememberSaveable { mutableStateOf(Tab.TIMELINE) }
  var albumName by rememberSaveable { mutableStateOf<String?>(null) }
  var refreshSignal by remember { mutableIntStateOf(0) }
  var entries by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
  var viewerId by remember { mutableStateOf<String?>(null) }

  val savedTree = remember { viewModel.loadSavedTree() }
  var safTreeUriString by rememberSaveable {
    mutableStateOf(savedTree?.first?.toString())
  }
  var safStack by rememberSaveable(stateSaver = folderStackSaver) {
    mutableStateOf(
      if (savedTree != null) {
        val docId = DocumentsContract.getTreeDocumentId(savedTree.first)
        listOf(FolderRef(docId, savedTree.second.ifBlank { docId.substringAfterLast('/') }))
      } else {
        emptyList()
      },
    )
  }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
      val granted = result.values.all { it }
      if (granted) {
        mode = Mode.MEDIA
        albumName = null
        refreshSignal++
      } else {
        deniedOnce = true
      }
    }

  val treePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
      if (uri != null) {
        try {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
          )
        } catch (_: Exception) {
        }
        val (docId, name) = viewModel.rootFolder(uri)
        viewModel.saveTree(uri, name)
        safTreeUriString = uri.toString()
        safStack = listOf(FolderRef(docId, name))
        albumName = null
        mode = Mode.SAF
        refreshSignal++
      }
    }

  val safTreeUri = safTreeUriString?.let { Uri.parse(it) }
  val safFolder = safStack.lastOrNull()

  LaunchedEffect(mode, refreshSignal, safTreeUriString, safFolder?.documentId) {
    if (mode == Mode.MEDIA) {
      val result = viewModel.queryMedia()
      if (result.isSuccess) {
        entries = result.getOrThrow()
      } else {
        mode = Mode.PERMISSION
        entries = emptyList()
      }
    } else if (mode == Mode.SAF && safTreeUri != null && safFolder != null) {
      val result = viewModel.querySafFolder(safTreeUri, safFolder.documentId)
      if (result.isSuccess) {
        entries = result.getOrThrow()
      } else {
        viewModel.clearTree()
        safTreeUriString = null
        safStack = emptyList()
        entries = emptyList()
        mode = Mode.PERMISSION
        snackbarHostState.showSnackbar(operationFailedText)
      }
    } else {
      entries = emptyList()
    }
  }

  fun shareItem(item: MediaItem) {
    val uri = item.uri ?: return
    Log.d("OrboGallery", "share clicked: $uri")
    try {
      val intent =
        Intent(Intent.ACTION_SEND).apply {
          type = item.mimeType.ifEmpty { "application/octet-stream" }
          putExtra(Intent.EXTRA_STREAM, uri)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      context.startActivity(Intent.createChooser(intent, null))
    } catch (e: Exception) {
      Log.e("OrboGallery", "share failed", e)
      scope.launch { snackbarHostState.showSnackbar(operationFailedText) }
    }
  }

  fun openItem(item: MediaItem) {
    if (item.isDirectory) {
      if (mode == Mode.SAF) {
        safStack = safStack + FolderRef(item.safDocumentId ?: item.id, item.name)
      }
      return
    }
    val uri = item.uri ?: return
    if (item.isVideo || !item.mimeType.startsWith("image/")) {
      try {
        val intent =
          Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          }
        context.startActivity(Intent.createChooser(intent, null))
      } catch (e: Exception) {
        Log.e("OrboGallery", "open failed", e)
        scope.launch { snackbarHostState.showSnackbar(operationFailedText) }
      }
    } else {
      viewerId = item.id
    }
  }

  val loadBitmap: suspend (MediaItem, Int) -> Bitmap? = { item, dim -> viewModel.bitmap(item, dim) }
  val mediaOnly = remember(entries) { entries.filter { !it.isDirectory } }
  val viewerItem = mediaOnly.firstOrNull { it.id == viewerId }
  BackHandler(enabled = viewerItem != null) { viewerId = null }
  BackHandler(enabled = viewerItem == null && albumName != null) { albumName = null }
  BackHandler(enabled = viewerItem == null && albumName == null && mode == Mode.SAF && safStack.size > 1) {
    safStack = safStack.dropLast(1)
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
      when (mode) {
        Mode.PERMISSION -> {
          Column(
            modifier = Modifier
              .fillMaxSize()
              .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Text(
              text = stringResource(R.string.gallery_title),
              style = MaterialTheme.typography.headlineLarge,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
              text = stringResource(R.string.permission_title),
              style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = stringResource(R.string.permission_body),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (deniedOnce) {
              Spacer(modifier = Modifier.height(12.dp))
              Text(
                text = stringResource(R.string.denied_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
            Spacer(modifier = Modifier.height(24.dp))
            Button(
              onClick = { permissionLauncher.launch(requiredPermissions) },
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              Text(stringResource(R.string.allow_access))
            }
            Spacer(modifier = Modifier.height(12.dp))
            TextButton(
              onClick = { treePicker.launch(null) },
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            ) {
              Text(
                stringResource(R.string.pick_folder),
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
          }
        }
        Mode.MEDIA, Mode.SAF -> {
          val currentAlbum = albumName
          val visible =
            if (mode == Mode.MEDIA && currentAlbum != null) {
              entries.filter { it.album == currentAlbum }
            } else {
              entries
            }
          Column(
            modifier = Modifier
              .fillMaxSize()
              .padding(horizontal = 20.dp),
          ) {
            Spacer(modifier = Modifier.height(24.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = stringResource(R.string.gallery_title),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.weight(1f),
              )
              if (mode == Mode.SAF) {
                TextButton(
                  onClick = { treePicker.launch(null) },
                  modifier = Modifier.heightIn(min = 48.dp),
                ) {
                  Text(
                    stringResource(R.string.choose_folder),
                    color = MaterialTheme.colorScheme.onBackground,
                  )
                }
              }
            }
            if (mode == Mode.MEDIA && currentAlbum == null) {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tab.entries.forEach { t ->
                  val selected = tab == t
                  TextButton(
                    onClick = { tab = t },
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) {
                    Text(
                      text =
                        stringResource(
                          if (t == Tab.TIMELINE) R.string.timeline_tab else R.string.albums_tab,
                        ),
                      color =
                        if (selected) MaterialTheme.colorScheme.onBackground
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
            val title =
              when {
                mode == Mode.SAF -> safFolder?.name.orEmpty()
                currentAlbum != null -> currentAlbum
                else -> null
              }
            if (title != null) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = title,
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                if (mode == Mode.SAF && safStack.size > 1) {
                  TextButton(
                    onClick = { safStack = safStack.dropLast(1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) {
                    Text(
                      stringResource(R.string.up_action),
                      color = MaterialTheme.colorScheme.onBackground,
                    )
                  }
                }
              }
            }
            val showAlbums = mode == Mode.MEDIA && tab == Tab.ALBUMS && currentAlbum == null
            if (visible.isEmpty()) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = stringResource(R.string.empty_gallery),
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            } else if (showAlbums) {
              val albums = remember(visible) { groupByAlbum(visible) }
              LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                gridItems(albums, key = { it.name }) { album ->
                  AlbumTile(
                    album = album,
                    onOpen = { albumName = album.name },
                    bitmapLoader = loadBitmap,
                  )
                }
              }
            } else {
              val sections = remember(visible) { groupByMonth(visible) }
              LazyColumn(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                sections.forEach { section ->
                  if (currentAlbum == null && mode == Mode.MEDIA) {
                    item(key = "h:${section.label}") {
                      Text(
                        text = section.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 8.dp),
                      )
                    }
                  }
                  val rows = section.items.chunked(3)
                  items(rows.size, key = { "${section.label}:$it" }) { index ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                      rows[index].forEach { item ->
                        MediaTile(
                          item = item,
                          modifier = Modifier.weight(1f),
                          onClick = { openItem(item) },
                          bitmapLoader = loadBitmap,
                        )
                      }
                      repeat(3 - rows[index].size) { Spacer(modifier = Modifier.weight(1f)) }
                    }
                  }
                }
              }
            }
          }
        }
      }
      viewerItem?.let { item ->
        val index = mediaOnly.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
        ViewerOverlay(
          item = item,
          position = "${index + 1} / ${mediaOnly.size}",
          onClose = { viewerId = null },
          onPrevious = {
            val prev = (index - 1 + mediaOnly.size) % mediaOnly.size
            viewerId = mediaOnly[prev].id
          },
          onNext = {
            val next = (index + 1) % mediaOnly.size
            viewerId = mediaOnly[next].id
          },
          onShare = { shareItem(item) },
          bitmapLoader = loadBitmap,
        )
      }
    }
  }
}

@Composable
private fun MediaTile(
  item: MediaItem,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
  bitmapLoader: suspend (MediaItem, Int) -> Bitmap?,
) {
  var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(item.id, item.uri) {
    bitmap = if (item.isDirectory) null else bitmapLoader(item, THUMB_DIMENSION)
  }
  Box(
    modifier = modifier
      .aspectRatio(1f)
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    val bmp = bitmap
    if (bmp != null) {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = item.name,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      Text(
        text = if (item.isDirectory) item.name else item.name.take(12),
        style =
          if (item.isDirectory) MaterialTheme.typography.titleMedium
          else MaterialTheme.typography.bodySmall,
        color =
          if (item.isDirectory) MaterialTheme.colorScheme.onBackground
          else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(6.dp),
      )
    }
    if (item.isVideo && bmp != null) {
      Text(
        text = stringResource(R.string.video_label),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier
          .align(Alignment.BottomStart)
          .padding(6.dp),
      )
    }
  }
}

@Composable
private fun AlbumTile(
  album: org.orbo.gallery.data.Album,
  onOpen: () -> Unit,
  bitmapLoader: suspend (MediaItem, Int) -> Bitmap?,
) {
  val cover = album.cover
  var bitmap by remember(album.name) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(album.name, cover?.id) {
    if (cover != null && !cover.isDirectory) {
      bitmap = bitmapLoader(cover, THUMB_DIMENSION)
    }
  }
  Column(
    modifier = Modifier
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .clickable(onClick = onOpen)
      .padding(8.dp),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(RoundedCornerShape(8.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center,
    ) {
      val bmp = bitmap
      if (bmp != null) {
        Image(
          bitmap = bmp.asImageBitmap(),
          contentDescription = album.name,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        Text(
          text = album.name.take(16),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text = album.name,
      style = MaterialTheme.typography.titleMedium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Text(
      text = stringResource(R.string.album_count, album.items.size),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun ViewerOverlay(
  item: MediaItem,
  position: String,
  onClose: () -> Unit,
  onPrevious: () -> Unit,
  onNext: () -> Unit,
  onShare: () -> Unit,
  bitmapLoader: suspend (MediaItem, Int) -> Bitmap?,
) {
  var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(item.id, item.uri) {
    bitmap = bitmapLoader(item, FULL_DIMENSION)
  }
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background),
  ) {
    val bmp = bitmap
    if (bmp != null) {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = item.name,
        contentScale = ContentScale.Fit,
        modifier = Modifier
          .fillMaxSize()
          .padding(vertical = 72.dp),
      )
    } else {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
          text = stringResource(R.string.operation_failed),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onBackground,
        )
      }
    }
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(
        onClick = onClose,
        modifier = Modifier.heightIn(min = 48.dp),
      ) {
        Text(stringResource(R.string.close_action), color = MaterialTheme.colorScheme.onBackground)
      }
      Text(
        text = "$position · ${item.name}",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      TextButton(
        onClick = onShare,
        modifier = Modifier.heightIn(min = 48.dp),
      ) {
        Text(stringResource(R.string.share_action), color = MaterialTheme.colorScheme.onBackground)
      }
    }
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .align(Alignment.BottomCenter)
        .padding(horizontal = 8.dp, vertical = 16.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = onPrevious, modifier = Modifier.heightIn(min = 48.dp)) {
        Text("\u2190", color = MaterialTheme.colorScheme.onBackground)
      }
      Text(
        text = formatDate(item.dateTaken),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      TextButton(onClick = onNext, modifier = Modifier.heightIn(min = 48.dp)) {
        Text("\u2192", color = MaterialTheme.colorScheme.onBackground)
      }
    }
  }
}

private fun formatDate(millis: Long): String =
  SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))
