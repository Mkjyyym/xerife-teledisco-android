package tech.xerife.teledisco.ui.explorer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import tech.xerife.teledisco.R
import tech.xerife.teledisco.data.db.FileEntryEntity
import tech.xerife.teledisco.data.db.VirtualFolderEntity
import tech.xerife.teledisco.data.prefs.ViewMode
import tech.xerife.teledisco.ui.components.ConfirmDialog
import tech.xerife.teledisco.ui.components.EmptyState
import tech.xerife.teledisco.ui.components.FileTypeIcon
import tech.xerife.teledisco.ui.components.TypeBadge
import tech.xerife.teledisco.ui.theme.BadgeOther
import tech.xerife.teledisco.util.FileType
import tech.xerife.teledisco.util.Formatters
import tech.xerife.teledisco.work.TransferForegroundService

/** File explorer: folders ↔ files with grid/list views, search and pull-to-refresh. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplorerScreen(
    onPlay: (Long) -> Unit,
    viewModel: ExplorerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val folders by viewModel.folders.collectAsState()
    val selectedFolderId by viewModel.selectedFolderId.collectAsState()
    val files by viewModel.files.collectAsState()
    val query by viewModel.searchQuery.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()

    val viewMode = settings?.viewMode ?: ViewMode.GRID

    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            TransferForegroundService.start(context)
            viewModel.uploadFile(uri)
        }
    }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<FileEntryEntity?>(null) }
    var renameTarget by remember { mutableStateOf<FileEntryEntity?>(null) }
    var moveTarget by remember { mutableStateOf<FileEntryEntity?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.explorer_title)) },
            actions = {
                IconButton(onClick = { uploadLauncher.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = stringResource(R.string.quick_upload_file))
                }
                IconButton(onClick = { showNewFolderDialog = true }) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = stringResource(R.string.quick_new_folder))
                }
                IconButton(
                    onClick = {
                        viewModel.setViewMode(
                            if (viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID,
                        )
                    },
                ) {
                    Icon(
                        imageVector = if (viewMode == ViewMode.GRID) Icons.Filled.GridView else Icons.Filled.ViewList,
                        contentDescription = if (viewMode == ViewMode.GRID) {
                            stringResource(R.string.explorer_view_grid)
                        } else {
                            stringResource(R.string.explorer_view_list)
                        },
                    )
                }
            },
        )

        OutlinedTextField(
            value = query,
            onValueChange = viewModel::setSearchQuery,
            placeholder = { Text(stringResource(R.string.explorer_search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search)) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        )

        FolderChipsRow(
            folders = folders,
            selectedId = selectedFolderId,
            onSelect = viewModel::selectFolder,
        )

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            if (files.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.explorer_empty),
                    hint = stringResource(R.string.explorer_empty_hint),
                    icon = Icons.Filled.Folder,
                )
            } else when (viewMode) {
                ViewMode.GRID -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    gridItems(files, key = { it.id }) { file ->
                        FileGridCard(
                            file = file,
                            onPlay = onPlay,
                            onDelete = { deleteTarget = file },
                            onRename = { renameTarget = file },
                            onMove = { moveTarget = file },
                            onDownload = { viewModel.downloadNow(file.id) },
                        )
                    }
                }
                ViewMode.LIST -> LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(files, key = { it.id }) { file ->
                        FileListRow(
                            file = file,
                            onPlay = onPlay,
                            onDelete = { deleteTarget = file },
                            onRename = { renameTarget = file },
                            onMove = { moveTarget = file },
                            onDownload = { viewModel.downloadNow(file.id) },
                        )
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        NewFolderDialog(
            onCreate = { name ->
                showNewFolderDialog = false
                viewModel.createFolder(name)
            },
            onDismiss = { showNewFolderDialog = false },
        )
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.explorer_delete_confirm_title),
            body = stringResource(R.string.explorer_delete_confirm_body, target.displayName),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = { viewModel.deleteFile(target.id) },
            onDismiss = { deleteTarget = null },
        )
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = stringResource(R.string.explorer_rename),
            initial = target.displayName,
            onConfirm = { newName ->
                viewModel.renameFile(target.id, newName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }

    moveTarget?.let { target ->
        MoveFileDialog(
            folders = folders,
            currentFolderId = target.folderId,
            onMove = { destination ->
                viewModel.moveFile(target.id, destination)
                moveTarget = null
            },
            onDismiss = { moveTarget = null },
        )
    }
}

@Composable
private fun FolderChipsRow(
    folders: List<VirtualFolderEntity>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(folders.size) { index ->
            val folder = folders[index]
            FilterChip(
                selected = folder.id == selectedId,
                onClick = { onSelect(folder.id) },
                label = {
                    Text(
                        text = folder.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                },
            )
        }
    }
}

@Composable
private fun FileGridCard(
    file: FileEntryEntity,
    onPlay: (Long) -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDownload: () -> Unit,
) {
    val fileType = FileType.detect(file.displayName, file.mimeType)
    val playable = fileType == FileType.VIDEO || fileType == FileType.AUDIO || fileType == FileType.IMAGE
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.clickable(enabled = playable) { onPlay(file.id) },
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                FileTypeIcon(fileType = fileType, modifier = Modifier.size(30.dp))
                Spacer(modifier = Modifier.weight(1f))
                FileActionsMenu(onDelete, onRename, onMove, onDownload, playable, onPlay, file.id)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = file.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(6.dp))
            TypeBadge(fileType = fileType)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = Formatters.bytes(file.sizeBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (file.isChunked && file.chunkCount > 1) {
                Text(
                    text = stringResource(R.string.explorer_chunked_parts, file.chunkCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            } else {
                Text(
                    text = stringResource(R.string.explorer_single_file),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FileListRow(
    file: FileEntryEntity,
    onPlay: (Long) -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDownload: () -> Unit,
) {
    val fileType = FileType.detect(file.displayName, file.mimeType)
    val playable = fileType == FileType.VIDEO || fileType == FileType.AUDIO || fileType == FileType.IMAGE
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = playable) { onPlay(file.id) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            FileTypeIcon(fileType = fileType, modifier = Modifier.size(32.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(fileType = fileType)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = Formatters.bytes(file.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (file.isChunked && file.chunkCount > 1) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.explorer_chunked_parts, file.chunkCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
            FileActionsMenu(onDelete, onRename, onMove, onDownload, playable, onPlay, file.id)
        }
        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

@Composable
private fun FileActionsMenu(
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDownload: () -> Unit,
    playable: Boolean,
    onPlay: (Long) -> Unit,
    fileEntryId: Long,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (playable) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.explorer_play)) },
                    leadingIcon = { Icon(Icons.Filled.PlayCircle, contentDescription = null) },
                    onClick = {
                        expanded = false
                        onPlay(fileEntryId)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.explorer_download)) },
                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                onClick = {
                    expanded = false
                    onDownload()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.explorer_rename)) },
                leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null) },
                onClick = {
                    expanded = false
                    onRename()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.explorer_move_to)) },
                leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                onClick = {
                    expanded = false
                    onMove()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                onClick = {
                    expanded = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun NewFolderDialog(
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.explorer_new_folder_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(stringResource(R.string.explorer_new_folder_name)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.explorer_new_folder_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onCreate(name.trim()) }) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (value.isNotBlank()) onConfirm(value.trim()) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun MoveFileDialog(
    folders: List<VirtualFolderEntity>,
    currentFolderId: Long,
    onMove: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.explorer_pick_folder)) },
        text = {
            LazyColumn(modifier = Modifier.height(280.dp)) {
                items(folders.size) { index ->
                    val folder = folders[index]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onMove(folder.id) }
                            .padding(vertical = 10.dp),
                    ) {
                        Icon(
                            Icons.Filled.Folder,
                            contentDescription = null,
                            tint = if (folder.id == currentFolderId) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                BadgeOther
                            },
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(text = folder.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
