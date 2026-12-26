package org.orbo.notes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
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
  var loadedNote by remember(noteId) { mutableStateOf<Note?>(null) }
  var loaded by remember(noteId) { mutableStateOf(false) }
  var lastSavedTitle by remember(noteId) { mutableStateOf("") }
  var lastSavedBody by remember(noteId) { mutableStateOf("") }

  LaunchedEffect(noteId) {
    val note = viewModel.getById(noteId)
    loadedNote = note
    titleDraft = note?.title.orEmpty()
    bodyDraft = note?.body.orEmpty()
    lastSavedTitle = titleDraft
    lastSavedBody = bodyDraft
    loaded = true
  }

  LaunchedEffect(titleDraft, bodyDraft) {
    if (!loaded) return@LaunchedEffect
    delay(400)
    if (titleDraft != lastSavedTitle || bodyDraft != lastSavedBody) {
      val base = loadedNote
      viewModel.save(
        Note(
          id = noteId,
          title = titleDraft,
          body = bodyDraft,
          pinned = base?.pinned ?: false,
          createdAt = base?.createdAt ?: System.currentTimeMillis(),
          updatedAt = System.currentTimeMillis(),
        ),
      )
      lastSavedTitle = titleDraft
      lastSavedBody = bodyDraft
    }
  }

  BackHandler { onBack(titleDraft, bodyDraft) }

  Column(
    modifier = modifier
      .fillMaxSize()
      .imePadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp),
  ) {
    Spacer(modifier = Modifier.height(12.dp))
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
