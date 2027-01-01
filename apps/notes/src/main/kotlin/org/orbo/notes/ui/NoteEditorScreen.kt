package org.orbo.notes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import org.orbo.notes.R
import org.orbo.notes.data.Note

@Composable
fun NoteEditorScreen(
  viewModel: NotesViewModel,
  noteId: Long,
  onBack: (title: String, body: String) -> Unit,
  onDeleteWithUndo: (Note) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var titleDraft by rememberSaveable(noteId) { mutableStateOf("") }
  var bodyDraft by rememberSaveable(noteId) { mutableStateOf("") }
  // True once this editor has either loaded the note or restored a saved draft.
  // A restored draft must never be overwritten by the database copy.
  var draftRestored by rememberSaveable(noteId) { mutableStateOf(false) }
  var loadedNote by remember(noteId) { mutableStateOf<Note?>(null) }
  var loaded by remember(noteId) { mutableStateOf(false) }
  var lastSavedTitle by remember(noteId) { mutableStateOf("") }
  var lastSavedBody by remember(noteId) { mutableStateOf("") }
  var pinnedDraft by rememberSaveable(noteId) { mutableStateOf(false) }

  LaunchedEffect(noteId) {
    val note = viewModel.getById(noteId)
    loadedNote = note
    val storedTitle = note?.title.orEmpty()
    val storedBody = note?.body.orEmpty()
    if (!draftRestored) {
      titleDraft = storedTitle
      bodyDraft = storedBody
      pinnedDraft = note?.pinned ?: false
      draftRestored = true
    }
    // On a restored draft these are what is actually in the database, so the
    // autosave effect saves the restored text if it differs.
    lastSavedTitle = storedTitle
    lastSavedBody = storedBody
    loaded = true
  }

  val saveIfChanged: () -> Unit = {
    if (loaded && (titleDraft != lastSavedTitle || bodyDraft != lastSavedBody)) {
      val base = loadedNote
      viewModel.save(
        Note(
          id = noteId,
          title = titleDraft,
          body = bodyDraft,
          pinned = base?.pinned ?: pinnedDraft,
          createdAt = base?.createdAt ?: System.currentTimeMillis(),
          updatedAt = System.currentTimeMillis(),
        ),
      )
      lastSavedTitle = titleDraft
      lastSavedBody = bodyDraft
    }
  }

  LaunchedEffect(titleDraft, bodyDraft) {
    if (!loaded) return@LaunchedEffect
    delay(400)
    saveIfChanged()
  }

  // Flush the draft as soon as the editor leaves the foreground (app switch,
  // screen off, navigating away) instead of waiting for the debounce timer.
  LifecycleEventEffect(Lifecycle.Event.ON_STOP) { saveIfChanged() }

  BackHandler { onBack(titleDraft, bodyDraft) }

  Column(
    modifier = modifier
      .fillMaxSize()
      .imePadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp),
  ) {
    Spacer(modifier = Modifier.height(12.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
      TextButton(
        onClick = { onBack(titleDraft, bodyDraft) },
        modifier = Modifier.heightIn(min = 48.dp),
      ) {
        Text("‹", color = MaterialTheme.colorScheme.onBackground)
        Text(
          stringResource(R.string.back_desc),
          color = MaterialTheme.colorScheme.onBackground,
        )
      }
      Spacer(modifier = Modifier.weight(1f))
      val pinDescription =
        stringResource(if (pinnedDraft) R.string.unpin_desc else R.string.pin_desc)
      IconButton(
        onClick = {
          val newPinned = !pinnedDraft
          pinnedDraft = newPinned
          val snapshot =
            Note(
              id = noteId,
              title = titleDraft,
              body = bodyDraft,
              pinned = newPinned,
              createdAt = loadedNote?.createdAt ?: System.currentTimeMillis(),
              updatedAt = loadedNote?.updatedAt ?: System.currentTimeMillis(),
            )
          loadedNote = snapshot
          viewModel.setPinned(snapshot, newPinned)
        },
        modifier = Modifier
          .size(48.dp)
          .semantics { contentDescription = pinDescription },
      ) {
        PinGlyph(filled = pinnedDraft, modifier = Modifier.size(24.dp))
      }
      val deleteDescription = stringResource(R.string.delete_desc)
      IconButton(
        onClick = {
          onDeleteWithUndo(
            Note(
              id = noteId,
              title = titleDraft,
              body = bodyDraft,
              pinned = pinnedDraft,
              createdAt = loadedNote?.createdAt ?: System.currentTimeMillis(),
              updatedAt = System.currentTimeMillis(),
            ),
          )
        },
        modifier = Modifier
          .size(48.dp)
          .semantics { contentDescription = deleteDescription },
      ) {
        TrashGlyph(modifier = Modifier.size(24.dp))
      }
    }
    Spacer(modifier = Modifier.height(8.dp))
    OutlinedTextField(
      value = titleDraft,
      onValueChange = { titleDraft = it },
      label = { Text(stringResource(R.string.note_title_label)) },
      singleLine = true,
      textStyle = MaterialTheme.typography.titleLarge,
      modifier = Modifier.fillMaxWidth(),
    )
    Spacer(modifier = Modifier.height(12.dp))
    OutlinedTextField(
      value = bodyDraft,
      onValueChange = { bodyDraft = it },
      label = { Text(stringResource(R.string.note_body_label)) },
      placeholder = { Text(stringResource(R.string.note_body_hint)) },
      textStyle = MaterialTheme.typography.bodyLarge,
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 240.dp),
    )
    Spacer(modifier = Modifier.height(8.dp))
    if (loaded) {
      Text(
        text = stringResource(R.string.saved_auto),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Spacer(modifier = Modifier.height(24.dp))
  }
}
