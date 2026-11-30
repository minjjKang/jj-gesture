package io.github.minjj.oho

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ShizukuDirectControlTest {
    private class WifiTwoArgService(private val result: Boolean = true) {
        val calls = mutableListOf<String>()

        @Suppress("unused")
        fun setWifiEnabled(packageName: String, enabled: Boolean): Boolean {
            calls += "$packageName:$enabled"
            return result
        }
    }

    private class WifiOneArgService(private val result: Boolean = true) {
        val calls = mutableListOf<Boolean>()

        @Suppress("unused")
        fun setWifiEnabled(enabled: Boolean): Boolean {
            calls += enabled
            return result
        }
    }

    @Test fun resolvesTwoArgWifiEnabledAndPassesShellPackage() {
        val service = WifiTwoArgService(result = true)
        val invoker = ShizukuDirectControl.resolveWifiEnabledInvoker(WifiTwoArgService::class.java)
        assertNotNull(invoker)
        assertEquals(true, invoker!!.invoke(service, false))
        assertEquals(listOf("com.android.shell:false"), service.calls)
    }

    @Test fun resolvesOneArgWifiEnabledFallback() {
        val service = WifiOneArgService(result = true)
        val invoker = ShizukuDirectControl.resolveWifiEnabledInvoker(WifiOneArgService::class.java)
        assertNotNull(invoker)
        assertEquals(true, invoker!!.invoke(service, true))
        assertEquals(listOf(true), service.calls)
    }

    @Test fun rejectsInvalidSoundModeAndDisallowedKeyCodes() {
        assertNull(ShizukuDirectControl.setSoundMode(-1))
        assertNull(ShizukuDirectControl.setSoundMode(99))
        assertNull(ShizukuDirectControl.injectKey(KeyEvent.KEYCODE_HOME, syncInputWindows = false))
    }
}
