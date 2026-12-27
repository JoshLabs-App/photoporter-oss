package app.joshlabs.phonexfer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.joshlabs.phonexfer.data.ItemKind
import app.joshlabs.phonexfer.BuildConfig
import app.joshlabs.phonexfer.data.PhotoStatus
import app.joshlabs.phonexfer.protocol.Pairing

/**
 * Everything the sender does lives on this one page, in the order it is needed:
 * who the photos go to, what is on the wire, what else can be sent by hand, the
 * two settings that decide what counts as a source, and the ledger last because
 * it is the only part that grows without limit.
 */
@Composable
internal fun SendRoleScreen(
    tick: Int,
    onScan: () -> Unit,
    onPairing: (String) -> Unit,
    onToggleAutoDelete: () -> Unit,
    onAllFiles: () -> Unit,
    allFilesGranted: Boolean,
    autoDeleteAvailable: Boolean,
    onDeleteSent: (List<Long>) -> Unit,
    onPickSource: () -> Unit,
    onPickFiles: () -> Unit,
    onPickFolder: () -> Unit,
    stagingFiles: Boolean,
    onCancelFiles: () -> Unit,
    onSelectPeer: (String) -> Unit,
    onChangeRole: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PhoneXferApp
    val destReady = remember(tick) { app.prefs.destReady }
    val peers = remember(tick) { app.prefs.peers }
    val destToken = remember(tick) { app.prefs.destToken }
    val sourceNames = remember(tick) { app.prefs.sourceBucketNames }
    val autoDelete = remember(tick) { app.prefs.autoDelete }
    val transfer by app.transfer.collectAsState()
    var pairText by remember { mutableStateOf("") }
    var ledgerTab by remember { mutableStateOf(PhotoStatus.PENDING) }
    val pending by app.db.photos().observeByStatus(PhotoStatus.PENDING).collectAsState(emptyList())
    val sent by app.db.photos().observeByStatus(PhotoStatus.SENT).collectAsState(emptyList())
    val deleted by app.db.photos().observeByStatus(PhotoStatus.DELETED).collectAsState(emptyList())
    val rows = when (ledgerTab) {
        PhotoStatus.SENT -> sent
        PhotoStatus.DELETED -> deleted
        else -> pending
    }
    // Only gallery photos can be deleted here; picked files are not ours.
    val sentPhotos = sent.filter { it.kind == ItemKind.PHOTO }
    val pendingFiles = pending.filter { it.kind == ItemKind.FILE }
    val canCancelFiles = stagingFiles || pendingFiles.isNotEmpty()

    PageScaffold(stringResource(R.string.role_send), onChangeRole) { modifier ->
        LazyColumn(modifier = modifier, contentPadding = PaddingValues(bottom = 28.dp)) {
            item { SectionHeader(stringResource(R.string.section_dest)) }
            item {
                SectionCard {
                    if (!destReady) {
                        PairingField(pairText) { pairText = it }
                        CardDivider()
                        ActionRow(
                            label = stringResource(R.string.save_pair),
                            onClick = { onPairing(pairText) },
                            enabled = Pairing.parse(pairText) != null,
                        )
                    } else {
                        peers.forEach { peer ->
                            PeerRow(
                                peer = peer,
                                active = peer.token == destToken,
                                onClick = { onSelectPeer(peer.token) },
                            )
                            CardDivider()
                        }
                        val inFlight = transfer
                        if (inFlight == null) {
                            SettingsRow(
                                label = if (pending.isNotEmpty()) {
                                    stringResource(R.string.queue_waiting, pending.size)
                                } else {
                                    stringResource(R.string.queue_clear)
                                },
                            )
                        } else {
                            TransferProgress(inFlight)
                        }
                        if (canCancelFiles) {
                            CardDivider()
                            ActionRow(
                                label = stringResource(R.string.cancel_picked),
                                onClick = onCancelFiles,
                                destructive = true,
                            )
                        }
                        CardDivider()
                    }
                    ActionRow(label = stringResource(R.string.scan_qr), onClick = onScan)
                }
            }
            item { SectionFooter(stringResource(R.string.hotspot_hint)) }

            item { SectionHeader(stringResource(R.string.section_pick)) }
            item {
                SectionCard {
                    SettingsRow(
                        label = stringResource(R.string.pick_files),
                        chevron = true,
                        onClick = onPickFiles,
                    )
                    CardDivider()
                    SettingsRow(
                        label = stringResource(R.string.pick_folder),
                        chevron = true,
                        onClick = onPickFolder,
                    )
                    if (stagingFiles) {
                        CardDivider()
                        SettingsRow(label = stringResource(R.string.picked_working))
                    }
                }
            }
            item { SectionFooter(stringResource(R.string.pick_hint)) }

            item { SectionHeader(stringResource(R.string.section_settings)) }
            item {
                SectionCard {
                    SettingsRow(
                        label = when {
                            sourceNames.isEmpty() -> stringResource(R.string.source_all_new)
                            sourceNames.size == 1 ->
                                stringResource(R.string.source_current, sourceNames[0])
                            else -> stringResource(
                                R.string.source_multi,
                                sourceNames[0],
                                sourceNames.size,
                            )
                        },
                        chevron = true,
                        onClick = onPickSource,
                    )
                    CardDivider()
                    if (BuildConfig.FEATURE_AUTO_DELETE) {
                        SettingsRow(
                            label = stringResource(R.string.auto_delete),
                            trailing = {
                                Box(modifier = Modifier.semantics { contentDescription = "autodelete" }) {
                                    RowSwitch(
                                        checked = autoDelete && autoDeleteAvailable,
                                        enabled = autoDeleteAvailable,
                                        onCheckedChange = onToggleAutoDelete,
                                    )
                                }
                            },
                        )
                        if (autoDeleteAvailable && autoDelete && !allFilesGranted) {
                            CardDivider()
                            ActionRow(
                                label = stringResource(R.string.grant_all_files),
                                onClick = onAllFiles,
                            )
                        }
                    }
                }
            }
            item { SectionFooter(stringResource(R.string.source_hint)) }
            if (BuildConfig.FEATURE_AUTO_DELETE && !autoDeleteAvailable) {
                item { SectionFooter(stringResource(R.string.auto_delete_unsupported)) }
            }

            item { SectionHeader(stringResource(R.string.section_ledger)) }
            item {
                SegmentedTabs(
                    options = listOf(
                        PhotoStatus.PENDING to stringResource(R.string.tab_pending, pending.size),
                        PhotoStatus.SENT to stringResource(R.string.tab_sent, sent.size),
                        PhotoStatus.DELETED to stringResource(R.string.tab_deleted, deleted.size),
                    ),
                    selected = ledgerTab,
                    onSelect = { ledgerTab = it },
                )
            }
            if (ledgerTab == PhotoStatus.PENDING && canCancelFiles) {
                item {
                    Box(modifier = Modifier.padding(top = 16.dp)) {
                        SectionCard {
                            ActionRow(
                                label = stringResource(R.string.cancel_picked),
                                onClick = onCancelFiles,
                                destructive = true,
                            )
                        }
                    }
                }
            }
            if (ledgerTab == PhotoStatus.SENT && sentPhotos.isNotEmpty()) {
                item {
                    Box(modifier = Modifier.padding(top = 16.dp)) {
                        SectionCard {
                            ActionRow(
                                label = stringResource(R.string.delete_sent),
                                onClick = { onDeleteSent(sentPhotos.map { it.mediaId }) },
                                destructive = true,
                            )
                        }
                    }
                }
            }
            // One group made of lazy rows: there can be thousands of them, so
            // only the two at the ends know to round their corners off.
            if (rows.isEmpty()) {
                item {
                    Box(modifier = Modifier.padding(top = 16.dp)) {
                        SectionCard {
                            SettingsRow(label = stringResource(R.string.ledger_empty))
                        }
                    }
                }
            } else {
                itemsIndexed(rows, key = { _, row -> row.mediaId }) { index, row ->
                    Box(modifier = Modifier.padding(top = if (index == 0) 16.dp else 0.dp)) {
                        CardSlot(first = index == 0, last = index == rows.lastIndex) {
                            PhotoRow(row)
                        }
                    }
                }
            }

            item { AboutSection() }
        }
    }
}

/**
 * The item on the wire: which one it is, which of the two passes over it is
 * running, and how far that pass has got.
 */
@Composable
private fun TransferProgress(transfer: Transfer) {
    SettingsRow(
        label = stringResource(
            if (transfer.hashing) R.string.xfer_checking else R.string.notify_sending,
            transfer.name,
        ),
        supporting = {
            LinearProgressIndicator(
                progress = { transfer.fraction },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        },
    )
}

/** The pairing string, typed in when there is no camera to scan with. */
@Composable
private fun PairingField(value: String, onValueChange: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = ROW_PAD),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface,
            ),
            singleLine = true,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = ImeAction.Done,
            ),
            decorationBox = { field ->
                if (value.isEmpty()) {
                    Text(
                        stringResource(R.string.pair_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                field()
            },
        )
    }
}
