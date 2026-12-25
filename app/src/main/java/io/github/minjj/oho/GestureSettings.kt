package io.github.minjj.oho

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.KeyEvent
import io.github.minjj.oho.gesture.*

enum class Action(val label: Int, val keyCode: Int? = null) {
    NONE(R.string.gesture_action_none),
    BACK(R.string.quick_tool_back, KeyEvent.KEYCODE_BACK),
    HOME(R.string.quick_tool_home, KeyEvent.KEYCODE_HOME),
    RECENTS(R.string.quick_tool_recents, KeyEvent.KEYCODE_APP_SWITCH),
    MENU(R.string.gesture_action_menu, KeyEvent.KEYCODE_MENU),
    ALL_APPS(R.string.gesture_action_all_apps, KeyEvent.KEYCODE_ALL_APPS),
    PREVIOUS_APP(R.string.gesture_action_previous_app),
    FORWARD(R.string.gesture_action_forward, KeyEvent.KEYCODE_FORWARD),
    NOTIFICATIONS(R.string.gesture_action_notifications),
    QUICK_SETTINGS(R.string.gesture_action_quick_settings),
    FLASHLIGHT(R.string.quick_tool_flashlight),
    SCREENSHOT(R.string.gesture_action_screenshot, KeyEvent.KEYCODE_SYSRQ),
    AUTO_ROTATION(R.string.quick_tool_rotation),
    ROTATE_RIGHT(R.string.gesture_action_rotate_right),
    QUICK_TOOLS(R.string.quick_tools_title),
    SLIDE(R.string.slide_gesture),
    LAUNCH_APP(R.string.launch_app),
    MEDIA_PREVIOUS(R.string.media_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS),
    MEDIA_PLAY_PAUSE(R.string.media_play_pause, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
    MEDIA_NEXT(R.string.media_next, KeyEvent.KEYCODE_MEDIA_NEXT)
}

enum class SlideAction(val label: Int) {
    NONE(R.string.gesture_action_none),
    BRIGHTNESS(R.string.quick_tools_brightness),
    MEDIA_VOLUME(R.string.quick_tools_volume)
}

data class HandleId(val side: Side, val slot: Int) {
    val prefix get() = "handle_${side.name}_${slot}_"
    val title get() = "${if (side == Side.LEFT) "왼쪽" else "오른쪽"} 핸들 ${slot + 1}"
    val color get() = COLORS[slot]
    val overlayColor get() = Color.argb(OVERLAY_ALPHA, Color.red(color), Color.green(color), Color.blue(color))

    companion object {
        const val SLOT_COUNT = 3
        private const val OVERLAY_ALPHA = 26
        private val COLORS = intArrayOf(0xFF246FD1.toInt(), 0xFF7950A6.toInt(), 0xFF258047.toInt())
    }
}

data class WaveStyle(val fillColor: Int, val borderColor: Int, val borderWidthDp: Int, val arrowColor: Int)

class GestureSettings(private val context: Context) {
    companion object {
        const val MIN_HANDLE_HEIGHT_DP = 80
        const val MAX_HANDLE_HEIGHT_DP = 4096
        internal const val KEY_SHOW_HANDLES = "showHandles"
        val bottomActions = listOf(Action.NONE, Action.BACK, Action.HOME, Action.RECENTS, Action.PREVIOUS_APP)
        fun defaultBottomAction(gesture: BottomGesture) = when (gesture) {
            BottomGesture.UP -> Action.HOME
            BottomGesture.UP_HOLD -> Action.RECENTS
            BottomGesture.LEFT, BottomGesture.RIGHT -> Action.PREVIOUS_APP
        }
    }

    val prefs = context.getSharedPreferences("gesture", Context.MODE_PRIVATE)
    init {
        migrateHandleGeometry()
        migrateFullHeight()
        migrateSlideAction()
        // Preserve the previous slide timing once, then keep it independent of hold.
        if (!prefs.contains("slideHold")) prefs.edit().putInt("slideHold", hold).apply()
    }

    var handleWidth: Int
        get() = prefs.getInt("sharedHandleWidth", 16).coerceIn(8, 32)
        set(value) { prefs.edit().putInt("sharedHandleWidth", value).apply() }
    var bottomEnabled: Boolean
        get() = prefs.getBoolean("bottomEnabled", false)
        set(value) { prefs.edit().putBoolean("bottomEnabled", value).apply() }
    var bottomWidthPercent: Int
        get() = prefs.getInt("bottomWidthPercent", 80).coerceIn(20, 100)
        set(value) { prefs.edit().putInt("bottomWidthPercent", value.coerceIn(20, 100)).apply() }
    var bottomHeightDp: Int
        get() = prefs.getInt("bottomHeightDp", 20).coerceIn(10, 50)
        set(value) { prefs.edit().putInt("bottomHeightDp", value.coerceIn(10, 50)).apply() }

    fun bottomAction(gesture: BottomGesture): Action {
        val name = prefs.getString("bottom_${gesture.name}", null)
        return bottomActions.find { it.name == name } ?: defaultBottomAction(gesture)
    }

    fun setBottomAction(gesture: BottomGesture, action: Action) {
        require(action in bottomActions)
        prefs.edit().putString("bottom_${gesture.name}", action.name).apply()
    }
    var fitKeyboard: Boolean
        get() = prefs.getBoolean("fitKeyboard", true)
        set(value) { prefs.edit().putBoolean("fitKeyboard", value).apply() }

    var pauseOnKeyboard: Boolean
        get() = prefs.getBoolean("pauseOnKeyboard", false)
        set(value) { prefs.edit().putBoolean("pauseOnKeyboard", value).apply() }
    var confirmInLandscape: Boolean
        get() = prefs.getBoolean("confirmInLandscape", false)
        set(value) { prefs.edit().putBoolean("confirmInLandscape", value).apply() }
    val landscape: Boolean get() = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    var separateLandscape: Boolean
        get() = prefs.getBoolean("separateLandscape", false)
        set(value) {
            val edit = prefs.edit()
            if (value && !prefs.contains("land_handle_pair_0_height")) {
                for (slot in 0 until HandleId.SLOT_COUNT) {
                    val id = HandleId(Side.LEFT, slot)
                    edit.putInt("land_" + pairKey(slot, "height"), height(id, false))
                        .putInt("land_" + pairKey(slot, "position"), position(id, false))
                    for (side in Side.entries) {
                        val handle = HandleId(side, slot)
                        edit.putBoolean("land_" + handle.prefix + "enabled", enabled(handle, false))
                    }
                }
            }
            edit.putBoolean("separateLandscape", value).apply()
        }
    private val landscapeProfile get() = separateLandscape && landscape
    private fun profileKey(key: String, useLandscape: Boolean) = if (useLandscape) "land_$key" else key

    var excludedPackages: Set<String>
        get() = prefs.getString("excludedPackages", "").orEmpty().split(',').filter(String::isNotEmpty).toSet()
        set(value) { prefs.edit().putString("excludedPackages", value.sorted().joinToString(",")).apply() }

    fun targetKey(id: HandleId, gesture: Gesture) = id.prefix + actionKey(gesture) + "_target"
    fun appTarget(id: HandleId, gesture: Gesture) = prefs.getString(targetKey(id, gesture), null)
    fun setAppTarget(id: HandleId, gesture: Gesture, target: String) {
        prefs.edit().putString(targetKey(id, gesture), target)
            .putString(id.prefix + actionKey(gesture), Action.LAUNCH_APP.name).apply()
    }
    var extendedEdgeMode: Boolean
        get() = prefs.getBoolean("extendedEdgeMode", false)
        set(value) { prefs.edit().putBoolean("extendedEdgeMode", value).apply() }
    var suppressSystemBack: Boolean
        get() = prefs.getBoolean("suppressSystemBack", false)
        set(value) { prefs.edit().putBoolean("suppressSystemBack", value).apply() }
    var distance: Int
        get() = prefs.getInt("distance", 48).coerceIn(24, 96)
        set(value) { prefs.edit().putInt("distance", value.coerceIn(24, 96)).apply() }

    var longDistance: Int
        get() = prefs.getInt("longDistance", 96).coerceIn(70, 192)
        set(value) { prefs.edit().putInt("longDistance", value.coerceIn(70, 192)).apply() }
    var hold: Int
        get() = quantizeHold(prefs.getInt("hold", 300))
        set(value) { prefs.edit().putInt("hold", quantizeHold(value)).apply() }
    var slideHold: Int
        get() = quantizeHold(prefs.getInt("slideHold", 300))
        set(value) { prefs.edit().putInt("slideHold", quantizeHold(value)).apply() }
    var instantLongGesture: Boolean
        get() = prefs.getBoolean("instantLongGesture", false)
        set(value) { prefs.edit().putBoolean("instantLongGesture", value).apply() }
    fun angles(side: Side): AngleZones {
        val prefix = "angles_${side.name}_"
        val legacy = prefs.getInt("angle", 30).coerceIn(10, 60)
        val upOuter = prefs.getInt(prefix + "upOuter", 70).coerceIn(10, 90)
        val downOuter = prefs.getInt(prefix + "downOuter", 70).coerceIn(10, 90)
        return AngleZones(
            upOuter,
            prefs.getInt(prefix + "upInner", legacy).coerceIn(5, upOuter - 5),
            prefs.getInt(prefix + "downInner", legacy).coerceIn(5, downOuter - 5),
            downOuter
        )
    }
    fun setAngles(values: Map<Side, AngleZones>) {
        val edit = prefs.edit()
        for ((side, zones) in values) {
            val prefix = "angles_${side.name}_"
            edit.putInt(prefix + "upOuter", zones.upOuter)
                .putInt(prefix + "upInner", zones.upInner)
                .putInt(prefix + "downInner", zones.downInner)
                .putInt(prefix + "downOuter", zones.downOuter)
        }
        edit.apply()
    }
    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(value) { prefs.edit().putBoolean("haptics", value).apply() }

    var fastVibration: Boolean
        get() = prefs.getBoolean("fastVibration", false)
        set(value) { prefs.edit().putBoolean("fastVibration", value).apply() }

    var vibrationStrength: Int
        get() = prefs.getInt("vibrationStrength", 50).coerceIn(0, 100)
        set(value) { prefs.edit().putInt("vibrationStrength", value.coerceIn(0, 100)).apply() }

    var showHandles: Boolean
        get() = prefs.getBoolean(KEY_SHOW_HANDLES, true)
        set(value) { prefs.edit().putBoolean(KEY_SHOW_HANDLES, value).apply() }

    var showActionLabel: Boolean
        get() = prefs.getBoolean("showActionLabel", false)
        set(value) { prefs.edit().putBoolean("showActionLabel", value).apply() }

    val defaultWaveStyle = WaveStyle(
        context.getColor(R.color.gesture_wave_fill), context.getColor(R.color.gesture_wave_border), 1,
        context.getColor(R.color.gesture_wave_arrow),
    )

    var waveStyle: WaveStyle
        get() = WaveStyle(
            prefs.getInt("waveFillColor", defaultWaveStyle.fillColor),
            prefs.getInt("waveBorderColor", defaultWaveStyle.borderColor),
            prefs.getInt("waveBorderWidth", defaultWaveStyle.borderWidthDp).coerceIn(0, 4),
            prefs.getInt("waveArrowColor", defaultWaveStyle.arrowColor),
        )
        set(value) {
            prefs.edit().putInt("waveFillColor", value.fillColor)
                .putInt("waveBorderColor", value.borderColor)
                .putInt("waveBorderWidth", value.borderWidthDp)
                .putInt("waveArrowColor", value.arrowColor).apply()
        }

    fun handles(side: Side) = (0 until HandleId.SLOT_COUNT)
        .map { HandleId(side, it) }
        .filter(::isPresent)

    private fun isPresent(id: HandleId): Boolean =
        id.slot == 0 || prefs.getBoolean(id.prefix + "present", false)

    private fun nextHandlePairSlot(): Int? = (1 until HandleId.SLOT_COUNT).firstOrNull { slot ->
        Side.entries.any { side -> !isPresent(HandleId(side, slot)) }
    }

    fun canAddHandlePair(): Boolean = nextHandlePairSlot() != null

    fun addHandlePair() {
        val slot = nextHandlePairSlot() ?: return
        val edit = prefs.edit()
        for (side in Side.entries) {
            val prefix = HandleId(side, slot).prefix
            edit.putBoolean(prefix + "present", true)
                .putBoolean(prefix + "enabled", true)
        }
        edit.apply()
    }

    private fun quantizeHold(value: Int) = (value.coerceIn(200, 800) + 5) / 10 * 10

    fun enabled(id: HandleId, useLandscape: Boolean = landscapeProfile): Boolean {
        val legacy = id.slot == 0
        val default = if (legacy) prefs.getBoolean(if (id.side == Side.LEFT) "left" else "right", id.side == Side.LEFT) else true
        return prefs.getBoolean(profileKey(id.prefix + "enabled", useLandscape), default)
    }
    fun setEnabled(id: HandleId, value: Boolean) {
        prefs.edit().putBoolean(profileKey(id.prefix + "enabled", landscapeProfile), value).apply()
    }
    fun longGesturesEnabled(id: HandleId): Boolean = prefs.getBoolean(id.prefix + "longGesturesEnabled", true)
    fun setLongGesturesEnabled(id: HandleId, value: Boolean) {
        prefs.edit().putBoolean(id.prefix + "longGesturesEnabled", value).apply()
    }
    fun slideAction(id: HandleId): SlideAction {
        val value = prefs.getString(id.prefix + "slideAction", null)
        return SlideAction.entries.find { it.name == value && it != SlideAction.NONE } ?: SlideAction.BRIGHTNESS
    }
    fun setSlideAction(id: HandleId, action: SlideAction) {
        prefs.edit().putString(id.prefix + "slideAction", action.name).apply()
    }

    private fun migrateSlideAction() {
        if (prefs.getBoolean("slideAsLongAction", false)) return
        val edit = prefs.edit()
        for (side in Side.entries) for (slot in 0 until HandleId.SLOT_COUNT) {
            val id = HandleId(side, slot)
            val previous = prefs.getString(id.prefix + "slideAction", null)
            if (previous == SlideAction.BRIGHTNESS.name || previous == SlideAction.MEDIA_VOLUME.name) {
                edit.putString(id.prefix + actionKey(Gesture(side, Direction.STRAIGHT, true)), Action.SLIDE.name)
            }
        }
        edit.putBoolean("slideAsLongAction", true).apply()
    }
    fun height(id: HandleId, useLandscape: Boolean = landscapeProfile) = prefs.getInt(profileKey(pairKey(id.slot, "height"), useLandscape), 140)
        .coerceIn(MIN_HANDLE_HEIGHT_DP, MAX_HANDLE_HEIGHT_DP)
    fun position(id: HandleId, useLandscape: Boolean = landscapeProfile) = prefs.getInt(profileKey(pairKey(id.slot, "position"), useLandscape), defaultPosition(id.slot)).coerceIn(0, 100)
    fun setHeight(id: HandleId, value: Int) {
        prefs.edit().putInt(profileKey(pairKey(id.slot, "height"), landscapeProfile), value).apply()
    }
    fun setPosition(id: HandleId, value: Int) {
        prefs.edit().putInt(profileKey(pairKey(id.slot, "position"), landscapeProfile), value).apply()
    }

    private fun pairKey(slot: Int, key: String) = "handle_pair_${slot}_$key"
    private fun defaultPosition(slot: Int) = listOf(50, 15, 85)[slot]

    fun isHandleGeometryKey(key: String?) = key == "sharedHandleWidth" || key?.removePrefix("land_")?.startsWith("handle_pair_") == true

    private fun migrateFullHeight() {
        val edit = prefs.edit()
        for (slot in 0 until HandleId.SLOT_COUNT) {
            val key = pairKey(slot, "fullHeight")
            if (!prefs.contains(key)) continue
            if (prefs.getBoolean(key, false)) edit.putInt(pairKey(slot, "height"), MAX_HANDLE_HEIGHT_DP)
            edit.remove(key)
        }
        edit.apply()
    }

    private fun migrateHandleGeometry() {
        if (prefs.contains("sharedHandleWidth")) return
        val existing = Side.entries.flatMap(::handles)
            .sortedWith(compareByDescending<HandleId>(::enabled).thenBy { it.slot })
        fun configured(ids: List<HandleId>, key: String) =
            ids.firstOrNull { prefs.contains(it.prefix + key) }?.let { it.prefix + key } ?: key

        val edit = prefs.edit().putInt("sharedHandleWidth", prefs.getInt(configured(existing, "width"), 16))
        for (slot in 0 until HandleId.SLOT_COUNT) {
            val pair = existing.filter { it.slot == slot }
            val heightKey = configured(pair, "height")
            val positionKey = configured(pair, "position")
            edit.putInt(pairKey(slot, "height"), if (slot == 0 || heightKey != "height") prefs.getInt(heightKey, 140) else 140)
            val position = defaultPosition(slot)
            edit.putInt(pairKey(slot, "position"), if (slot == 0 || positionKey != "position") prefs.getInt(positionKey, position) else position)
            edit.putBoolean(pairKey(slot, "fullHeight"), prefs.getBoolean(configured(pair, "fullHeight"), false))
        }
        edit.apply()
    }

    private fun actionKey(g: Gesture) = "${g.side}_${g.direction}_${g.long}"
    fun action(id: HandleId, g: Gesture): Action {
        val default = if (g.long) {
            if (id.slot > 0 && g.direction == Direction.DOWN) Action.QUICK_TOOLS else Action.NONE
        } else when(g.direction) {
            Direction.STRAIGHT -> Action.BACK; Direction.UP -> Action.HOME; Direction.DOWN -> Action.RECENTS
        }
        val key = actionKey(g)
        val legacy = if (id.slot == 0) prefs.getString(key, default.name) else default.name
        val value = prefs.getString(id.prefix + key, legacy)
        if (value == "ROTATE_LEFT") return Action.NONE
        val action = Action.entries.find { it.name == value } ?: default
        return if (action == Action.SLIDE && (!g.long || g.direction != Direction.STRAIGHT)) default else action
    }
    fun setAction(id: HandleId, g: Gesture, action: Action) {
        prefs.edit().putString(id.prefix + actionKey(g), action.name).apply()
    }
}
