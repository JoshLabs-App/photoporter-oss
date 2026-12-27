package app.joshlabs.phonexfer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.joshlabs.phonexfer.data.ItemKind
import app.joshlabs.phonexfer.data.PhotoRecord
import app.joshlabs.phonexfer.send.Thumbs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How far a group sits from the edge of the screen. */
internal val EDGE = 16.dp

/** How far text sits from the edge of its group. */
internal val ROW_PAD = 16.dp

/** Group headers and footers line up with the text inside the group. */
private val TEXT_INSET = EDGE + ROW_PAD

/** Square thumbnails, in the ledger and in the grids. */
internal val THUMB_SIDE = 96.dp

private val CARD_RADIUS = 10.dp
private val ROW_MIN = 44.dp

@Composable
fun AppRoot(
    role: String,
    tick: Int,
    picking: Boolean,
    onChooseSend: () -> Unit,
    onChooseReceive: () -> Unit,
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
    onSendPhotos: (List<Long>) -> Unit,
    onSelectPeer: (String) -> Unit,
    onSourcesSaved: (List<Pair<Long, String>>) -> Unit,
    onPickerBack: () -> Unit,
    onOpenPhoto: (Long) -> Unit,
    onChangeRole: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as PhoneXferApp
    AppTheme {
        when {
            picking -> SourcePickerScreen(
                selectedIds = remember(tick) { app.prefs.sourceBucketIds },
                onSave = onSourcesSaved,
                onSendPhotos = onSendPhotos,
                onBack = onPickerBack,
            )
            role == Prefs.ROLE_SEND -> SendRoleScreen(
                tick = tick,
                onScan = onScan,
                onPairing = onPairing,
                onToggleAutoDelete = onToggleAutoDelete,
                onAllFiles = onAllFiles,
                allFilesGranted = allFilesGranted,
                autoDeleteAvailable = autoDeleteAvailable,
                onDeleteSent = onDeleteSent,
                onPickSource = onPickSource,
                onPickFiles = onPickFiles,
                onPickFolder = onPickFolder,
                stagingFiles = stagingFiles,
                onCancelFiles = onCancelFiles,
                onSelectPeer = onSelectPeer,
                onChangeRole = onChangeRole,
            )
            role == Prefs.ROLE_RECEIVE -> ReceiveRoleScreen(
                tick = tick,
                onOpenPhoto = onOpenPhoto,
                onChangeRole = onChangeRole,
            )
            else -> RoleScreen(onChooseSend = onChooseSend, onChooseReceive = onChooseReceive)
        }
        UpdateHost()
    }
}

@Composable
private fun RoleScreen(
    onChooseSend: () -> Unit,
    onChooseReceive: () -> Unit,
) {
    // Scrollable so the two choices stay reachable at the largest font sizes.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState()),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(top = 64.dp)) {
            Text(
                stringResource(R.string.choose_role),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(start = TEXT_INSET, end = TEXT_INSET, bottom = 24.dp),
            )
            SectionCard {
                SettingsRow(
                    label = stringResource(R.string.role_send),
                    chevron = true,
                    onClick = onChooseSend,
                )
                CardDivider()
                SettingsRow(
                    label = stringResource(R.string.role_receive),
                    chevron = true,
                    onClick = onChooseReceive,
                )
            }
        }
    }
}

/**
 * Both roles wear the same shell: one scrolling page under a large title that
 * shrinks as it goes, with the role switch as the only thing in the bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageScaffold(
    title: String,
    onChangeRole: () -> Unit,
    body: @Composable (Modifier) -> Unit,
) {
    // The title shrinks into the bar as the page moves under it, the way a
    // large title does on iOS.
    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(collapse.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(title) },
                actions = {
                    IconButton(onClick = onChangeRole) {
                        Icon(
                            Icons.Default.SwapHoriz,
                            contentDescription = stringResource(R.string.change_role),
                        )
                    }
                },
                scrollBehavior = collapse,
            )
        },
    ) { padding ->
        body(Modifier.padding(padding).fillMaxSize())
    }
}

/** A second-level page: a plain bar with the iOS back chevron. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubScaffold(
    title: String,
    onBack: () -> Unit,
    bottomBar: @Composable () -> Unit,
    body: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBackIos,
                            contentDescription = stringResource(R.string.back),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )
        },
        bottomBar = bottomBar,
    ) { padding ->
        body(Modifier.padding(padding).fillMaxSize())
    }
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = TEXT_INSET, end = TEXT_INSET, top = 28.dp, bottom = 7.dp),
    )
}

/**
 * Where a user goes when the app is not doing what they expect. Same three
 * lines sit at the bottom of the screen on iPhone and Mac, build number
 * included so a report says which one it came from.
 */
@Composable
internal fun AboutSection() {
    val context = LocalContext.current
    val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // A phone with no browser or no mail app: nothing useful to do but
            // leave the address on screen for the user to copy.
        }
    }

    SectionHeader(stringResource(R.string.section_about))
    SectionCard {
        SettingsRow(
            label = stringResource(R.string.about_site),
            value = ABOUT_SITE_LABEL,
            chevron = true,
            onClick = { open(Intent(Intent.ACTION_VIEW, Uri.parse(ABOUT_SITE))) },
        )
        CardDivider()
        SettingsRow(
            label = stringResource(R.string.about_feedback),
            value = ABOUT_EMAIL,
            chevron = true,
            onClick = {
                val subject = Uri.encode("PhotoPorter $version feedback")
                open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$ABOUT_EMAIL?subject=$subject")))
            },
        )
        CardDivider()
        SettingsRow(label = stringResource(R.string.about_version), value = version)
        if (Updater.enabled) {
            val scope = rememberCoroutineScope()
            CardDivider()
            SettingsRow(
                label = stringResource(R.string.update_check),
                chevron = true,
                onClick = { Updater.check(context, scope, manual = true) },
            )
        }
    }
}

private const val ABOUT_SITE = "https://joshlabs.app/photo-porter/"
private const val ABOUT_SITE_LABEL = "joshlabs.app"
private const val ABOUT_EMAIL = "hello@joshlabs.app"

/** The small grey line under a group that explains it. */
@Composable
internal fun SectionFooter(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = TEXT_INSET, end = TEXT_INSET, top = 7.dp),
    )
}

/** One group: white, rounded, inset from both edges, flat. */
@Composable
internal fun SectionCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EDGE)
            .clip(RoundedCornerShape(CARD_RADIUS))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) { content() }
}

/**
 * A group whose rows arrive one at a time from a lazy list, so only the first
 * and last of them can be told to round off their corners.
 */
@Composable
internal fun CardSlot(first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EDGE)
            .clip(slotShape(first, last))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        content()
        if (!last) CardDivider()
    }
}

private fun slotShape(first: Boolean, last: Boolean): Shape = RoundedCornerShape(
    topStart = if (first) CARD_RADIUS else 0.dp,
    topEnd = if (first) CARD_RADIUS else 0.dp,
    bottomStart = if (last) CARD_RADIUS else 0.dp,
    bottomEnd = if (last) CARD_RADIUS else 0.dp,
)

/** The hairline between two rows, starting where their text starts. */
@Composable
internal fun CardDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = ROW_PAD),
        thickness = Dp.Hairline,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/**
 * The one row shape the whole app is built from: a label on the left, its value
 * on the right in grey, and a chevron when tapping it opens something.
 */
@Composable
internal fun SettingsRow(
    label: String,
    value: String? = null,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    supporting: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .heightIn(min = ROW_MIN)
            .padding(horizontal = ROW_PAD, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            supporting?.invoke()
        }
        if (value != null) {
            Text(
                value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        trailing?.invoke()
        if (chevron) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowForwardIos,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp).size(13.dp),
            )
        }
    }
}

/** A row that is a verb rather than a setting, so it wears the accent colour. */
@Composable
internal fun ActionRow(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val colour = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = ROW_MIN)
            .padding(horizontal = ROW_PAD, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = colour)
    }
}

/** The green switch iOS uses, rather than the accent colour Material would. */
@Composable
internal fun RowSwitch(checked: Boolean, enabled: Boolean, onCheckedChange: () -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = { onCheckedChange() },
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = switchOnColor(),
            checkedBorderColor = switchOnColor(),
        ),
    )
}

/** The full-width tinted button iOS puts at the bottom of a sheet. */
@Composable
internal fun PrimaryButton(label: String, onClick: () -> Unit, filled: Boolean = true) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = if (filled) {
            ButtonDefaults.buttonColors()
        } else {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.primary,
            )
        },
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}

/** One paired receiver. The one getting the photos right now carries the check. */
@Composable
internal fun PeerRow(peer: Peer, active: Boolean, onClick: () -> Unit) {
    SettingsRow(
        label = peer.name.ifBlank { peer.host },
        onClick = onClick,
        leading = {
            Icon(
                Icons.Default.Smartphone,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        },
        supporting = {
            Text(
                stringResource(R.string.listening, peer.host, peer.port),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailing = {
            if (active) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = stringResource(R.string.peer_active),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

/**
 * The grey track with one white pill in it that iOS uses to filter a list. It
 * shares the width evenly, so the labels are kept short.
 */
@Composable
internal fun SegmentedTabs(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EDGE)
            .clip(RoundedCornerShape(9.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (key, label) ->
            val on = key == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(
                        if (on) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
                    )
                    .clickable { onSelect(key) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
        }
    }
}

/** One ledger entry: what it was, where it came from, and why it failed. */
@Composable
internal fun PhotoRow(row: PhotoRecord) {
    SettingsRow(
        label = row.displayName,
        leading = {
            if (row.kind == ItemKind.PHOTO) {
                PhotoThumb(row.mediaId, Modifier.size(40.dp))
            } else {
                Icon(
                    Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = stringResource(R.string.pick_files),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp),
                )
            }
        },
        supporting = {
            Text(
                if (row.album.isBlank()) {
                    stringResource(R.string.photo_meta, row.size / 1024)
                } else {
                    stringResource(R.string.photo_meta_album, row.album, row.size / 1024)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val error = row.lastError
            if (!error.isNullOrBlank()) {
                Text(
                    error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                )
            }
        },
    )
}

@Composable
internal fun PhotoThumb(
    mediaId: Long,
    modifier: Modifier,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    shape: Shape = RoundedCornerShape(6.dp),
) {
    val context = LocalContext.current
    var bitmap by remember(mediaId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(mediaId) {
        bitmap = withContext(Dispatchers.IO) { Thumbs.load(context, mediaId) }
    }
    val shaped = if (onClick == null) {
        modifier.clip(shape)
    } else {
        modifier.clip(shape).clickable(onClick = onClick)
    }
    val current = bitmap
    if (current == null) {
        Box(shaped.background(MaterialTheme.colorScheme.surfaceVariant))
    } else {
        Image(
            bitmap = current.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = shaped,
        )
    }
}
