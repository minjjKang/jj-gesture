package io.github.minjj.oho

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import java.util.concurrent.Executor

/**
 * Coalesces rapid brightness drag updates on a background worker, using Shizuku temporary
 * brightness for immediate backlight response when available and committing on release.
 */
internal class BrightnessControl(
    private val backend: Backend,
    private val executor: Executor,
    private val postMain: (Runnable) -> Unit,
    private val onEnsureRemote: () -> Unit = {},
    private val clock: () -> Long = SystemClock::uptimeMillis
) {
    internal interface Backend {
        fun setTemporaryBrightness(displayId: Int, value: Int): Boolean
        fun commitBrightness(displayId: Int, value: Int): Boolean
        fun clearTemporaryBrightness(displayId: Int)
        fun readSystemBrightness(): Int?
        fun writeSystemBrightness(value: Int): Boolean
    }

    private data class CommitRequest(
        val displayId: Int,
        val value: Int,
        val onSettled: ((Boolean) -> Unit)?
    )

    constructor(
        context: Context,
        remote: () -> IInputBridge?,
        connectRemote: () -> Unit,
        executor: Executor,
        postMain: (Runnable) -> Unit,
        clock: () -> Long = SystemClock::uptimeMillis
    ) : this(
        backend = object : Backend {
            private val resolver = context.contentResolver

            override fun setTemporaryBrightness(displayId: Int, value: Int): Boolean =
                ShizukuDisplayBrightness.setTemporaryBrightness(displayId, value) ||
                    runCatching { remote()?.setTemporaryBrightness(displayId, value) == true }.getOrDefault(false)

            override fun commitBrightness(displayId: Int, value: Int): Boolean =
                ShizukuDisplayBrightness.commitBrightness(displayId, value) ||
                    runCatching { remote()?.commitBrightness(displayId, value) == true }.getOrDefault(false)

            override fun clearTemporaryBrightness(displayId: Int) {
                if (!ShizukuDisplayBrightness.setTemporaryBrightness(displayId, -1)) {
                    runCatching { remote()?.setTemporaryBrightness(displayId, -1) }
                }
            }

            override fun readSystemBrightness(): Int? =
                runCatching { Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull()

            override fun writeSystemBrightness(value: Int): Boolean =
                runCatching { Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value) }.getOrDefault(false)
        },
        executor = executor,
        postMain = postMain,
        onEnsureRemote = { if (!ShizukuBridge.authorized() && remote() == null) connectRemote() },
        clock = clock
    )

    private val lock = Any()
    private var running = false
    private var closed = false
    private var pendingPreview: Pair<Int, Int>? = null
    private var pendingCommit: CommitRequest? = null
    private var temporaryDisplayId: Int? = null
    private var recentCommitDisplayId: Int? = null
    private var recentCommitValue = 0
    private var recentCommitAt = Long.MIN_VALUE

    fun preview(displayId: Int, value: Int) {
        val level = value.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
        onEnsureRemote()
        var supersededCommit: CommitRequest? = null
        synchronized(lock) {
            if (closed) return
            supersededCommit = pendingCommit
            pendingCommit = null
            pendingPreview = displayId to level
            scheduleDrainLocked()
        }
        supersededCommit?.onSettled?.let { callback -> postMain { callback(true) } }
    }

    fun commit(displayId: Int, value: Int, onSettled: ((Boolean) -> Unit)? = null) {
        val level = value.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
        onEnsureRemote()
        var supersededCommit: CommitRequest? = null
        synchronized(lock) {
            if (closed) {
                onSettled?.let { callback -> postMain { callback(false) } }
                return
            }
            pendingPreview = null
            supersededCommit = pendingCommit
            pendingCommit = CommitRequest(displayId, level, onSettled)
            recentCommitDisplayId = displayId
            recentCommitValue = level
            recentCommitAt = clock()
            scheduleDrainLocked()
        }
        supersededCommit?.onSettled?.let { callback -> postMain { callback(true) } }
    }

    fun currentBrightness(displayId: Int): Int? {
        synchronized(lock) {
            if (displayId == recentCommitDisplayId && clock() - recentCommitAt < COMMIT_SETTLE_MS) {
                return recentCommitValue
            }
        }
        return backend.readSystemBrightness()
    }

    fun close() {
        var cancelledCommit: CommitRequest? = null
        var tempDisplay: Int? = null
        synchronized(lock) {
            if (closed) return
            closed = true
            pendingPreview = null
            cancelledCommit = pendingCommit
            pendingCommit = null
            tempDisplay = temporaryDisplayId
            temporaryDisplayId = null
        }
        cancelledCommit?.onSettled?.let { callback -> postMain { callback(false) } }
        tempDisplay?.let { id ->
            runCatching { executor.execute { backend.clearTemporaryBrightness(id) } }
        }
    }

    private fun scheduleDrainLocked() {
        if (running) return
        running = true
        runCatching { executor.execute(::drain) }.onFailure { running = false }
    }

    private fun drain() {
        while (true) {
            var previewWork: Pair<Int, Int>? = null
            var commitWork: CommitRequest? = null
            synchronized(lock) {
                if (closed) {
                    running = false
                    return
                }
                when {
                    pendingCommit != null -> {
                        commitWork = pendingCommit
                        pendingCommit = null
                    }
                    pendingPreview != null -> {
                        previewWork = pendingPreview
                        pendingPreview = null
                    }
                    else -> {
                        running = false
                        return
                    }
                }
            }

            previewWork?.let { (displayId, value) ->
                if (backend.setTemporaryBrightness(displayId, value)) {
                    synchronized(lock) { temporaryDisplayId = displayId }
                } else {
                    val activeTemp = synchronized(lock) {
                        temporaryDisplayId.also { temporaryDisplayId = null }
                    }
                    if (activeTemp != null) backend.clearTemporaryBrightness(activeTemp)
                    backend.writeSystemBrightness(value)
                }
            }

            commitWork?.let { request ->
                val committed = backend.commitBrightness(request.displayId, request.value)
                val settled = if (committed) {
                    synchronized(lock) {
                        temporaryDisplayId = null
                        recentCommitDisplayId = request.displayId
                        recentCommitValue = request.value
                        recentCommitAt = clock()
                    }
                    true
                } else {
                    val written = backend.writeSystemBrightness(request.value)
                    val activeTemp = synchronized(lock) {
                        temporaryDisplayId.also { temporaryDisplayId = null }
                    }
                    if (activeTemp != null) backend.clearTemporaryBrightness(activeTemp)
                    if (written) {
                        synchronized(lock) {
                            recentCommitDisplayId = request.displayId
                            recentCommitValue = request.value
                            recentCommitAt = clock()
                        }
                    }
                    written
                }
                request.onSettled?.let { callback -> postMain { callback(settled) } }
            }
        }
    }

    private companion object {
        const val MIN_BRIGHTNESS = 1
        const val MAX_BRIGHTNESS = 255
        const val COMMIT_SETTLE_MS = 400L
    }
}
