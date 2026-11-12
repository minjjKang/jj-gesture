package io.github.minjj.oho

import android.content.Context
import android.content.SharedPreferences
import io.github.minjj.oho.gesture.Direction
import io.github.minjj.oho.gesture.Gesture
import io.github.minjj.oho.gesture.Side
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.Reader

/** Versioned, validated settings only: permissions and service state stay on the device. */
internal class SettingsBackup(context: Context) {
    private val settings = GestureSettings(context)
    private val quickTools = QuickToolsSettings(context)

    internal data class Snapshot(val gestures: Map<String, Any>, val quickTools: QuickToolsConfig)

    fun encode(): String {
        val gestures = linkedMapOf<String, Any>(
            "sharedHandleWidth" to settings.handleWidth,
            "fitKeyboard" to settings.fitKeyboard,
            "extendedEdgeMode" to settings.extendedEdgeMode,
            "suppressSystemBack" to settings.suppressSystemBack,
            "distance" to settings.distance,
            "longDistance" to settings.longDistance,
            "hold" to settings.hold,
            "slideHold" to settings.slideHold,
            "instantLongGesture" to settings.instantLongGesture,
            "haptics" to settings.haptics,
            "fastVibration" to settings.fastVibration,
            "vibrationStrength" to settings.vibrationStrength,
            "showHandles" to settings.showHandles,
            "showActionLabel" to settings.showActionLabel,
            "waveFillColor" to settings.waveStyle.fillColor,
            "waveBorderColor" to settings.waveStyle.borderColor,
            "waveBorderWidth" to settings.waveStyle.borderWidthDp,
            "waveArrowColor" to settings.waveStyle.arrowColor,
        )
        for (slot in 0 until HandleId.SLOT_COUNT) {
            val id = HandleId(Side.LEFT, slot)
            gestures["handle_pair_${slot}_height"] = settings.height(id)
            gestures["handle_pair_${slot}_position"] = settings.position(id)
        }
        for (side in Side.entries) {
            val zones = settings.angles(side)
            val prefix = "angles_${side.name}_"
            gestures[prefix + "upOuter"] = zones.upOuter
            gestures[prefix + "upInner"] = zones.upInner
            gestures[prefix + "downInner"] = zones.downInner
            gestures[prefix + "downOuter"] = zones.downOuter
            for (slot in 0 until HandleId.SLOT_COUNT) {
                val id = HandleId(side, slot)
                gestures[id.prefix + "present"] = id in settings.handles(side)
                gestures[id.prefix + "enabled"] = settings.enabled(id)
                gestures[id.prefix + "longGesturesEnabled"] = settings.longGesturesEnabled(id)
                gestures[id.prefix + "slideAction"] = settings.slideAction(id).name
                for (direction in Direction.entries) for (long in listOf(false, true)) {
                    val gesture = Gesture(side, direction, long)
                    gestures[id.prefix + "${side}_${direction}_$long"] = settings.action(id, gesture).name
                }
            }
        }
        val config = quickTools.read()
        return JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("gestures", JSONObject(gestures))
            .put("quickTools", JSONObject()
                .put("tools", JSONArray(config.tools.map { it.name }))
                .put("brightness", config.brightness).put("volume", config.volume)
                .put("widthDp", config.widthDp))
            .toString(2) + "\n"
    }

    /** No preferences are touched until the entire document has passed validation. */
    fun decode(text: String): Snapshot = try {
        require(text.length <= MAX_CHARACTERS)
        val tokener = JSONTokener(text.removePrefix("\uFEFF"))
        val root = tokener.nextValue() as? JSONObject ?: invalid()
        require(tokener.nextClean() == '\u0000')
        require(root.get("format") == FORMAT)
        require(root.get("version") is Int && root.getInt("version") == VERSION)
        val json = root.getJSONObject("gestures")
        // Backups written before fast vibration was added keep the original timing.
        if (!json.has("fastVibration")) json.put("fastVibration", false)
        // Slides used the shared long-gesture hold time in older backups.
        if (!json.has("slideHold")) json.put("slideHold", json.get("hold"))
        require(json.keys().asSequence().toSet() == gestureRules.keys)
        val values = gestureRules.mapValues { (key, rule) ->
            json.get(key).also { require(rule(it)) { key } }
        }
        for (side in Side.entries) {
            val prefix = "angles_${side.name}_"
            require((values.getValue(prefix + "upInner") as Int) <=
                (values.getValue(prefix + "upOuter") as Int) - 5)
            require((values.getValue(prefix + "downInner") as Int) <=
                (values.getValue(prefix + "downOuter") as Int) - 5)
            require(values[HandleId(side, 0).prefix + "present"] == true)
        }
        val tools = root.getJSONObject("quickTools")
        val ids = tools.getJSONArray("tools")
        require(ids.length() <= QuickTool.entries.size)
        val selected = (0 until ids.length()).map { index ->
            val name = ids.get(index)
            QuickTool.entries.find { it.name == name } ?: invalid()
        }
        require(selected.distinct().size == selected.size)
        val brightness = tools.get("brightness") as? Boolean ?: invalid()
        val volume = tools.get("volume") as? Boolean ?: invalid()
        val width = tools.get("widthDp") as? Int ?: invalid()
        require(width in QuickToolsConfig.MIN_WIDTH_DP..QuickToolsConfig.MAX_WIDTH_DP)
        Snapshot(values, QuickToolsConfig(selected, brightness, volume, width))
    } catch (error: Exception) {
        throw IllegalArgumentException("Invalid settings backup", error)
    }

    fun restore(snapshot: Snapshot) {
        val gestureBefore = settings.prefs.all
        val toolsBefore = quickTools.prefs.all
        val tools = snapshot.quickTools
        try {
            check(replace(quickTools.prefs, mapOf("layout" to tools.encode(), "width_dp" to tools.widthDp)))
            // Mark canonical values as migrated so constructors never reinterpret restored actions.
            check(replace(settings.prefs, snapshot.gestures + ("slideAsLongAction" to true)))
        } catch (error: Exception) {
            replace(quickTools.prefs, toolsBefore)
            replace(settings.prefs, gestureBefore)
            throw error
        }
    }

    private fun replace(prefs: SharedPreferences, values: Map<String, *>): Boolean {
        val edit = prefs.edit().clear()
        for ((key, value) in values) when (value) {
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is String -> edit.putString(key, value)
            is Long -> edit.putLong(key, value)
            is Float -> edit.putFloat(key, value)
            is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        return edit.commit()
    }

    companion object {
        private const val FORMAT = "io.github.minjj.oho.settings"
        private const val VERSION = 1
        private const val MAX_CHARACTERS = 256 * 1024

        fun read(reader: Reader): String {
            val result = StringBuilder()
            val buffer = CharArray(4096)
            while (true) {
                val count = reader.read(buffer)
                if (count == -1) return result.toString()
                require(result.length + count <= MAX_CHARACTERS) { "Backup is too large" }
                result.append(buffer, 0, count)
            }
        }

        private fun invalid(): Nothing = throw IllegalArgumentException("Invalid settings backup")

        private val gestureRules: Map<String, (Any) -> Boolean> = buildMap {
            fun boolean(key: String) { put(key) { it is Boolean } }
            fun integer(key: String, range: IntRange) { put(key) { it is Int && it in range } }
            integer("sharedHandleWidth", 8..32)
            listOf("fitKeyboard", "extendedEdgeMode", "suppressSystemBack", "instantLongGesture",
                "haptics", "fastVibration", "showHandles", "showActionLabel").forEach(::boolean)
            integer("distance", 24..96)
            integer("longDistance", 70..192)
            put("hold") { it is Int && it in 200..800 && it % 10 == 0 }
            put("slideHold") { it is Int && it in 200..800 && it % 10 == 0 }
            integer("vibrationStrength", 0..100)
            listOf("waveFillColor", "waveBorderColor", "waveArrowColor").forEach {
                integer(it, Int.MIN_VALUE..Int.MAX_VALUE)
            }
            integer("waveBorderWidth", 0..4)
            for (slot in 0 until HandleId.SLOT_COUNT) {
                integer("handle_pair_${slot}_height", GestureSettings.MIN_HANDLE_HEIGHT_DP..GestureSettings.MAX_HANDLE_HEIGHT_DP)
                integer("handle_pair_${slot}_position", 0..100)
            }
            for (side in Side.entries) {
                val prefix = "angles_${side.name}_"
                listOf("upOuter", "downOuter").forEach { integer(prefix + it, 10..90) }
                listOf("upInner", "downInner").forEach { integer(prefix + it, 5..85) }
                for (slot in 0 until HandleId.SLOT_COUNT) {
                    val id = HandleId(side, slot)
                    listOf("present", "enabled", "longGesturesEnabled").forEach { boolean(id.prefix + it) }
                    put(id.prefix + "slideAction") { value ->
                        SlideAction.entries.any { it != SlideAction.NONE && it.name == value }
                    }
                    for (direction in Direction.entries) for (long in listOf(false, true)) {
                        put(id.prefix + "${side}_${direction}_$long") { value ->
                            Action.entries.any { it.name == value } &&
                                (value != Action.SLIDE.name || long && direction == Direction.STRAIGHT)
                        }
                    }
                }
            }
        }
    }
}
