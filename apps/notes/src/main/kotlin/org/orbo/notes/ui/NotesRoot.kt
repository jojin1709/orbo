package org.orbo.notes.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.orbo.notes.R
import org.orbo.notes.data.Note
import org.orbo.notes.data.NotesRepository

@Composable
fun NotesRoot(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val viewModel: NotesViewModel =
    viewModel { NotesViewModel(NotesRepository(context.applicationContext)) }

  var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
  var isNewNote by rememberSaveable { mutableStateOf(false) }

  var restoreSignal by remember { mutableIntStateOf(0) }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val deletedMessage = stringResource(R.string.deleted_message)
  val undoLabel = stringResource(R.string.undo)

  val deleteWithUndo: (Note) -> Unit = { note ->
    scope.launch {
      viewModel.delete(note)
      val result =
        snackbarHostState.showSnackbar(message = deletedMessage, actionLabel = undoLabel)
      if (result == SnackbarResult.ActionPerformed) {
        viewModel.restore(note)
        restoreSignal++
      }
    }
  }
  val showMessage: (String) -> Unit = { message ->
    scope.launch { snackbarHostState.showSnackbar(message) }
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
      val id = editingId
      if (id == null) {
        NotesListScreen(
          viewModel = viewModel,
          restoreSignal = restoreSignal,
          onOpen = { noteId ->
            editingId = noteId
            isNewNote = false
          },
          onCreate = {
            scope.launch {
              val newId = viewModel.create()
              editingId = newId
              isNewNote = true
            }
          },
          onDeleteWithUndo = deleteWithUndo,
          onShowMessage = showMessage,
        )
      } else {
        NoteEditorScreen(
          viewModel = viewModel,
          noteId = id,
          onBack = { title, body ->
            if (isNewNote && title.isBlank() && body.isBlank()) {
              scope.launch { viewModel.deleteById(id) }
            }
            editingId = null
            isNewNote = false
          },
          onDeleteWithUndo = { note ->
            deleteWithUndo(note)
            editingId = null
            isNewNote = false
          },
        )
      }
    }
  }
}
