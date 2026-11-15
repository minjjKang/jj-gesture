package io.github.minjj.oho

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.widget.Toast
import io.github.minjj.oho.gesture.SlideSensitivity
import kotlin.math.roundToInt

private const val SLIDE_RANGE_DP = 150f

internal fun Context.beginSlideAdjustment(action: SlideAction, onLevel: (Int) -> Unit): ((Float, Long) -> Unit)? {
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
                val resolver = contentResolver
                val key = Settings.System.SCREEN_BRIGHTNESS
                val current = Settings.System.getInt(resolver, key)
                slideLevel(1..255, current, onLevel, ::showError) { value ->
                    if (Settings.System.putInt(resolver, key, value)) value else null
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
    range: IntRange, initial: Int, onLevel: (Int) -> Unit, onError: () -> Unit, setLevel: (Int) -> Int?
): (Float, Long) -> Unit {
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
    return { distance, time ->
        target = (target + sensitivity.move(distance, time) * unitsPerDp)
            .coerceIn(range.first.toFloat(), range.last.toFloat())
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
    }
}
