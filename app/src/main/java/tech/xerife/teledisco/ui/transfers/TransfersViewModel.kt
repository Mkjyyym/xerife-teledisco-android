package tech.xerife.teledisco.ui.transfers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import tech.xerife.teledisco.engine.TransferBus
import tech.xerife.teledisco.engine.TransferUiState
import javax.inject.Inject

/**
 * Feeds the Transfers screen from [TransferBus] — the same live source the
 * foreground notification reads — and forwards pause/resume/cancel commands.
 */
@HiltViewModel
class TransfersViewModel @Inject constructor(
    private val transferBus: TransferBus,
) : ViewModel() {

    /** Active transfers first (newest last), finished entries after them. */
    val transfers: StateFlow<List<TransferUiState>> = transferBus.transfers
        .map { list -> list.sortedBy { it.state in TransferBus.FINISHED_STATES } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    data class Summary(
        val activeCount: Int = 0,
        val runningCount: Int = 0,
        val pausedCount: Int = 0,
        val aggregateSpeedBps: Long = 0L,
        val aggregateFraction: Float = 0f,
    )

    /** Aggregate live summary rendered inside the big header ring. */
    val summary: StateFlow<Summary> = combine(transferBus.transfers) { list -> list }
        .map { list ->
            val active = list.filter { it.state in TransferBus.ACTIVE_STATES }
            val totalBytes = active.sumOf { it.totalBytes }
            val doneBytes = active.sumOf { it.transferredBytes }
            Summary(
                activeCount = active.size,
                runningCount = active.count { it.state == "RUNNING" },
                pausedCount = active.count { it.state == "PAUSED" },
                aggregateSpeedBps = active.sumOf { it.speedBps },
                aggregateFraction = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Summary())

    // ------------------------------------------------------------ live controls

    fun pause(transferId: String) = transferBus.pause(transferId)

    fun resume(transferId: String) = transferBus.resume(transferId)

    fun cancel(transferId: String) = transferBus.cancel(transferId)

    fun pauseAll() = transferBus.pauseAll()

    fun resumeAll() = transferBus.resumeAll()

    fun clearFinished() = transferBus.clearFinished()
}
