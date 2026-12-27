package app.joshlabs.phonexfer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.joshlabs.phonexfer.net.NetworkGate
import app.joshlabs.phonexfer.protocol.Pairing
import app.joshlabs.phonexfer.receive.Inbox
import app.joshlabs.phonexfer.receive.InboxQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val RECENT_LIMIT = 60

/**
 * The receiver's whole page: what it is called and where it listens, the code a
 * sender scans to find it, then whatever has landed so far.
 */
@Composable
internal fun ReceiveRoleScreen(tick: Int, onOpenPhoto: (Long) -> Unit, onChangeRole: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as PhoneXferApp
    var receivedCount by remember { mutableIntStateOf(app.prefs.receivedCount) }
    var inbox by remember { mutableStateOf(Inbox(emptyList(), emptyList())) }
    LaunchedEffect(tick) {
        while (true) {
            receivedCount = app.prefs.receivedCount
            delay(1000)
        }
    }
    // Re-read only when something new landed, so idle receivers stay quiet.
    LaunchedEffect(receivedCount) {
        inbox = withContext(Dispatchers.IO) { InboxQuery.read(context, RECENT_LIMIT) }
    }
    val ip = NetworkGate.localIpv4() ?: "—"
    val pairing = Pairing(app.prefs.receiveToken, ip, app.prefs.receivePort)
    val code = pairing.encode()
    val qr = remember(code) { qrImage(code) }

    PageScaffold(stringResource(R.string.role_receive), onChangeRole) { modifier ->
        // A grid so the received thumbnails load lazily instead of all at once.
        LazyVerticalGrid(
            columns = GridCells.Adaptive(THUMB_SIDE),
            modifier = modifier,
            // No gaps between grid rows: the group cards have to stack into one
            // unbroken card. The thumbnails space themselves instead.
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            wide {
                SectionCard {
                    SettingsRow(
                        label = stringResource(R.string.device_name),
                        value = app.prefs.deviceName,
                    )
                    CardDivider()
                    SettingsRow(
                        label = stringResource(R.string.label_address),
                        value = "$ip:${app.prefs.receivePort}",
                    )
                    CardDivider()
                    SettingsRow(
                        label = stringResource(R.string.label_received),
                        value = receivedCount.toString(),
                    )
                }
            }
            wide { SectionFooter(stringResource(R.string.inbox_path)) }

            wide { SectionHeader(stringResource(R.string.qr_cd)) }
            wide {
                SectionCard {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        // The code is read off a screen, so it keeps its own white
                        // square even when the phone is in dark mode.
                        Image(
                            bitmap = qr,
                            contentDescription = stringResource(R.string.qr_cd),
                            modifier = Modifier
                                .background(Color.White)
                                .padding(8.dp)
                                .size(200.dp),
                        )
                    }
                }
            }
            wide { SectionFooter(code) }

            if (inbox.folders.isEmpty()) {
                wide { SectionHeader(stringResource(R.string.inbox_folders)) }
                wide {
                    SectionCard {
                        SettingsRow(label = stringResource(R.string.inbox_empty))
                    }
                }
            } else {
                wide { SectionHeader(stringResource(R.string.inbox_folders)) }
                itemsIndexed(
                    inbox.folders,
                    key = { _, folder -> folder.label },
                    span = { _, _ -> GridItemSpan(maxLineSpan) },
                ) { index, folder ->
                    CardSlot(first = index == 0, last = index == inbox.folders.lastIndex) {
                        SettingsRow(
                            label = folder.label,
                            value = stringResource(R.string.source_count, folder.count),
                        )
                    }
                }
                wide { SectionHeader(stringResource(R.string.inbox_recent)) }
                items(inbox.recent, key = { it }) { id ->
                    PhotoThumb(
                        mediaId = id,
                        modifier = Modifier.aspectRatio(1f).padding(1.dp),
                        onClick = { onOpenPhoto(id) },
                        contentDescription = stringResource(R.string.open_photo),
                        shape = RectangleShape,
                    )
                }
                wide { AboutSection() }
            }
        }
    }
}

/** Everything that is not a thumbnail takes the whole width of the grid. */
private fun androidx.compose.foundation.lazy.grid.LazyGridScope.wide(
    content: @Composable () -> Unit,
) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}
