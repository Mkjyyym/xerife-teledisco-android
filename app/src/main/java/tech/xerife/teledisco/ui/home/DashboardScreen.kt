package tech.xerife.teledisco.ui.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import tech.xerife.teledisco.R
import tech.xerife.teledisco.data.db.FileEntryEntity
import tech.xerife.teledisco.engine.TransferUiState
import tech.xerife.teledisco.work.TransferForegroundService
import tech.xerife.teledisco.ui.components.EmptyState
import tech.xerife.teledisco.ui.components.QuickActionPill
import tech.xerife.teledisco.ui.components.RequestNotificationsPermission
import tech.xerife.teledisco.ui.components.TypeBadge
import tech.xerife.teledisco.ui.components.FileTypeIcon
import tech.xerife.teledisco.ui.nav.Routes
import tech.xerife.teledisco.ui.theme.HeroGradientEnd
import tech.xerife.teledisco.ui.theme.HeroGradientMiddle
import tech.xerife.teledisco.ui.theme.HeroGradientStart
import tech.xerife.teledisco.util.FileType
import tech.xerife.teledisco.util.Formatters

/** Dashboard: hero storage card, quick actions, recent files carousel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onNavigate: (String) -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val fileCount by viewModel.fileCount.collectAsState()
    val folderCount by viewModel.folderCount.collectAsState()
    val totalBytes by viewModel.totalBytes.collectAsState()
    val recentFiles by viewModel.recentFiles.collectAsState()
    val activeTransfers by viewModel.activeTransfers.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val cacheUsage by viewModel.cacheUsageBytes.collectAsState()
    val isUploading by viewModel.isUploading.collectAsState()

    RequestNotificationsPermission()

    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            TransferForegroundService.start(context)
            viewModel.uploadFile(uri)
        }
    }

    var showNewFolderDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        TopAppBar(title = { Text(stringResource(R.string.dashboard_title)) })

        HeroCard(
            fileCount = fileCount,
            folderCount = folderCount,
            totalBytes = totalBytes,
            cacheUsageBytes = cacheUsage,
            cacheLimitBytes = settings?.cacheLimitBytes ?: 0L,
            isUploading = isUploading,
            onUpload = { uploadLauncher.launch(arrayOf("*/*")) },
            onNewFolder = { showNewFolderDialog = true },
            onSyncNow = { viewModel.syncNow() },
        )

        // Active transfers strip
        if (activeTransfers.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .clickable { onNavigate(Routes.TRANSFERS) },
            ) {
                Icon(
                    imageVector = Icons.Filled.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.transfers_foreground_running, activeTransfers.size, ""),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.nav_transfers),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        RecentFilesSection(
            files = recentFiles,
            onPlay = { fileId -> onNavigate(Routes.player(fileId)) },
        )

        val lastSync = settings?.lastSyncAtMillis ?: 0L
        Text(
            text = if (lastSync == 0L) {
                stringResource(R.string.dashboard_sync_never)
            } else {
                stringResource(R.string.dashboard_sync_last, Formatters.dateTime(lastSync))
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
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
}

@Composable
private fun HeroCard(
    fileCount: Int,
    folderCount: Int,
    totalBytes: Long,
    cacheUsageBytes: Long,
    cacheLimitBytes: Long,
    isUploading: Boolean,
    onUpload: () -> Unit,
    onNewFolder: () -> Unit,
    onSyncNow: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(HeroGradientStart, HeroGradientMiddle, HeroGradientEnd),
                    ),
                )
                .padding(20.dp),
        ) {
            Column {
                Text(
                    text = stringResource(R.string.dashboard_welcome),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = stringResource(R.string.dashboard_storage_unlimited),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = Formatters.bytes(totalBytes),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                HeroStat(stringResource(R.string.dashboard_files_count, Formatters.bytes(totalBytes)), fileCount)
                HeroStat(stringResource(R.string.dashboard_channels_count, folderCount), folderCount)

                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickActionPill(
                        label = stringResource(R.string.quick_upload_file),
                        icon = Icons.Filled.CloudUpload,
                        onClick = onUpload,
                    )
                    QuickActionPill(
                        label = stringResource(R.string.quick_new_folder),
                        icon = Icons.Filled.CreateNewFolder,
                        onClick = onNewFolder,
                    )
                    if (isUploading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        QuickActionPill(
                            label = stringResource(R.string.quick_sync_now),
                            icon = Icons.Filled.Sync,
                            onClick = onSyncNow,
                        )
                    }
                }
            }
        }

        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = stringResource(R.string.dashboard_cache_usage),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = {
                    val limit = cacheLimitBytes.takeIf { it > 0 } ?: 1L
                    (cacheUsageBytes.toFloat() / limit).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth().height(10.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(
                    R.string.dashboard_cache_details,
                    Formatters.bytes(cacheUsageBytes),
                    Formatters.bytes(cacheLimitBytes),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HeroStat(label: String, value: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
        Icon(
            imageVector = Icons.Filled.Folder,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.92f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "$value",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

@Composable
private fun RecentFilesSection(
    files: List<FileEntryEntity>,
    onPlay: (Long) -> Unit,
) {
    Column(modifier = Modifier.padding(top = 18.dp)) {
        Text(
            text = stringResource(R.string.dashboard_recent_files),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(modifier = Modifier.height(10.dp))
        if (files.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.dashboard_recent_empty),
                hint = stringResource(R.string.explorer_empty_hint),
                icon = Icons.Filled.CloudUpload,
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
            ) {
                items(files, key = { it.id }) { file ->
                    RecentFileCard(file = file, onPlay = onPlay)
                }
            }
        }
    }
}

@Composable
private fun RecentFileCard(file: FileEntryEntity, onPlay: (Long) -> Unit) {
    val fileType = FileType.detect(file.displayName, file.mimeType)
    val playable = fileType == FileType.VIDEO || fileType == FileType.AUDIO || fileType == FileType.IMAGE
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier
            .width(150.dp)
            .clickable(enabled = playable) { onPlay(file.id) },
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTypeIcon(fileType = fileType, modifier = Modifier.size(28.dp))
                Spacer(modifier = Modifier.weight(1f))
                TypeBadge(fileType = fileType)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = file.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (file.isChunked && file.chunkCount > 1) {
                    stringResource(R.string.explorer_chunked_parts, file.chunkCount)
                } else {
                    Formatters.bytes(file.sizeBytes)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.explorer_new_folder_title)) },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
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
            androidx.compose.material3.TextButton(
                onClick = { if (name.isNotBlank()) onCreate(name.trim()) },
            ) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
