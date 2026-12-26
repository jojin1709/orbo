package org.orbo.notes.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.orbo.designkit.ui.OrboCircleBackground
import org.orbo.notes.R
import org.orbo.notes.data.Note
import org.orbo.notes.data.filterNotes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NotesListScreen(
  viewModel: NotesViewModel,
  restoreSignal: Int = 0,
  onOpen: (Long) -> Unit,
  onCreate: () -> Unit,
  onDeleteWithUndo: (Note) -> Unit = {},
  onShowMessage: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val notes by viewModel.notes.collectAsStateWithLifecycle()
  var query by rememberSaveable { mutableStateOf("") }
  val filtered = remember(notes, query) { filterNotes(notes, query) }
  val searchHintText = stringResource(R.string.search_hint)
  val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

  val exportLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
      if (uri != null) {
        scope.launch {
          try {
            val json = viewModel.buildExportJson(notes)
            withContext(Dispatchers.IO) {
              context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(java.nio.charset.StandardCharsets.UTF_8)) }
                ?: throw IllegalStateException("no output stream")
            }
            onShowMessage(context.getString(R.string.exported_msg, notes.size))
          } catch (e: Exception) {
            onShowMessage(context.getString(R.string.export_failed))
          }
        }
      }
    }

  val importLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        scope.launch {
          try {
            val text =
              withContext(Dispatchers.IO) {
                val input =
                  context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("no input stream")
                input.use { stream ->
                  val buffer = ByteArray(8192)
                  val out = java.io.ByteArrayOutputStream()
                  var total = 0L
                  while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > org.orbo.notes.data.NotesRepository.MAX_IMPORT_BYTES) {
                      throw IllegalArgumentException("import file too large")
                    }
                    out.write(buffer, 0, read)
                  }
                  String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8)
                }
              }
            val count = viewModel.importFromJson(text)
            onShowMessage(context.getString(R.string.imported_msg, count))
          } catch (e: Exception) {
            onShowMessage(context.getString(R.string.import_failed))
          }
        }
      }
    }

  Box(modifier = modifier.fillMaxSize()) {
    OrboCircleBackground()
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
          text = stringResource(R.string.notes_title),
          style = MaterialTheme.typography.headlineLarge,
          modifier = Modifier.weight(1f),
        )
        TextButton(
          onClick = { exportLauncher.launch("orbo-notes.json") },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.export_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
        TextButton(
          onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(
            stringResource(R.string.import_action),
            color = MaterialTheme.colorScheme.onBackground,
          )
        }
      }
      Spacer(modifier = Modifier.height(12.dp))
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
      Spacer(modifier = Modifier.height(16.dp))

      when {
        notes.isEmpty() -> {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            contentAlignment = Alignment.Center,
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = stringResource(R.string.no_notes),
                style = MaterialTheme.typography.titleMedium,
              )
              Spacer(modifier = Modifier.height(8.dp))
              Text(
                text = stringResource(R.string.no_notes_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
        filtered.isEmpty() -> {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            contentAlignment = Alignment.Center,
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = stringResource(R.string.no_results, query),
                style = MaterialTheme.typography.titleMedium,
              )
              Spacer(modifier = Modifier.height(8.dp))
              Text(
                text = stringResource(R.string.search_no_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
        else -> {
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            contentPadding = PaddingValues(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            items(filtered, key = { "${it.id}-$restoreSignal" }) { note ->
              val dismissState =
                androidx.compose.material3.rememberSwipeToDismissBoxState(
                  confirmValueChange = { value ->
                    if (value == SwipeToDismissBoxValue.EndToStart) {
                      onDeleteWithUndo(note)
                      true
                    } else {
                      false
                    }
                  },
                )
              SwipeToDismissBox(
                state = dismissState,
                backgroundContent = {
                  Box(
                    modifier = Modifier
                      .fillMaxSize()
                      .clip(RoundedCornerShape(8.dp))
                      .background(MaterialTheme.colorScheme.errorContainer)
                      .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterEnd,
                  ) {
                    Text(
                      text = stringResource(R.string.swipe_delete_hint),
                      style = MaterialTheme.typography.bodyLarge,
                      color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                  }
                },
              ) {
                NoteCard(
                  note = note,
                  onClick = { onOpen(note.id) },
                  onPin = { viewModel.setPinned(note, !note.pinned) },
                )
              }
            }
          }
        }
      }
    }

    FloatingActionButton(
      onClick = onCreate,
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .padding(end = 20.dp, bottom = navigationBottom + 20.dp)
        .size(56.dp),
      shape = RoundedCornerShape(8.dp),
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
      Text(
        text = "+",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
      )
    }
  }
}

@Composable
private fun NoteCard(note: Note, onClick: () -> Unit, onPin: () -> Unit) {
  val dateText =
    remember(note.updatedAt) {
      SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(note.updatedAt))
    }
  val pinDescription =
    stringResource(if (note.pinned) R.string.unpin_desc else R.string.pin_desc)
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .clickable(onClick = onClick)
      .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = note.title.ifBlank { stringResource(R.string.untitled) },
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      if (note.body.isNotBlank()) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = note.body,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 3,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = dateText,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    IconButton(
      onClick = onPin,
      modifier = Modifier
        .size(48.dp)
        .semantics { contentDescription = pinDescription },
    ) {
      PinGlyph(filled = note.pinned, modifier = Modifier.size(24.dp))
    }
  }
}
