package org.orbo.dialer.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import org.orbo.dialer.R
import org.orbo.dialer.data.CallEntry
import org.orbo.dialer.data.ContactEntry
import org.orbo.dialer.data.DialerRepository
import org.orbo.dialer.data.digitsOnly
import org.orbo.dialer.data.filterCallLog
import org.orbo.dialer.data.filterContacts
import org.orbo.dialer.data.formatNumber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Tab { DIAL, CONTACTS, RECENTS }

private val keypad = listOf(
  listOf("1", "2", "3"),
  listOf("4", "5", "6"),
  listOf("7", "8", "9"),
  listOf("*", "0", "#"),
)

@Composable
fun DialerRoot(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val viewModel: DialerViewModel =
    viewModel { DialerViewModel(DialerRepository(context.applicationContext)) }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val operationFailedText = stringResource(R.string.operation_failed)

  var digits by rememberSaveable { mutableStateOf("") }
  var tab by rememberSaveable { mutableStateOf(Tab.DIAL) }
  var query by rememberSaveable { mutableStateOf("") }
  var contacts by remember { mutableStateOf<List<ContactEntry>>(emptyList()) }
  var calls by remember { mutableStateOf<List<CallEntry>>(emptyList()) }
  var contactsGranted by remember {
    mutableStateOf(viewModel.hasPermission(Manifest.permission.READ_CONTACTS))
  }
  var callLogGranted by remember {
    mutableStateOf(viewModel.hasPermission(Manifest.permission.READ_CALL_LOG))
  }
  var contactsDenied by rememberSaveable { mutableStateOf(false) }
  var callLogDenied by rememberSaveable { mutableStateOf(false) }
  var refreshSignal by remember { mutableIntStateOf(0) }

  val contactsLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      contactsGranted = granted
      contactsDenied = !granted
      refreshSignal++
    }
  val callLogLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      callLogGranted = granted
      callLogDenied = !granted
      refreshSignal++
    }

  LaunchedEffect(tab, contactsGranted, callLogGranted, refreshSignal) {
    if (tab == Tab.CONTACTS && contactsGranted) {
      contacts = viewModel.queryContacts().getOrDefault(emptyList())
    }
    if (tab == Tab.RECENTS && callLogGranted) {
      calls = viewModel.queryCallLog().getOrDefault(emptyList())
    }
  }

  fun dial(number: String) {
    val cleaned = digitsOnly(number)
    if (cleaned.isEmpty()) return
    try {
      val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(cleaned)}"))
      context.startActivity(intent)
    } catch (e: Exception) {
      scope.launch { snackbarHostState.showSnackbar(operationFailedText) }
    }
  }

  val filteredContacts = remember(contacts, query) { filterContacts(contacts, query) }
  val filteredCalls = remember(calls, query) { filterCallLog(calls, query) }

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
          text = stringResource(R.string.dialer_title),
          style = MaterialTheme.typography.headlineLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Tab.entries.forEach { t ->
            TextButton(
              onClick = { tab = t; query = "" },
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(
                text =
                  stringResource(
                    when (t) {
                      Tab.DIAL -> R.string.dial_tab
                      Tab.CONTACTS -> R.string.contacts_tab
                      Tab.RECENTS -> R.string.recents_tab
                    },
                  ),
                color =
                  if (tab == t) MaterialTheme.colorScheme.onBackground
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
        Spacer(modifier = Modifier.height(8.dp))
        when (tab) {
          Tab.DIAL -> {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 84.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 16.dp, vertical = 12.dp),
              contentAlignment = Alignment.CenterEnd,
            ) {
              Text(
                text = formatNumber(digits),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
              )
            }
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 8.dp),
              horizontalArrangement = Arrangement.End,
            ) {
              TextButton(
                onClick = { if (digits.isNotEmpty()) digits = digits.dropLast(1) },
                modifier = Modifier.heightIn(min = 48.dp),
              ) {
                Text(
                  stringResource(R.string.backspace_action),
                  color = MaterialTheme.colorScheme.onBackground,
                )
              }
              TextButton(
                onClick = { digits = "" },
                modifier = Modifier.heightIn(min = 48.dp),
              ) {
                Text(
                  stringResource(R.string.clear_action),
                  color = MaterialTheme.colorScheme.onBackground,
                )
              }
            }
            Spacer(modifier = Modifier.height(8.dp))
            keypad.forEach { row ->
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                row.forEach { key ->
                  KeyTile(
                    label = key,
                    modifier = Modifier.weight(1f),
                    onClick = { digits += key },
                  )
                }
              }
              Spacer(modifier = Modifier.height(8.dp))
            }
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                  if (digits.isNotEmpty()) MaterialTheme.colorScheme.primaryContainer
                  else MaterialTheme.colorScheme.surfaceVariant
                )
                .clickable(enabled = digits.isNotEmpty()) { dial(digits) },
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = stringResource(R.string.call_action),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
            Spacer(modifier = Modifier.height(16.dp))
          }
          Tab.CONTACTS -> {
            if (!contactsGranted) {
              PermissionPrompt(
                title = stringResource(R.string.contacts_permission_title),
                body = stringResource(R.string.contacts_permission_body),
                deniedNote = stringResource(R.string.denied_contacts),
                showDenied = contactsDenied,
                buttonLabel = stringResource(R.string.allow_contacts),
                onAllow = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) },
              )
            } else {
              SearchField(query = query, onQueryChange = { query = it })
              if (filteredContacts.isEmpty()) {
                EmptyText(stringResource(R.string.empty_contacts))
              } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  items(filteredContacts, key = { it.id }) { contact ->
                    ListRow(
                      title = contact.name,
                      subtitle = contact.number,
                      onClick = { digits = digitsOnly(contact.number); tab = Tab.DIAL },
                    )
                  }
                }
              }
            }
          }
          Tab.RECENTS -> {
            if (!callLogGranted) {
              PermissionPrompt(
                title = stringResource(R.string.calllog_permission_title),
                body = stringResource(R.string.calllog_permission_body),
                deniedNote = stringResource(R.string.denied_call_log),
                showDenied = callLogDenied,
                buttonLabel = stringResource(R.string.allow_call_log),
                onAllow = { callLogLauncher.launch(Manifest.permission.READ_CALL_LOG) },
              )
            } else {
              SearchField(query = query, onQueryChange = { query = it })
              if (filteredCalls.isEmpty()) {
                EmptyText(stringResource(R.string.empty_recents))
              } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  items(filteredCalls, key = { it.id }) { call ->
                    ListRow(
                      title = call.number.ifBlank { stringResource(R.string.no_number) },
                      subtitle = formatDate(call.date),
                      onClick = { digits = digitsOnly(call.number); tab = Tab.DIAL },
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun KeyTile(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
  Box(
    modifier = modifier
      .heightIn(min = 64.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.headlineMedium,
      color = MaterialTheme.colorScheme.onBackground,
    )
  }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
  OutlinedTextField(
    value = query,
    onValueChange = onQueryChange,
    placeholder = { Text(stringResource(R.string.contacts_tab)) },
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
}

@Composable
private fun EmptyText(text: String) {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 200.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun PermissionPrompt(
  title: String,
  body: String,
  deniedNote: String,
  showDenied: Boolean,
  buttonLabel: String,
  onAllow: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = 32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(text = title, style = MaterialTheme.typography.titleMedium)
    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text = body,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (showDenied) {
      Spacer(modifier = Modifier.height(12.dp))
      Text(text = deniedNote, style = MaterialTheme.typography.bodyMedium)
    }
    Spacer(modifier = Modifier.height(24.dp))
    TextButton(
      onClick = onAllow,
      modifier = Modifier.heightIn(min = 48.dp),
    ) {
      Text(buttonLabel, color = MaterialTheme.colorScheme.onBackground)
    }
  }
}

@Composable
private fun ListRow(title: String, subtitle: String, onClick: () -> Unit) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 64.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .clickable(onClick = onClick)
      .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.Center,
  ) {
    Text(
      text = title,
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

private fun formatDate(millis: Long): String =
  SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))
