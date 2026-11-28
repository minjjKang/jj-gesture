package io.github.minjj.oho

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.Vibrator
import android.provider.Settings
import android.widget.Toast

/** Supplies device state to the panel and its read-only preview. */
internal class QuickToolsControls(
    private val context: Context,
    private val config: QuickToolsConfig,
    private val openWriteAccess: () -> Unit,
    private val setSoundMode: (Int, () -> Unit) -> Boolean,
    sharedTorch: TorchControl?,
    private val onState: (State) -> Unit,
    private val readBrightness: (() -> Int?)? = null,
    private val previewBrightness: ((Int) -> Unit)? = null,
    private val commitBrightness: ((Int, (Boolean) -> Unit) -> Unit)? = null
) {
    data class Status(val label: Int = 0, val checked: Boolean? = null, val enabled: Boolean = true)
    data class Level(val min: Int, val max: Int, val value: Int, val status: Status = Status())

    enum class SoundMode(val value: Int, val icon: Int, val label: Int) {
        SOUND(AudioManager.RINGER_MODE_NORMAL, R.drawable.ic_qt_volume, R.string.quick_tools_ringer_sound),
        VIBRATE(AudioManager.RINGER_MODE_VIBRATE, R.drawable.ic_qt_vibrate, R.string.quick_tools_ringer_vibrate),
        SILENT(AudioManager.RINGER_MODE_SILENT, R.drawable.ic_qt_silent, R.string.quick_tools_ringer_silent)
    }

    data class State(
        val brightness: Level,
        val volume: Level,
        val soundMode: SoundMode?,
        val autoBrightness: Status,
        val rotation: Status,
        val flashlight: Status,
        val systemToggles: Map<QuickTool, Status>,
        val needsWriteAccess: Boolean
    )

    private val resolver = context.contentResolver
    private val audio by lazy { context.getSystemService(AudioManager::class.java) }
    private val soundModeVisible = config.volume || QuickTool.SOUND_MODE in config.tools
    private val hasVibrator = soundModeVisible && context.getSystemService(Vibrator::class.java)?.hasVibrator() == true
    private val systemTools = config.tools.filter { it.systemToggle != null }
    private val rotationVisible = QuickTool.ROTATION in config.tools
    private val torch by lazy { sharedTorch ?: TorchControl(context) }
    private val ownsTorch = sharedTorch == null
    private val handler = Handler(Looper.getMainLooper())
    private val supportsAutoBrightness = config.brightness &&
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_LIGHT) != null
    private var lastState: State? = null
    private var pendingSoundMode: SoundMode? = null
    private var previewingBrightness: Int? = null
    private var pendingBrightness: Int? = null
    private var started = false
    private val refresh = object : Runnable {
        override fun run() {
            publish()
            handler.postDelayed(this, 500)
        }
    }
    fun start() {
        if (started) return
        started = true
        if (QuickTool.FLASHLIGHT in config.tools) {
            torch.onChanged = { publish() }
            torch.start()
        }
        publish()
        if (config.brightness || soundModeVisible || rotationVisible || systemTools.isNotEmpty()) {
            handler.postDelayed(refresh, 500)
        }
    }

    fun stop() {
        if (!started) return
        val finalBrightness = previewingBrightness
        previewingBrightness = null
        pendingBrightness = null
        if (finalBrightness != null && Settings.System.canWrite(context)) {
            commitBrightness?.invoke(finalBrightness) {}
        }
        started = false
        handler.removeCallbacksAndMessages(null)
        if (QuickTool.FLASHLIGHT in config.tools) {
            torch.onChanged = null
            if (ownsTorch) torch.stop()
        }
        lastState = null
    }

    fun refreshState() = publish(force = true)

    fun previewBrightness(value: Int) {
        if (!Settings.System.canWrite(context)) {
            openWriteAccess()
            return
        }
        previewingBrightness = value
        pendingBrightness = value
        val preview = previewBrightness
        if (preview != null) {
            preview(value)
        } else {
            writeSetting(Settings.System.SCREEN_BRIGHTNESS, value, R.string.quick_tools_brightness)
        }
    }

    fun commitBrightness(value: Int) {
        if (!Settings.System.canWrite(context)) {
            openWriteAccess()
            return
        }
        previewingBrightness = null
        pendingBrightness = value
        val commit = commitBrightness
        if (commit != null) {
            commit(value) { ok ->
                if (!ok && started) changeError(R.string.quick_tools_brightness)
                if (pendingBrightness == value) pendingBrightness = null
                if (started) publish(force = true)
            }
        } else {
            pendingBrightness = null
            writeSetting(Settings.System.SCREEN_BRIGHTNESS, value, R.string.quick_tools_brightness)
        }
    }

    fun toggleAutoBrightness() {
        if (!supportsAutoBrightness) return
        val mode = setting(Settings.System.SCREEN_BRIGHTNESS_MODE) ?: return
        val target = if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        } else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        writeSetting(Settings.System.SCREEN_BRIGHTNESS_MODE, target, R.string.quick_tools_auto_brightness)
    }

    fun toggleRotation() {
        toggleAutoRotation(context, openWriteAccess)
        publish(force = true)
    }

    fun setVolume(value: Int) {
        if (runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0) }.isFailure) {
            Toast.makeText(context, R.string.quick_tools_volume_error, Toast.LENGTH_SHORT).show()
        }
        publish(force = true)
    }

    fun cycleSoundMode() {
        val current = lastState?.soundMode ?: return
        val target = when (current) {
            SoundMode.SOUND -> if (hasVibrator) SoundMode.VIBRATE else SoundMode.SILENT
            SoundMode.VIBRATE -> SoundMode.SILENT
            SoundMode.SILENT -> SoundMode.SOUND
        }
        if (setSoundMode(target.value, ::finishSoundModeChange)) {
            pendingSoundMode = target
            showSoundMode(target)
        }
    }

    private fun finishSoundModeChange() {
        pendingSoundMode = null
        if (started) showSoundMode(readSoundMode())
    }

    private fun showSoundMode(mode: SoundMode?) {
        val state = lastState ?: return
        if (state.soundMode == mode) return
        val updated = state.copy(soundMode = mode)
        lastState = updated
        onState(updated)
    }

    private fun readSoundMode(): SoundMode? = runCatching {
        val current = audio.ringerMode
        if (audio.isVolumeFixed) null else SoundMode.entries.firstOrNull { it.value == current }
    }.getOrNull()

    fun toggleFlashlight() = torch.toggle()

    private fun setting(key: String): Int? =
        runCatching { Settings.System.getInt(resolver, key) }.getOrNull()

    private fun writeSetting(key: String, value: Int, label: Int) {
        if (!Settings.System.canWrite(context)) {
            openWriteAccess()
            return
        }
        if (runCatching { Settings.System.putInt(resolver, key, value) }.getOrDefault(false).not()) {
            changeError(label)
        }
        publish(force = true)
    }

    private fun changeError(label: Int) {
        Toast.makeText(context, context.getString(R.string.quick_tools_change_error, context.getString(label)),
            Toast.LENGTH_SHORT).show()
    }

    private fun publish(force: Boolean = false) {
        if (!started) return
        val canWrite = (config.brightness || rotationVisible) && Settings.System.canWrite(context)
        val brightness = if (config.brightness) {
            pendingBrightness ?: readBrightness?.invoke() ?: setting(Settings.System.SCREEN_BRIGHTNESS)
        } else null
        val brightnessMode = if (config.brightness) setting(Settings.System.SCREEN_BRIGHTNESS_MODE) else null
        val isAuto = brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        val rotation = if (rotationVisible) setting(Settings.System.ACCELEROMETER_ROTATION) else null
        val unavailable = Status(R.string.quick_tools_unavailable, enabled = false)
        val permission = Status(R.string.quick_tools_permission_needed)
        val brightnessStatus = when {
            brightness == null -> unavailable
            !canWrite -> permission.copy(enabled = false)
            else -> Status()
        }
        val autoStatus = when {
            !supportsAutoBrightness -> Status(enabled = false)
            brightnessMode == null -> unavailable
            !canWrite -> permission.copy(checked = isAuto)
            else -> Status(checked = isAuto)
        }
        val rotationStatus = when {
            rotation == null -> unavailable
            !canWrite -> permission.copy(checked = rotation != 0)
            else -> Status(checked = rotation != 0)
        }
        val flashlight = when {
            QuickTool.FLASHLIGHT !in config.tools -> unavailable
            !torch.supported -> Status(R.string.quick_tools_no_flash, enabled = false)
            torch.enabled == null -> Status(R.string.quick_tools_flash_busy, enabled = false)
            else -> Status(checked = torch.enabled, enabled = !torch.pending)
        }
        val volume = if (config.volume) runCatching {
            val stream = AudioManager.STREAM_MUSIC
            val status = if (audio.isVolumeFixed) Status(R.string.quick_tools_fixed_volume, enabled = false) else Status()
            Level(audio.getStreamMinVolume(stream), audio.getStreamMaxVolume(stream), audio.getStreamVolume(stream), status)
        }.getOrNull() else null
        val soundMode = if (soundModeVisible) pendingSoundMode ?: readSoundMode() else null
        val systemToggles = systemTools.associateWith { tool ->
            val toggle = checkNotNull(tool.systemToggle)
            val checked = toggle.isEnabled(context)
            val requiresShizuku = toggle != QuickToolsSystemToggle.NIGHT || !toggle.canSet(context)
            val label = when {
                checked == null -> R.string.quick_tools_unavailable
                requiresShizuku && !ShizukuBridge.authorized() -> R.string.quick_tools_shizuku_required
                else -> 0
            }
            Status(label, checked)
        }
        val state = State(Level(1, 255, brightness ?: 1, brightnessStatus), volume ?: Level(0, 1, 0, unavailable),
            soundMode, autoStatus, rotationStatus, flashlight, systemToggles, brightness != null && !canWrite)
        if (force || state != lastState) {
            lastState = state
            onState(state)
        }
    }
}

internal fun toggleAutoRotation(context: Context, openWriteAccess: () -> Unit) {
    if (!Settings.System.canWrite(context)) {
        openWriteAccess()
        return
    }
    val updated = runCatching {
        val resolver = context.contentResolver
        val key = Settings.System.ACCELEROMETER_ROTATION
        val current = Settings.System.getInt(resolver, key)
        Settings.System.putInt(resolver, key, if (current == 0) 1 else 0)
    }.getOrDefault(false)
    if (!updated) {
        val label = context.getString(R.string.quick_tool_rotation)
        Toast.makeText(context, context.getString(R.string.quick_tools_change_error, label), Toast.LENGTH_SHORT).show()
    }
}
