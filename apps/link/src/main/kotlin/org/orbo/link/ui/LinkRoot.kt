package org.orbo.link.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.orbo.designkit.theme.OrboBlack
import org.orbo.designkit.theme.OrboCoral
import org.orbo.designkit.ui.OrboCircleBackground
import org.orbo.link.LinkEngine
import org.orbo.link.OutgoingPhase
import org.orbo.link.PairingUi
import org.orbo.link.R
import org.orbo.link.data.StoredInboxFile
import org.orbo.link.data.StoredText
import org.orbo.link.link.LinkCrypto
import org.orbo.link.link.PairingRecord
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun LinkRoot(engine: LinkEngine, modifier: Modifier = Modifier) {
    val state by engine.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) engine.sendPickedFile(uri)
        engine.onFilePickerFinished()
    }
    val copiedText = stringResource(R.string.copied)
    val txIgnored = stringResource(R.string.tx_ignored)
    val openFailed = stringResource(R.string.open_failed)
    val noViewer = stringResource(R.string.no_viewer)

    Scaffold(modifier = modifier) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OrboCircleBackground()
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "header") { Header() }
                item(key = "pc-link") {
                    PcLinkCard(
                        enabled = state.enabled,
                        listening = state.listening,
                        connectedName = state.connectedName,
                        lanStatus = state.lanStatus,
                        pairingOpen = state.pairingOpen,
                        pairingShown = state.pairing != null,
                        onPairNew = engine::openPairing,
                        onToggle = engine::setEnabled,
                    )
                }
                state.pairing?.let { pairing ->
                    item(key = "pairing") {
                        PairingCard(pairing = pairing, onApprove = engine::approvePairing, onReject = engine::rejectPairing)
                    }
                }
                item(key = "send") {
                    SendCard(
                        state = state,
                        onSendFile = {
                            engine.onFilePickerLaunched()
                            filePicker.launch(arrayOf("*/*"))
                        },
                    )
                }
                state.notice?.let { notice ->
                    item(key = "notice") { NoticeCard(notice = notice, onDismiss = engine::clearNotice) }
                }
                item(key = "paired-title") { SectionTitle(R.string.paired_pcs) }
                if (state.pairings.isEmpty()) {
                    item(key = "paired-empty") { EmptyCard(R.string.no_pairings) }
                } else {
                    items(state.pairings, key = { "p-" + LinkCrypto.b64(it.publicKey) }) { pairing ->
                        PairingRow(pairing = pairing, onForget = { engine.forgetPairing(pairing.publicKey) })
                    }
                }
                item(key = "inbox-title") { SectionTitle(R.string.inbox) }
                if (state.texts.isEmpty() && state.files.isEmpty()) {
                    item(key = "inbox-empty") { EmptyCard(R.string.inbox_empty) }
                }
                items(state.texts, key = { "t-" + it.id }) { text ->
                    TextRow(
                        text = text,
                        onCopy = {
                            clipboard.setText(AnnotatedString(text.text))
                            engine.postNotice(copiedText)
                        },
                        onOpenLink = {
                            if (!openWebLink(context, text.text)) engine.postNotice(txIgnored)
                        },
                        onDelete = { engine.deleteText(text.id) },
                    )
                }
                if (state.files.isNotEmpty()) {
                    item(key = "files-title") { SubTitle(R.string.received_files) }
                }
                items(state.files, key = { "f-" + it.id }) { file ->
                    FileRow(
                        file = file,
                        onOpen = { openInboxFile(context, engine.fileOf(file), engine::postNotice) },
                        onShare = { shareInboxFile(context, engine.fileOf(file), engine::postNotice) },
                        onDelete = { engine.deleteFile(file.id) },
                    )
                }
                item(key = "footer") {
                    Text(
                        text = stringResource(R.string.pc_link_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Header() {
    Column {
        Text(
            text = stringResource(R.string.title),
            style = MaterialTheme.typography.headlineLarge,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(16.dp),
        content = content,
    )
}

@Composable
private fun PcLinkCard(
    enabled: Boolean,
    listening: Boolean,
    connectedName: String?,
    lanStatus: String?,
    pairingOpen: Boolean,
    pairingShown: Boolean,
    onPairNew: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.pc_link_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                val status = when {
                    !enabled -> stringResource(R.string.pc_link_off)
                    connectedName != null -> stringResource(R.string.pc_link_connected, connectedName)
                    listening -> stringResource(R.string.pc_link_on)
                    else -> stringResource(R.string.pc_link_starting)
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (listening && lanStatus != null) {
                    Text(
                        text = lanStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
        if (enabled && listening) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        if (pairingOpen) R.string.pairing_open_hint else R.string.pairing_help,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = onPairNew,
                    enabled = !pairingOpen && !pairingShown,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.pair_new_pc))
                }
            }
        }
    }
}

@Composable
private fun PairingCard(pairing: PairingUi, onApprove: () -> Unit, onReject: () -> Unit) {
    CardBox {
        Text(
            text = stringResource(R.string.pairing_request, pairing.pcName),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.pairing_code_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = pairing.code,
            style = MaterialTheme.typography.displaySmall,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(
                if (pairing.proofVerified) R.string.pairing_confirmed_by_pc else R.string.pairing_waiting_for_pc,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val buttonsEnabled = pairing.proofVerified && !pairing.decided
            OutlinedButton(
                onClick = onReject,
                enabled = buttonsEnabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(stringResource(R.string.reject))
            }
            Button(
                onClick = onApprove,
                enabled = buttonsEnabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(stringResource(R.string.approve))
            }
        }
    }
}

@Composable
private fun SendCard(state: org.orbo.link.LinkUiState, onSendFile: () -> Unit) {
    CardBox {
        val connected = state.connectedName
        Text(
            text = if (connected != null) {
                stringResource(R.string.pc_link_connected, connected)
            } else {
                stringResource(R.string.send_needs_connection)
            },
            style = MaterialTheme.typography.titleMedium,
        )
        state.outgoing?.let { outgoing ->
            Spacer(Modifier.height(6.dp))
            val text = when (outgoing.phase) {
                OutgoingPhase.PREPARING -> stringResource(R.string.preparing_file, outgoing.name)
                OutgoingPhase.WAITING_FOR_PC -> stringResource(R.string.waiting_for_pc, outgoing.name)
                OutgoingPhase.SENDING -> stringResource(R.string.sending_file, outgoing.name)
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.incoming?.let { incoming ->
            Spacer(Modifier.height(6.dp))
            val percent = if (incoming.size > 0) ((incoming.received * 100) / incoming.size).toInt().coerceIn(0, 100) else 100
            Text(
                text = stringResource(R.string.receiving_file, incoming.name, percent),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onSendFile,
            enabled = connected != null && state.outgoing == null,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shape = RoundedCornerShape(8.dp),
        ) {
            Text(stringResource(R.string.send_file))
        }
    }
}

@Composable
private fun NoticeCard(notice: String, onDismiss: () -> Unit) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = notice,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.dismiss))
            }
        }
    }
}

@Composable
private fun SectionTitle(@StringRes id: Int) {
    Text(
        text = stringResource(id),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun SubTitle(@StringRes id: Int) {
    Text(
        text = stringResource(id),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun EmptyCard(@StringRes id: Int) {
    CardBox {
        Text(
            text = stringResource(id),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PairingRow(pairing: PairingRecord, onForget: () -> Unit) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pairing.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = LinkCrypto.deviceId(pairing.publicKey),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.paired_on, formatDate(pairing.dateAdded)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onForget,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.forget))
            }
        }
    }
}

@Composable
private fun TextRow(text: StoredText, onCopy: () -> Unit, onOpenLink: () -> Unit, onDelete: () -> Unit) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(if (text.isLink) R.string.kind_link else R.string.kind_text),
                style = MaterialTheme.typography.labelSmall,
                color = OrboBlack,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(OrboCoral)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${text.from} · ${formatTime(text.time)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        SelectionContainer {
            Text(
                text = text.text,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onCopy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.copy))
            }
            if (text.isLink) {
                TextButton(onClick = onOpenLink, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.open))
                }
            }
            TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.delete))
            }
        }
    }
}

@Composable
private fun FileRow(file: StoredInboxFile, onOpen: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    CardBox {
        Text(
            text = file.name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${formatSize(file.size)} · " + stringResource(R.string.details_sha, file.sha256.take(12)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "${file.from} · ${formatTime(file.time)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.open))
            }
            TextButton(onClick = onShare, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.share))
            }
            TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.delete))
            }
        }
    }
}

private fun formatTime(millis: Long): String = runCatching {
    Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.getDefault()))
}.getOrDefault("")

private fun formatDate(millis: Long): String = runCatching {
    Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US))
}.getOrDefault("")

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}

private fun startExternal(context: Context, intent: Intent): Boolean = try {
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
} catch (_: Exception) {
    false
}

private fun openWebLink(context: Context, raw: String): Boolean {
    val uri = try {
        Uri.parse(raw.trim())
    } catch (_: Exception) {
        return false
    }
    val scheme = uri.scheme?.lowercase(Locale.US)
    if (scheme != "http" && scheme != "https") return false
    return startExternal(context, Intent(Intent.ACTION_VIEW, uri))
}

private fun mimeOf(context: Context, uri: Uri, name: String): String {
    val fromProvider = runCatching { context.contentResolver.getType(uri) }.getOrNull()
    if (!fromProvider.isNullOrBlank() && fromProvider != "*/*") return fromProvider
    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}

private fun inboxUri(context: Context, file: File): Uri? = try {
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
} catch (_: Exception) {
    null
}

private fun openInboxFile(context: Context, file: File?, onError: (String) -> Unit) {
    if (file == null || !file.exists()) {
        onError(context.getString(R.string.open_failed))
        return
    }
    val uri = inboxUri(context, file)
    if (uri == null) {
        onError(context.getString(R.string.open_failed))
        return
    }
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mimeOf(context, uri, file.name))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (!startExternal(context, intent)) onError(context.getString(R.string.no_viewer))
}

private fun shareInboxFile(context: Context, file: File?, onError: (String) -> Unit) {
    if (file == null || !file.exists()) {
        onError(context.getString(R.string.open_failed))
        return
    }
    val uri = inboxUri(context, file)
    if (uri == null) {
        onError(context.getString(R.string.open_failed))
        return
    }
    val send = Intent(Intent.ACTION_SEND)
        .setType(mimeOf(context, uri, file.name))
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(file.name, uri)
    if (!startExternal(context, Intent.createChooser(send, file.name))) {
        onError(context.getString(R.string.no_viewer))
    }
}
