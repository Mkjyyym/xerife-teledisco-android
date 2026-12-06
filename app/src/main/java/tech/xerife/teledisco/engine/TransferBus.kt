package tech.xerife.teledisco.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Kind of a transfer. */
enum class TransferKind { UPLOAD, DOWNLOAD }

/** Live control flags for one transfer. */
class TransferControl {
    val paused = AtomicBoolean(false)
    val canceled = AtomicBoolean(false)
}

/** Snapshot rendered by the Transfers screen and the foreground notification. */
data class TransferUiState(
    val id: String,
    val kind: TransferKind,
    val displayName: String,
    val folderName: String,
    val totalBytes: Long,
    val transferredBytes: Long,
    val chunkIndex: Int,
    val chunkCount: Int,
    val state: String,
    val speedBps: Long,
    val etaSeconds: Long,
    val startedAt: Long,
) {
    val fraction: Float
        get() = if (totalBytes > 0) (transferredBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/**
 * Single source of truth for live transfer progress, plus pause/resume/cancel
 * control channels consumed by [TransferEngine] between chunks and during
 * progress ticks.
 */
@Singleton
class TransferBus @Inject constructor() {

    private val _transfers = MutableStateFlow<List<TransferUiState>>(emptyList())
    val transfers: StateFlow<List<TransferUiState>> = _transfers.asStateFlow()

    private val controls = ConcurrentHashMap<String, TransferControl>()
    private val speedTrackers = ConcurrentHashMap<String, SpeedTracker>()

    val activeTransfers: List<TransferUiState>
        get() = _transfers.value.filter { it.state in ACTIVE_STATES }

    /** Creates a new transfer in QUEUED state and returns its id. */
    fun begin(
        kind: TransferKind,
        displayName: String,
        folderName: String,
        totalBytes: Long,
        chunkCount: Int,
    ): String {
        val id = UUID.randomUUID().toString()
        controls[id] = TransferControl()
        speedTrackers[id] = SpeedTracker()
        _transfers.update { current ->
            current + TransferUiState(
                id = id,
                kind = kind,
                displayName = displayName,
                folderName = folderName,
                totalBytes = totalBytes,
                transferredBytes = 0L,
                chunkIndex = 0,
                chunkCount = chunkCount,
                state = "QUEUED",
                speedBps = 0L,
                etaSeconds = 0L,
                startedAt = System.currentTimeMillis(),
            )
        }
        return id
    }

    fun updateProgress(id: String, transferredBytes: Long, chunkIndex: Int? = null) {
        _transfers.update { current ->
            current.map { state ->
                if (state.id != id) return@map state
                val tracker = speedTrackers[id] ?: SpeedTracker()
                val speed = tracker.sample(transferredBytes)
                val eta = if (speed > 0 && state.totalBytes > transferredBytes) {
                    (state.totalBytes - transferredBytes) / speed
                } else {
                    0L
                }
                state.copy(
                    transferredBytes = transferredBytes,
                    chunkIndex = chunkIndex ?: state.chunkIndex,
                    state = if (state.state == "QUEUED") "RUNNING" else state.state,
                    speedBps = speed,
                    etaSeconds = eta,
                )
            }
        }
    }

    fun setState(id: String, state: String) {
        _transfers.update { current ->
            current.map { if (it.id == id) it.copy(state = state) else it }
        }
    }

    fun complete(id: String) {
        val tracker = speedTrackers[id]
        _transfers.update { current ->
            current.map {
                if (it.id == id) {
                    it.copy(state = "COMPLETED", transferredBytes = it.totalBytes, speedBps = 0L, etaSeconds = 0L)
                } else {
                    it
                }
            }
        }
        controls.remove(id)
        tracker?.close()
    }

    fun fail(id: String) {
        _transfers.update { current -> current.map { if (it.id == id) it.copy(state = "FAILED") else it } }
        controls.remove(id)
        speedTrackers[id]?.close()
    }

    fun cancel(id: String) {
        controls[id]?.canceled?.set(true)
        setState(id, "CANCELED")
        controls.remove(id)
        speedTrackers[id]?.close()
    }

    fun pause(id: String) {
        controls[id]?.paused?.set(true)
        setState(id, "PAUSED")
    }

    fun resume(id: String) {
        controls[id]?.paused?.set(false)
        setState(id, "RUNNING")
    }

    fun pauseAll() {
        controls.values.forEach { it.paused.set(true) }
        _transfers.update { current -> current.map { if (it.state == "RUNNING") it.copy(state = "PAUSED") else it } }
    }

    fun resumeAll() {
        controls.values.forEach { it.paused.set(false) }
        _transfers.update { current -> current.map { if (it.state == "PAUSED") it.copy(state = "RUNNING") else it } }
    }

    fun isPaused(id: String): Boolean = controls[id]?.paused?.get() ?: false

    fun isCanceled(id: String): Boolean = controls[id]?.canceled?.get() ?: true

    /** Throws [TransferCanceledException] when the transfer was canceled. */
    fun checkCanceled(id: String) {
        if (isCanceled(id)) throw TransferCanceledException(id)
    }

    /** Blocks (suspending) while the transfer is paused. */
    suspend fun awaitWhilePaused(id: String, pollMillis: Long = 300L) {
        while (isPaused(id) && !isCanceled(id)) {
            kotlinx.coroutines.delay(pollMillis)
        }
        checkCanceled(id)
    }

    fun clearFinished() {
        _transfers.update { current -> current.filterNot { it.state in FINISHED_STATES } }
    }

    fun reset() {
        _transfers.value = emptyList()
        controls.clear()
        speedTrackers.values.forEach { it.close() }
        speedTrackers.clear()
    }

    companion object {
        val ACTIVE_STATES = setOf("QUEUED", "RUNNING", "PAUSED")
        val FINISHED_STATES = setOf("COMPLETED", "FAILED", "CANCELED")
    }
}

/** Thrown when the user cancels an in-flight transfer. */
class TransferCanceledException(val transferId: String) : Exception("Transfer canceled")

/**
 * Exponentially-weighted speed tracker; `sample` is fed cumulative bytes and
 * returns a smoothed bytes-per-second value.
 */
class SpeedTracker {
    private var lastBytes = 0L
    private var lastTime = System.currentTimeMillis()
    private var smoothedSpeed = 0.0
    private var closed = false

    fun sample(totalBytes: Long): Long {
        if (closed) return smoothedSpeed.toLong()
        val now = System.currentTimeMillis()
        val elapsed = now - lastTime
        if (elapsed < SAMPLE_WINDOW_MS) return smoothedSpeed.toLong()
        val delta = (totalBytes - lastBytes).coerceAtLeast(0L)
        val instantSpeed = delta * 1000.0 / elapsed
        smoothedSpeed = if (smoothedSpeed == 0.0) instantSpeed else {
            SMOOTHING * instantSpeed + (1 - SMOOTHING) * smoothedSpeed
        }
        lastBytes = totalBytes
        lastTime = now
        return smoothedSpeed.toLong()
    }

    fun close() {
        closed = true
    }

    companion object {
        private const val SAMPLE_WINDOW_MS = 500L
        private const val SMOOTHING = 0.4
    }
}
