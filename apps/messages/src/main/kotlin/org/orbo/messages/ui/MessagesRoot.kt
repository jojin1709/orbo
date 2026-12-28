package org.orbo.messages.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import org.orbo.messages.R
import org.orbo.messages.data.Conversation
import org.orbo.messages.data.MessagesRepository
import org.orbo.messages.data.SmsMessage
import org.orbo.messages.data.filterConversations
import org.orbo.messages.data.groupConversations
import org.orbo.messages.data.sortConversations
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MessagesRoot(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val viewModel: MessagesViewModel =
    viewModel { MessagesViewModel(MessagesRepository(context.applicationContext)) }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val operationFailedText = stringResource(R.string.operation_failed)

  var granted by remember { mutableStateOf(viewModel.hasSmsPermission()) }
  var deniedOnce by rememberSaveable { mutableStateOf(false) }
  var messages by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
  var refreshSignal by remember { mutableIntStateOf(0) }
  var query by rememberSaveable { mutableStateOf("") }
  var selectedThread by rememberSaveable { mutableStateOf<Long?>(null) }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
      granted = allowed
      deniedOnce = !allowed
      refreshSignal++
    }

  LaunchedEffect(granted, refreshSignal) {
    messages = if (granted) viewModel.queryMessages().getOrDefault(emptyList()) else emptyList()
  }

  val conversations = remember(messages) { sortConversations(groupConversations(messages)) }
  val filtered = remember(conversations, query) { filterConversations(conversations, query) }
  val activeConversation = conversations.firstOrNull { it.threadId == selectedThread }
  val threadMessages = remember(messages, selectedThread) {
    messages.filter { it.threadId == selectedThread }.sortedBy { it.date }
  }

  BackHandler(enabled = activeConversation != null) { selectedThread = null }

  fun reply(conversation: Conversation) {
    try {
      val intent =
        Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(conversation.address)}"))
      context.startActivity(Intent.createChooser(intent, null))
    } catch (_: Exception) {
      scope.launch { snackbarHostState.showSnackbar(operationFailedText) }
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
      if (!granted) {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            text = stringResource(R.string.messages_title),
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
              text = stringResource(R.string.denied_sms),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onBackground,
            )
          }
          Spacer(modifier = Modifier.height(24.dp))
          Button(
            onClick = { permissionLauncher.launch(Manifest.permission.READ_SMS) },
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 56.dp),
            shape = RoundedCornerShape(8.dp),
          ) {
            Text(stringResource(R.string.allow_sms))
          }
        }
      } else if (activeConversation != null) {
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
            TextButton(
              onClick = { selectedThread = null },
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Text(
                stringResource(R.string.back_action),
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
            Text(
              text = activeConversation.address,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onBackground,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
          }
          TextButton(
            onClick = { reply(activeConversation) },
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text(
              stringResource(R.string.reply_action),
              color = MaterialTheme.colorScheme.onBackground,
            )
          }
          Spacer(modifier = Modifier.height(8.dp))
          if (threadMessages.isEmpty()) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = stringResource(R.string.empty_thread),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                  .clip(RoundedCornerShape(8.dp))
                  .background(MaterialTheme.colorScheme.surfaceVariant)
                  .padding(horizontal = 20.dp, vertical = 12.dp),
              )
            }
          } else {
            LazyColumn(
              modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
              verticalArrangement = Arrangement.spacedBy(8.dp),
              contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
            ) {
              items(threadMessages, key = { it.id }) { msg ->
                MessageBubble(msg)
              }
            }
          }
        }
      } else {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        ) {
          Spacer(modifier = Modifier.height(24.dp))
          Text(
            text = stringResource(R.string.messages_title),
            style = MaterialTheme.typography.headlineLarge,
          )
          Spacer(modifier = Modifier.height(12.dp))
          OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.search_hint)) },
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
          Spacer(modifier = Modifier.height(12.dp))
          when {
            conversations.isEmpty() -> {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = stringResource(R.string.empty_conversations),
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onBackground,
                  modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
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
                  color = MaterialTheme.colorScheme.onBackground,
                  modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                )
              }
            }
            else -> {
              LazyColumn(
                modifier = Modifier
                  .fillMaxWidth()
                  .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
              ) {
                items(filtered, key = { it.threadId }) { conversation ->
                  ConversationRow(
                    conversation = conversation,
                    onClick = { selectedThread = conversation.threadId },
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

@Composable
private fun ConversationRow(conversation: Conversation, onClick: () -> Unit) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 72.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .clickable(onClick = onClick)
      .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.Center,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = conversation.address.ifBlank { stringResource(R.string.you_label) },
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      Text(
        text = formatDate(conversation.date),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Spacer(modifier = Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = conversation.snippet,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (conversation.unreadCount > 0) {
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(R.string.unread_count, conversation.unreadCount),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onBackground,
        )
      }
    }
  }
}

@Composable
private fun MessageBubble(message: SmsMessage) {
  val outgoing = !message.isIncoming
  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start,
  ) {
    Box(
      modifier = Modifier
        .widthIn(max = 280.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(
          if (outgoing) MaterialTheme.colorScheme.primaryContainer
          else MaterialTheme.colorScheme.surfaceVariant
        )
        .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
      Text(
        text = message.body,
        style = MaterialTheme.typography.bodyLarge,
        color =
          if (outgoing) MaterialTheme.colorScheme.onPrimary
          else MaterialTheme.colorScheme.onBackground,
      )
    }
    Text(
      text = formatTime(message.date),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(top = 4.dp),
    )
  }
}

private fun formatDate(millis: Long): String =
  SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))

private fun formatTime(millis: Long): String =
  SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(millis))
