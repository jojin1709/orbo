package org.orbo.files.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.orbo.designkit.ui.OrboCircleBackground
import org.orbo.files.R
import org.orbo.files.data.FileEntry
import org.orbo.files.data.FilesRepository
import org.orbo.files.data.FolderRef
import org.orbo.files.data.SortMode
import org.orbo.files.data.filterEntries
import org.orbo.files.data.sortEntries
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val folderStackSaver =
  listSaver<List<FolderRef>, String>(
    save = { list -> list.flatMap { listOf(it.documentId, it.name) } },
    restore = { saved -> saved.chunked(2).map { FolderRef(it[0], it[1]) } },
  )

@Composable
fun FilesRoot(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val viewModel: FilesViewModel =
    viewModel { FilesViewModel(FilesRepository(context.applicationContext)) }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val operationFailedText = stringResource(R.string.operation_failed)
  val nameExistsText = stringResource(R.string.name_exists)
  val copiedMsg = stringResource(R.string.copied_msg)
  val movedMsg = stringResource(R.string.moved_msg)
  val deletedMsg = stringResource(R.string.deleted_msg)
  val showMessage: (String) -> Unit = { message ->
    scope.launch { snackbarHostState.showSnackbar(message) }
  }

  val initialSaved = remember { viewModel.loadSavedTree() }
  var treeUriString by rememberSaveable {
    mutableStateOf(initialSaved?.first?.toString())
  }
  var stack by rememberSaveable(stateSaver = folderStackSaver) {
    mutableStateOf(
      if (initialSaved != null) {
        listOf(
          FolderRef(
            DocumentsContract.getTreeDocumentId(initialSaved.first),
            initialSaved.second.ifBlank { DocumentsContract.getTreeDocumentId(initialSaved.first).substringAfterLast('/') },
          ),
        )
      } else {
        emptyList()
      },
    )
  }
  var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
  var query by rememberSaveable { mutableStateOf("") }
  var sortModeName by rememberSaveable { mutableStateOf(SortMode.NAME.name) }
  val sortMode =
    runCatching { SortMode.valueOf(sortModeName) }.getOrDefault(SortMode.NAME)
  var refreshSignal by remember { mutableIntStateOf(0) }
  var selectedEntry by remember { mutableStateOf<FileEntry?>(null) }
  var showNewFolder by rememberSaveable { mutableStateOf(false) }
  var newFolderName by rememberSaveable { mutableStateOf("") }
  var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
  var renameDraft by rememberSaveable(renameTarget?.documentId) {
    mutableStateOf(renameTarget?.name.orEmpty())
  }
  var copyTarget by remember { mutableStateOf<FileEntry?>(null) }
  var moveTarget by remember { mutableStateOf<FileEntry?>(null) }
  var deleteTarget by remember { mutableStateOf<FileEntry?>(null) }
  var pendingCopy by remember { mutableStateOf<FileEntry?>(null) }
  var pendingMove by remember { mutableStateOf<FileEntry?>(null) }
  var destUriString by remember { mutableStateOf<String?>(null) }

  val treePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
      if (uri != null) {
        try {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
          )
        } catch (e: SecurityException) {
          try {
            context.contentResolver.takePersistableUriPermission(
              uri,
              Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
          } catch (_: Exception) {
          }
        } catch (_: Exception) {
        }
        val root = viewModel.rootFolder(uri)
        viewModel.saveTree(uri, root.name)
        treeUriString = uri.toString()
        stack = listOf(root)
        query = ""
        refreshSignal++
      }
    }

  val treeUri = treeUriString?.let { Uri.parse(it) }
  val currentFolder = stack.lastOrNull()

  val destTreePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
      if (uri != null) {
        val target = pendingCopy ?: pendingMove
        if (target != null) {
          val tree = treeUri
          if (tree != null) {
            scope.launch {
              val root = viewModel.rootFolder(uri)
              val ok = if (pendingCopy != null) {
                viewModel.copyFile(tree, target, uri, root.documentId)
              } else {
                viewModel.moveFile(tree, target, uri, root.documentId)
              }
              if (ok) {
                showMessage(if (pendingCopy != null) copiedMsg else movedMsg)
              } else {
                showMessage(operationFailedText)
              }
              refreshSignal++
            }
          }
        }
      }
    }

  LaunchedEffect(treeUriString, currentFolder?.documentId, refreshSignal) {
    val uri = treeUri
    val parent = currentFolder
    if (uri == null || parent == null) {
      entries = emptyList()
      return@LaunchedEffect
    }
    val result = viewModel.loadChildren(uri, parent.documentId)
    if (result.isSuccess) {
      entries = result.getOrThrow()
    } else {
      viewModel.clearTree()
      treeUriString = null
      stack = emptyList()
      entries = emptyList()
      showMessage(operationFailedText)
    }
  }

  BackHandler(enabled = stack.size > 1) {
    stack = stack.dropLast(1)
    query = ""
  }

  fun requestCopy(entry: FileEntry) {
    if (entry.isDirectory) return
    copyTarget = entry
    pendingCopy = entry
    destTreePicker.launch(null)
  }

  fun requestMove(entry: FileEntry) {
    if (entry.isDirectory) return
    moveTarget = entry
    pendingMove = entry
    destTreePicker.launch(null)
  }

  fun shareEntry(entry: FileEntry) {
    val uri = treeUri ?: return
    try {
      val documentUri = viewModel.documentUri(uri, entry.documentId)
      val intent = Intent(Intent.ACTION_SEND).apply {
        setType(entry.mimeType.ifEmpty { "application/octet-stream" })
      }
      val chooser = Intent.createChooser(intent, null)
      context.startActivity(chooser)
    } catch (e: Exception) {
      showMessage(operationFailedText)
    }
  }

  fun openEntry(entry: FileEntry) {
    val uri = treeUri ?: return
    if (entry.isDirectory) {
      stack = stack + FolderRef(entry.documentId, entry.name)
      query = ""
    } else {
      try {
        val documentUri = viewModel.documentUri(uri, entry.documentId)
        val intent =
          Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(documentUri, entry.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
          }
        context.startActivity(Intent.createChooser(intent, null))
      } catch (e: Exception) {
        showMessage(operationFailedText)
      }
    }
  }

  val filtered = remember(entries, query, sortMode) {
    sortEntries(filterEntries(entries, query), sortMode)
  }
  val searchHintText = stringResource(R.string.search_hint)
  val sortLabel =
    stringResource(
      when (sortMode) {
        SortMode.NAME -> R.string.sort_name
        SortMode.SIZE -> R.string.sort_size
        SortMode.DATE -> R.string.sort_date
      },
    )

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
      if (treeUri == null || currentFolder == null) {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            text = stringResource(R.string.files_title),
            style = MaterialTheme.typography.headlineLarge,
          )
          Spacer(modifier = Modifier.height(16.dp))
          Text(
            text = stringResource(R.string.choose_folder_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(24.dp))
          Button(
            onClick = { treePicker.launch(null) },
            modifier = Modifier.heightIn(min = 56.dp),
            shape = RoundedCornerShape(8.dp),
          ) {
            Text(stringResource(R.string.choose_folder))
          }
        }
      } else {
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
              text = stringResource(R.string.files_title),
              style = MaterialTheme.typography.headlineLarge,
              modifier = Modifier.weight(1f),
            )
            TextButton(
              onClick = {
                sortModeName =
                  when (sortMode) {
                    SortMode.NAME -> SortMode.SIZE.name
                    SortMode.SIZE -> SortMode.DATE.name
                    SortMode.DATE -> SortMode.NAME.name
                  }
              },
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(
                stringResource(R.string.sort_label, sortLabel),
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
            TextButton(
              onClick = {
                newFolderName = ""
                showNewFolder = true
              },
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(
                stringResource(R.string.new_folder),
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
          }
          Text(
            text = currentFolder.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (stack.size > 1) {
            TextButton(
              onClick = {
                stack = stack.dropLast(1)
                query = ""
              },
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(
                stringResource(R.string.up_action),
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(searchHintText) },
            leadingIcon = { SearchGlyph(modifier = Modifier.size(20.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
              .fillMaxWidth()
              .semantics { contentDescription = searchHintText },
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedBorderColor = MaterialTheme.colorScheme.onBackground,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
              ),
          )
          if (filtered.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = stringResource(R.string.long_press_hint),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.height(12.dp))

          when {
            entries.isEmpty() -> {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = stringResource(R.string.empty_folder),
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            filtered.isEmpty() -> {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = stringResource(R.string.no_results, query),
                  style = MaterialTheme.typography.titleMedium,
                )
              }
            }
            else -> {
              LazyColumn(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                items(filtered, key = { it.documentId }) { entry ->
                  FileRow(
                    entry = entry,
                    onOpen = { openEntry(entry) },
                    onLongPress = { selectedEntry = entry },
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  selectedEntry?.let { entry ->
    AlertDialog(
      onDismissRequest = { selectedEntry = null },
      title = { Text(entry.name) },
      text = {
        Column {
          ActionRow(stringResource(R.string.open_action)) {
            selectedEntry = null
            openEntry(entry)
          }
          ActionRow(stringResource(R.string.rename_action)) {
            renameTarget = entry
            renameDraft = entry.name
            selectedEntry = null
          }
          if (!entry.isDirectory) {
            ActionRow(stringResource(R.string.copy_action)) {
              selectedEntry = null
              requestCopy(entry)
            }
            ActionRow(stringResource(R.string.move_action)) {
              selectedEntry = null
              requestMove(entry)
            }
            ActionRow(stringResource(R.string.share_action)) {
              selectedEntry = null
              shareEntry(entry)
            }
          }
          ActionRow(stringResource(R.string.delete_action)) {
            selectedEntry = null
            deleteTarget = entry
          }
        }
      },
      confirmButton = {
        TextButton(
          onClick = { selectedEntry = null },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.close_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
    )
  }

  if (showNewFolder && treeUri != null && currentFolder != null) {
    AlertDialog(
      onDismissRequest = { showNewFolder = false },
      title = { Text(stringResource(R.string.new_folder)) },
      text = {
        OutlinedTextField(
          value = newFolderName,
          onValueChange = { newFolderName = it },
          label = { Text(stringResource(R.string.folder_name_label)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            val name = newFolderName.trim()
            showNewFolder = false
            if (name.isEmpty()) return@TextButton
            if (entries.any { it.name == name }) {
              showMessage(nameExistsText)
              return@TextButton
            }
            scope.launch {
              val ok = viewModel.createFolder(treeUri!!, currentFolder.documentId, name)
              if (ok) {
                refreshSignal++
              } else {
                showMessage(operationFailedText)
              }
            }
          },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.create_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
      dismissButton = {
        TextButton(
          onClick = { showNewFolder = false },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.cancel_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
    )
  }

  val renameEntry = renameTarget
  if (renameEntry != null && treeUri != null) {
    AlertDialog(
      onDismissRequest = { renameTarget = null },
      title = { Text(stringResource(R.string.rename_action)) },
      text = {
        OutlinedTextField(
          value = renameDraft,
          onValueChange = { renameDraft = it },
          label = { Text(stringResource(R.string.new_name_label)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            val name = renameDraft.trim()
            renameTarget = null
            if (name.isEmpty() || name == renameEntry.name) return@TextButton
            if (entries.any { it.name == name && it.documentId != renameEntry.documentId }) {
              showMessage(nameExistsText)
              return@TextButton
            }
            scope.launch {
              val ok = viewModel.rename(treeUri!!, renameEntry, name)
              if (ok) {
                refreshSignal++
              } else {
                showMessage(operationFailedText)
              }
            }
          },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.rename_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
      dismissButton = {
        TextButton(
          onClick = { renameTarget = null },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.cancel_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
    )
  }

  val deleteTargetEntry = deleteTarget
  if (deleteTargetEntry != null && treeUri != null) {
    AlertDialog(
      onDismissRequest = { deleteTarget = null },
      title = { Text(stringResource(R.string.delete_confirm_title, deleteTargetEntry.name)) },
      text = { Text(stringResource(R.string.delete_confirm_body)) },
      confirmButton = {
        TextButton(
          onClick = {
            val entry = deleteTargetEntry
            deleteTarget = null
            scope.launch {
              val ok = viewModel.deleteDocument(treeUri!!, entry.documentId)
              if (ok) {
                refreshSignal++
                showMessage(deletedMsg)
              } else {
                showMessage(operationFailedText)
              }
            }
          },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.delete_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
      dismissButton = {
        TextButton(
          onClick = { deleteTarget = null },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.cancel_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      },
    )
  }
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
  TextButton(
    onClick = onClick,
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp),
  ) {
    Text(label, color = MaterialTheme.colorScheme.onBackground)
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(entry: FileEntry, onOpen: () -> Unit, onLongPress: () -> Unit) {
  val subtitle =
    if (entry.isDirectory) {
      stringResource(R.string.folder_subtitle)
    } else {
      val date =
        remember(entry.lastModified) {
          SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(entry.lastModified))
        }
      "${formatSize(entry.size)} · $date"
    }
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 56.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
      .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
      if (entry.isDirectory) {
        FolderGlyph(modifier = Modifier.size(28.dp))
      } else {
        FileGlyph(modifier = Modifier.size(24.dp))
      }
    }
    Spacer(modifier = Modifier.size(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = entry.name,
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

private fun formatSize(bytes: Long): String =
  when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
  }
