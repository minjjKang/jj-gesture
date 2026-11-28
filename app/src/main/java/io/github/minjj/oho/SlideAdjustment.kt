package io.github.minjj.oho

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.widget.Toast
import io.github.minjj.oho.gesture.SlideSensitivity
import kotlin.math.roundToInt

private const val SLIDE_RANGE_DP = 150f

class SlideSession(
    private val onMove: (Float, Long, Boolean) -> Unit,
    private val onFinish: () -> Unit = {}
) {
    fun move(distance: Float, time: Long, flush: Boolean = true) = onMove(distance, time, flush)
    fun finish() = onFinish()
}

internal fun Context.beginSlideAdjustment(
    action: SlideAction,
    displayId: Int,
    brightness: BrightnessControl,
    onLevel: (Int) -> Unit
): SlideSession? {
    fun showError() {
        Toast.makeText(this, getString(R.string.quick_tools_change_error, getString(action.label)),
            Toast.LENGTH_SHORT).show()
    }

    return runCatching {
        when (action) {
            SlideAction.NONE -> null
            SlideAction.BRIGHTNESS -> {
                if (!Settings.System.canWrite(this)) {
                    Toast.makeText(this, R.string.connection_write_settings, Toast.LENGTH_SHORT).show()
                    return null
                }
                val current = brightness.currentBrightness(displayId) ?: error("Brightness unavailable")
                var dirty = false
                var finished = false
                var latest = current.coerceIn(1..255)
                slideLevel(
                    range = 1..255,
                    initial = latest,
                    onLevel = onLevel,
                    onError = ::showError,
                    onFinish = {
                        if (dirty && !finished) {
                            finished = true
                            brightness.commit(displayId, latest) { ok -> if (!ok) showError() }
                        }
                    }
                ) { value ->
                    latest = value
                    dirty = true
                    brightness.preview(displayId, value)
                    value
                }
            }
            SlideAction.MEDIA_VOLUME -> {
                val audio = getSystemService(AudioManager::class.java)
                val stream = AudioManager.STREAM_MUSIC
                check(!audio.isVolumeFixed)
                val range = audio.getStreamMinVolume(stream)..audio.getStreamMaxVolume(stream)
                slideLevel(range, audio.getStreamVolume(stream), onLevel, ::showError) { value ->
                    audio.setStreamVolume(stream, value, 0)
                    audio.getStreamVolume(stream)
                }
            }
        }
    }.getOrElse {
        showError()
        null
    }
}

private fun slideLevel(
    range: IntRange,
    initial: Int,
    onLevel: (Int) -> Unit,
    onError: () -> Unit,
    onFinish: () -> Unit = {},
    setLevel: (Int) -> Int?
): SlideSession {
    var applied = initial.coerceIn(range)
    var target = applied.toFloat()
    val sensitivity = SlideSensitivity()
    var failed = false
    val unitsPerDp = (range.last - range.first) / SLIDE_RANGE_DP
    fun publish() {
        val percent = ((applied - range.first) * 100f / (range.last - range.first).coerceAtLeast(1)).roundToInt()
        onLevel(percent)
    }
    publish()
    return SlideSession(
        onMove = { distance, time, flush ->
            target = (target + sensitivity.move(distance, time) * unitsPerDp)
                .coerceIn(range.first.toFloat(), range.last.toFloat())
            if (!flush) return@SlideSession
            val level = target.roundToInt()
            if (!failed && level != applied) {
                val actual = runCatching { setLevel(level) }.getOrNull()
                if (actual != null) {
                    applied = actual.coerceIn(range)
                    if (applied != level) target = applied.toFloat()
                    publish()
                } else {
                    failed = true
                    onError()
                }
            }
        },
        onFinish = onFinish
    )
}
