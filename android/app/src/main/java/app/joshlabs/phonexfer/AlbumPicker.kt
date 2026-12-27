package app.joshlabs.phonexfer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.joshlabs.phonexfer.send.Album
import app.joshlabs.phonexfer.send.MediaStoreAlbums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PREVIEW_LIMIT = 300

@Composable
fun SourcePickerScreen(
    selectedIds: List<Long>,
    onSave: (List<Pair<Long, String>>) -> Unit,
    onSendPhotos: (List<Long>) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var albums by remember { mutableStateOf<List<Album>?>(null) }
    var opened by remember { mutableStateOf<Album?>(null) }
    val selected = remember { selectedIds.toMutableStateList() }
    LaunchedEffect(Unit) {
        albums = withContext(Dispatchers.IO) { MediaStoreAlbums.albums(context) }
    }
    val toggle: (Album) -> Unit = { album ->
        if (!selected.remove(album.id)) selected.add(album.id)
    }
    val album = opened
    if (album == null) {
        AlbumList(
            albums = albums,
            selected = selected,
            onToggle = toggle,
            onOpen = { opened = it },
            onSave = {
                val chosen = albums.orEmpty().filter { it.id in selected }
                onSave(chosen.map { it.id to it.name })
            },
            onBack = onBack,
        )
    } else {
        AlbumPhotos(
            album = album,
            checked = album.id in selected,
            onToggle = { toggle(album) },
            onSendPhotos = onSendPhotos,
            onBack = { opened = null },
        )
    }
}

/** Holds the one decision of the screen where it stays reachable while scrolling. */
@Composable
private fun ActionBar(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surface)
            .fillMaxWidth()
            .padding(EDGE),
    ) { content() }
}

@Composable
private fun AlbumList(
    albums: List<Album>?,
    selected: List<Long>,
    onToggle: (Album) -> Unit,
    onOpen: (Album) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val chosen = albums.orEmpty().filter { it.id in selected }
    val rows = albums.orEmpty()
    SubScaffold(
        title = stringResource(R.string.source_pick_title),
        onBack = onBack,
        bottomBar = {
            ActionBar {
                PrimaryButton(
                    label = if (chosen.isEmpty()) {
                        stringResource(R.string.source_save_none)
                    } else {
                        stringResource(R.string.source_save, chosen.size, chosen.sumOf { it.count })
                    },
                    onClick = onSave,
                )
            }
        },
    ) { modifier ->
        LazyColumn(modifier = modifier, contentPadding = PaddingValues(top = EDGE, bottom = EDGE)) {
            if (albums == null || rows.isEmpty()) {
                item {
                    SectionCard {
                        SettingsRow(
                            label = stringResource(
                                if (albums == null) R.string.source_loading else R.string.source_empty,
                            ),
                        )
                    }
                }
            }
            itemsIndexed(rows, key = { _, album -> album.id }) { index, album ->
                CardSlot(first = index == 0, last = index == rows.lastIndex) {
                    SettingsRow(
                        label = album.name,
                        onClick = { onToggle(album) },
                        leading = { PhotoThumb(album.coverId, Modifier.size(40.dp)) },
                        supporting = {
                            Text(
                                stringResource(R.string.source_count, album.count),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            if (album.id in selected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = stringResource(R.string.source_unpick),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                    )
                    // Opening an album is a second, quieter action on the same row.
                    CardDivider()
                    ActionRow(
                        label = stringResource(R.string.source_view),
                        onClick = { onOpen(album) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumPhotos(
    album: Album,
    checked: Boolean,
    onToggle: () -> Unit,
    onSendPhotos: (List<Long>) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var ids by remember(album.id) { mutableStateOf<List<Long>>(emptyList()) }
    // Tapping single photos is a one-shot send, not a change of source album.
    val picked = remember(album.id) { mutableStateListOf<Long>() }
    LaunchedEffect(album.id) {
        ids = withContext(Dispatchers.IO) {
            MediaStoreAlbums.photoIds(context, album.id, PREVIEW_LIMIT)
        }
    }
    SubScaffold(
        title = album.name,
        onBack = onBack,
        bottomBar = {
            ActionBar {
                when {
                    picked.isNotEmpty() -> PrimaryButton(
                        label = stringResource(R.string.send_picked, picked.size),
                        onClick = { onSendPhotos(picked.toList()) },
                    )
                    checked -> PrimaryButton(
                        label = stringResource(R.string.source_unpick),
                        onClick = onToggle,
                        filled = false,
                    )
                    else -> PrimaryButton(
                        label = stringResource(R.string.source_pick, album.count),
                        onClick = onToggle,
                    )
                }
            }
        },
    ) { modifier ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(THUMB_SIDE),
            modifier = modifier,
            contentPadding = PaddingValues(bottom = EDGE),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(modifier = Modifier.padding(bottom = 8.dp)) {
                    SectionFooter(stringResource(R.string.source_count, album.count))
                    SectionFooter(stringResource(R.string.pick_photos_hint))
                }
            }
            items(ids, key = { it }) { id ->
                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .clickable { if (!picked.remove(id)) picked.add(id) },
                ) {
                    PhotoThumb(id, Modifier.fillMaxSize())
                    if (id in picked) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = stringResource(R.string.picked_photo),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                        )
                    }
                }
            }
        }
    }
}
