package io.github.minjj.oho

import android.content.Context
import io.github.minjj.oho.gesture.AngleZones
import io.github.minjj.oho.gesture.BottomGesture
import io.github.minjj.oho.gesture.Direction
import io.github.minjj.oho.gesture.Gesture
import io.github.minjj.oho.gesture.Side
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.StringReader

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SettingsBackupTest {
    private lateinit var context: Context
    private lateinit var settings: GestureSettings
    private lateinit var quickTools: QuickToolsSettings
    private lateinit var backup: SettingsBackup

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        listOf("gesture", "quick_tools", "gesture_usage").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        settings = GestureSettings(context)
        quickTools = QuickToolsSettings(context)
        backup = SettingsBackup(context)
    }

    @Test fun restoresAllSettingsAndReplacesChangesMadeAfterBackup() {
        settings.addHandlePair()
        settings.addHandlePair()
        val id = HandleId(Side.RIGHT, 2)
        settings.setEnabled(id, false)
        settings.setHeight(id, 888)
        settings.setPosition(id, 23)
        settings.setLongGesturesEnabled(id, false)
        settings.setAction(id, Gesture(Side.RIGHT, Direction.UP, false), Action.SCREENSHOT)
        settings.setAction(id, Gesture(Side.RIGHT, Direction.STRAIGHT, true), Action.SLIDE)
        settings.setSlideAction(id, SlideAction.MEDIA_VOLUME)
        settings.setAngles(mapOf(Side.RIGHT to AngleZones(80, 35, 25, 65)))
        settings.waveStyle = WaveStyle(0x80123456.toInt(), -1, 4, 0)
        settings.distance = 72
        settings.longDistance = 180
        settings.hold = 770
        settings.slideHold = 220
        settings.vibrationStrength = 0
        settings.showHandles = false
        settings.showActionLabel = true
        settings.fitKeyboard = false
        settings.extendedEdgeMode = true
        settings.suppressSystemBack = true
        settings.instantLongGesture = true
        settings.haptics = false
        settings.fastVibration = true
        settings.handleWidth = 31
        settings.bottomEnabled = true
        settings.bottomWidthPercent = 52
        settings.bottomHeightDp = 17
        settings.setBottomAction(BottomGesture.LEFT, Action.BACK)
        val tools = QuickToolsConfig(listOf(QuickTool.HOTSPOT, QuickTool.BACK), true, false, 350)
        quickTools.save(tools)
        val saved = backup.decode(backup.encode())
        settings.prefs.edit().clear().putString("obsolete", "removed on restore").commit()
        quickTools.save(QuickToolsConfig())

        backup.restore(saved)

        // Reopening settings must not rerun the legacy slide migration.
        val reopened = SettingsBackup(context)
        assertEquals(saved, reopened.decode(reopened.encode()))
        assertEquals(tools, quickTools.read())
        assertFalse(settings.prefs.contains("obsolete"))
        assertEquals(Action.SLIDE, settings.action(id, Gesture(Side.RIGHT, Direction.STRAIGHT, true)))
        assertEquals(220, settings.slideHold)
        assertEquals(770, settings.hold)
    }

    @Test fun restoresDefaultSnapshotOverAdditionalHandlesAndCustomTools() {
        val defaults = backup.decode(backup.encode())
        settings.addHandlePair()
        settings.setPosition(HandleId(Side.LEFT, 0), 0)
        quickTools.save(QuickToolsConfig(emptyList(), false, false, 224))

        backup.restore(defaults)

        assertEquals(defaults, backup.decode(backup.encode()))
        assertEquals(1, settings.handles(Side.LEFT).size)
        assertEquals(1, settings.handles(Side.RIGHT).size)
    }

    @Test @Config(qualifiers = "land") fun landscapeAndAppBindingsSurviveBackupWithoutChangingPortrait() {
        val id = HandleId(Side.LEFT, 0)
        val gesture = Gesture(Side.LEFT, Direction.UP, false)
        settings.setPosition(id, 40)
        settings.separateLandscape = true
        assertEquals(40, settings.position(id))
        settings.setPosition(id, 75)
        settings.setEnabled(id, false)
        settings.pauseOnKeyboard = true
        settings.confirmInLandscape = true
        settings.excludedPackages = setOf("com.example.auth")
        val target = "com.example.player/.Main"
        settings.setAppTarget(id, gesture, target)
        quickTools.save(QuickToolsConfig(tools = listOf(QuickTool.MEDIA_NEXT), favorites = listOf(target)))
        val saved = backup.decode(backup.encode())
        settings.prefs.edit().clear().commit()
        quickTools.save(QuickToolsConfig())
        backup.restore(saved)
        assertTrue(settings.pauseOnKeyboard && settings.confirmInLandscape)
        assertEquals(setOf("com.example.auth"), settings.excludedPackages)
        assertEquals(75, settings.position(id))
        assertFalse(settings.enabled(id))
        assertEquals(40, settings.position(id, false))
        assertTrue(settings.enabled(id, false))
        assertEquals(target, settings.appTarget(id, gesture))
        assertEquals(Action.LAUNCH_APP, settings.action(id, gesture))
        assertEquals(listOf(target), quickTools.read().favorites)
        settings.separateLandscape = false
        settings.separateLandscape = true
        assertEquals(75, settings.position(id))
    }

    @Test fun restoresOlderBackupWithFastVibrationDisabled() {
        val oldBackup = JSONObject(backup.encode()).also {
            it.getJSONObject("gestures").remove("fastVibration")
        }.toString()
        settings.fastVibration = true

        backup.restore(backup.decode(oldBackup))

        assertFalse(settings.fastVibration)
    }

    @Test fun legacyBackupResetsBottomHandleToDisabledAndKeepsItsDefaultMappings() {
        val old = JSONObject(backup.encode())
        val values = old.getJSONObject("gestures")
        values.keys().asSequence().filter { it.startsWith("bottom") }.toList().forEach(values::remove)
        settings.bottomEnabled = true
        settings.setBottomAction(BottomGesture.UP, Action.NONE)
        backup.restore(backup.decode(old.toString()))
        assertFalse(settings.bottomEnabled)
        assertEquals(Action.HOME, settings.bottomAction(BottomGesture.UP))
    }

    @Test fun restoresOlderBackupWithItsOriginalSlideRecognitionTime() {
        settings.hold = 670
        val oldBackup = JSONObject(backup.encode()).also {
            it.getJSONObject("gestures").remove("slideHold")
        }.toString()
        settings.slideHold = 200

        backup.restore(backup.decode(oldBackup))

        assertEquals(670, settings.slideHold)
        settings.hold = 300
        assertEquals(670, GestureSettings(context).slideHold)
    }

    @Test fun migratesExistingSlideRecognitionTimeOnceAndKeepsSettingsIndependent() {
        settings.prefs.edit().remove("slideHold").putInt("hold", 640).commit()
        val migrated = GestureSettings(context)
        assertEquals(640, migrated.slideHold)
        migrated.hold = 200
        assertEquals(640, GestureSettings(context).slideHold)
        migrated.slideHold = 800
        assertEquals(200, migrated.hold)
        assertEquals(800, GestureSettings(context).slideHold)
    }

    @Test fun rejectsInvalidFilesBeforeChangingAnyPreferences() {
        val original = backup.encode()
        fun modified(edit: (JSONObject) -> Unit) = JSONObject(original).also(edit).toString()
        val invalidFiles = listOf(
            "not JSON", "[]", "{}", original + "garbage",
            modified { it.put("format", "another.app") },
            modified { it.put("version", 2) },
            modified { it.put("version", "1") },
            modified { it.remove("quickTools") },
            modified { it.getJSONObject("gestures").remove("distance") },
            modified { it.getJSONObject("gestures").remove("bottom_UP") },
            modified { it.getJSONObject("gestures").put("bottom_UP", "SLIDE") },
            modified { it.getJSONObject("gestures").put("distance", "48") },
            modified { it.getJSONObject("gestures").put("distance", 48.5) },
            modified { it.getJSONObject("gestures").put("distance", 2147483648L) },
            modified { it.getJSONObject("gestures").put("distance", 0) },
            modified { it.getJSONObject("gestures").put("fitKeyboard", "false") },
            modified { it.getJSONObject("gestures").put("fastVibration", "true") },
            modified { it.getJSONObject("gestures").put("hold", 305) },
            modified { it.getJSONObject("gestures").put("slideHold", 305) },
            modified { it.getJSONObject("gestures").put("slideHold", 190) },
            modified { it.getJSONObject("gestures").put("slideHold", 810) },
            modified { it.getJSONObject("gestures").put("slideHold", "300") },
            modified { it.getJSONObject("gestures").put("angles_LEFT_upInner", 80) },
            modified { it.getJSONObject("gestures").put("handle_LEFT_0_present", false) },
            modified { it.getJSONObject("gestures").put("handle_LEFT_0_LEFT_UP_false", "SLIDE") },
            modified { it.getJSONObject("gestures").put("handle_LEFT_0_slideAction", "NONE") },
            modified { it.getJSONObject("gestures").put("unknown", true) },
            modified { it.getJSONObject("quickTools").getJSONArray("tools").put("UNKNOWN") },
            modified { it.getJSONObject("quickTools").getJSONArray("tools").put("BACK") },
            modified { it.getJSONObject("quickTools").put("widthDp", 1000) },
        )
        for (invalid in invalidFiles) {
            assertThrows(IllegalArgumentException::class.java) { backup.restore(backup.decode(invalid)) }
            assertEquals(backup.decode(original), backup.decode(backup.encode()))
        }
    }

    @Test fun doesNotExportOrRestoreServiceRequestAndPermissionBookkeeping() {
        val usage = context.getSharedPreferences("gesture_usage", Context.MODE_PRIVATE)
        usage.edit().putBoolean("requested", true).commit()
        context.getPreferencesForTest().edit().putBoolean("notification_permission_requested", true).commit()
        val snapshot = backup.decode(backup.encode())
        usage.edit().putBoolean("requested", false).commit()

        backup.restore(snapshot)

        assertFalse(usage.getBoolean("requested", true))
        assertTrue(context.getPreferencesForTest().getBoolean("notification_permission_requested", false))
        assertFalse(backup.encode().contains("requested"))
    }

    @Test fun acceptsUtf8BomAndRejectsOversizedInput() {
        val json = backup.encode()
        assertEquals(backup.decode(json), backup.decode("\uFEFF$json"))
        assertEquals(json, SettingsBackup.read(StringReader(json)))
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.read(StringReader(" ".repeat(256 * 1024 + 1)))
        }
    }

    private fun Context.getPreferencesForTest() = getSharedPreferences("MainActivity", Context.MODE_PRIVATE)
}
