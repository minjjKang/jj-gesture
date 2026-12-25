package io.github.minjj.oho

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 34])
class LauncherAppsTest {
    @Test fun resolvesOnlyAnInstalledLaunchableActivity() {
        val context: Context = RuntimeEnvironment.getApplication()
        val activity = ComponentName(context, MainActivity::class.java)
        val intent = requireNotNull(LauncherApps.intent(context, activity.flattenToShortString()))
        assertEquals(activity, intent.component)
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertTrue(intent.hasCategory(Intent.CATEGORY_LAUNCHER))
        assertNull(LauncherApps.intent(context, "example.uninstalled/.Main"))
        assertNull(LauncherApps.intent(context, ComponentName(context, OverlayService::class.java).flattenToString()))
    }
}
