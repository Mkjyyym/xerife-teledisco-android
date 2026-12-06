package tech.xerife.teledisco.ui.transfers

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import tech.xerife.teledisco.R
import tech.xerife.teledisco.engine.TransferBus
import tech.xerife.teledisco.engine.TransferKind
import tech.xerife.teledisco.engine.TransferUiState
import tech.xerife.teledisco.ui.components.EmptyState
import tech.xerife.teledisco.ui.components.ProgressRing
import tech.xerife.teledisco.ui.theme.BadgeArchive
import tech.xerife.teledisco.ui.theme.BadgeAudio
import tech.xerife.teledisco.ui.theme.BadgeDocument
import tech.xerife.teledisco.ui.theme.BadgeImage
import tech.xerife.teledisco.ui.theme.BadgeOther
import tech.xerife.teledisco.ui.theme.BadgeProgram
import tech.xerife.teledisco.ui.theme.BadgeVideo
import tech.xerife.teledisco.util.Formatters
import tech.xerife.teledisco.work.TransferForegroundService

/**
 * مركز التحويلات — live transfer hub: an aggregate progress ring in the header,
 * one ring card per transfer with speed / ETA / chunk counters and direct
 * pause/resume/cancel controls wired to [TransferBus].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen(
    viewModel: TransfersViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val transfers by viewModel.transfers.collectAsState()
    val summary by viewModel.summary.collectAsState()

    // Keep the foreground notification alive while this screen is open and
    // work is actually moving through the bus.
    LaunchedEffect(summary.activeCount) {
        if (summary.activeCount > 0) TransferForegroundService.start(context)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.transfers_title)) },
            actions = {
                if (summary.pausedCount > 0) {
                    IconButton(onClick = { viewModel.resumeAll() }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.transfers_resume_all))
                    }
                }
                if (summary.runningCount > 0) {
                    IconButton(onClick = { viewModel.pauseAll() }) {
                        Icon(Icons.Filled.Pause, contentDescription = stringResource(R.string.transfers_pause_all))
                    }
                }
                if (transfers.any { it.state in TransferBus.FINISHED_STATES }) {
                    IconButton(onClick = { viewModel.clearFinished() }) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.transfers_clear_finished))
                    }
                }
            },
        )

        if (transfers.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.transfers_empty),
                hint = stringResource(R.string.transfers_empty_hint),
                icon = Icons.Filled.Speed,
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (summary.activeCount > 0) {
                    item(key = "summary") { SummaryCard(summary = summary) }
                }
                items(transfers, key = { it.id }) { transfer ->
                    TransferCard(
                        transfer = transfer,
                        onPause = { viewModel.pause(transfer.id) },
                        onResume = { viewModel.resume(transfer.id) },
                        onCancel = { viewModel.cancel(transfer.id) },
                    )
                }
                item(key = "bottom-space") { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }
}

/** Header card: aggregate ring + total speed + active counters. */
@Composable
private fun SummaryCard(summary: TransfersViewModel.Summary) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(18.dp),
        ) {
            ProgressRing(
                fraction = summary.aggregateFraction,
                stroke = 10.dp,
                color = MaterialTheme.colorScheme.primary,
            ) {
                Text(
                    text = "${(summary.aggregateFraction * 100).toInt()}%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.width(18.dp))
            Column {
                Text(
                    text = stringResource(R.string.transfers_foreground_running, summary.activeCount, Formatters.speed(summary.aggregateSpeedBps)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SummaryChip(
                        text = stringResource(R.string.transfers_state_running) + " × ${summary.runningCount}",
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    if (summary.pausedCount > 0) {
                        SummaryChip(
                            text = stringResource(R.string.transfers_state_paused) + " × ${summary.pausedCount}",
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryChip(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.16f),
        contentColor = color,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** One transfer: progress ring, identity, live stats and control buttons. */
@Composable
private fun TransferCard(
    transfer: TransferUiState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
) {
    val active = transfer.state in TransferBus.ACTIVE_STATES
    val accent = remember(transfer.state) { stateAccent(transfer.state) }
    val paused = transfer.state == "PAUSED"

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (active) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (active) 3.dp else 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProgressRing(
                    fraction = transfer.fraction,
                    stroke = 7.dp,
                    color = accent,
                ) {
                    Text(
                        text = "${(transfer.fraction * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (transfer.kind == TransferKind.UPLOAD) {
                                Icons.Filled.CloudUpload
                            } else {
                                Icons.Filled.CloudDownload
                            },
                            contentDescription = stringResource(
                                if (transfer.kind == TransferKind.UPLOAD) R.string.transfers_upload else R.string.transfers_download,
                            ),
                            tint = accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (transfer.kind == TransferKind.UPLOAD) R.string.transfers_upload else R.string.transfers_download,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = transfer.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = transfer.folderName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StateChip(state = transfer.state, accent = accent)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = Formatters.bytes(transfer.transferredBytes) + " / " + Formatters.bytes(transfer.totalBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (active) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = liveStatsLine(transfer),
                    style = MaterialTheme.typography.bodySmall,
                    color = accent,
                )
            }

            if (active) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = if (paused) onResume else onPause,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = if (paused) Icons.Filled.PlayCircle else Icons.Filled.PauseCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(if (paused) R.string.transfers_resume else R.string.transfers_pause),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.StopCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.transfers_cancel),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

/** Speed + ETA + chunk counter line, omitting what the state does not have. */
@Composable
private fun liveStatsLine(transfer: TransferUiState): String {
    val parts = mutableListOf<String>()
    if (transfer.state == "RUNNING" && transfer.speedBps > 0) {
        parts += stringResource(R.string.transfers_speed, Formatters.speed(transfer.speedBps))
    }
    if (transfer.state == "RUNNING" && transfer.etaSeconds > 0) {
        parts += stringResource(R.string.transfers_eta, Formatters.eta(transfer.etaSeconds))
    }
    if (transfer.chunkCount > 1) {
        parts += stringResource(R.string.transfers_chunk_progress, transfer.chunkIndex, transfer.chunkCount)
    }
    return if (parts.isEmpty()) "…" else parts.joinToString(" • ")
}

@Composable
private fun StateChip(state: String, accent: Color) {
    val labelRes = when (state) {
        "RUNNING" -> R.string.transfers_state_running
        "PAUSED" -> R.string.transfers_state_paused
        "QUEUED" -> R.string.transfers_state_queued
        "COMPLETED" -> R.string.transfers_state_completed
        "FAILED" -> R.string.transfers_state_failed
        "CANCELED" -> R.string.transfers_state_canceled
        "SYNCING" -> R.string.transfers_state_syncing
        else -> R.string.transfers_state_running
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.16f),
        contentColor = accent,
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Status accent color shared by the ring, kind icon and state chip. */
private fun stateAccent(state: String): Color = when (state) {
    "RUNNING" -> BadgeDocument
    "PAUSED" -> BadgeArchive
    "QUEUED" -> BadgeOther
    "COMPLETED" -> BadgeImage
    "FAILED" -> BadgeProgram
    "CANCELED" -> BadgeOther
    "SYNCING" -> BadgeVideo
    else -> BadgeOther
}
