package io.github.minjj.oho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class ShizukuWindowRotationTest {
    private class AllOverloadsService {
        val calls = mutableListOf<String>()
        fun freezeDisplayRotation(displayId: Int, rotation: Int, caller: String) {
            calls += "display3:$displayId:$rotation:$caller"
        }
        fun freezeDisplayRotation(displayId: Int, rotation: Int) {
            calls += "display2:$displayId:$rotation"
        }
        fun freezeRotation(rotation: Int, caller: String) {
            calls += "legacy2:$rotation:$caller"
        }
        fun freezeRotation(rotation: Int) {
            calls += "legacy1:$rotation"
        }
    }

    private class DisplayTwoArgService {
        val calls = mutableListOf<String>()
        fun freezeDisplayRotation(displayId: Int, rotation: Int) {
            calls += "display2:$displayId:$rotation"
        }
        fun freezeRotation(rotation: Int, caller: String) {
            calls += "legacy2:$rotation:$caller"
        }
    }

    private class LegacyTwoArgService {
        val calls = mutableListOf<String>()
        fun freezeRotation(rotation: Int, caller: String) {
            calls += "legacy2:$rotation:$caller"
        }
    }

    private class LegacyOneArgService {
        val calls = mutableListOf<String>()
        fun freezeRotation(rotation: Int) {
            calls += "legacy1:$rotation"
        }
    }

    @Test fun prefersThreeArgFreezeDisplayRotationOverOlderOverloads() {
        val service = AllOverloadsService()
        val invoker = ShizukuWindowRotation.resolveRotationInvoker(AllOverloadsService::class.java)
        assertNotNull(invoker)
        invoker!!.invoke(service, 2, 1)
        assertEquals(listOf("display3:2:1:JJ Gesture"), service.calls)
    }

    @Test fun fallsBackToTwoArgFreezeDisplayRotation() {
        val service = DisplayTwoArgService()
        val invoker = ShizukuWindowRotation.resolveRotationInvoker(DisplayTwoArgService::class.java)
        assertNotNull(invoker)
        invoker!!.invoke(service, 1, 3)
        assertEquals(listOf("display2:1:3"), service.calls)
    }

    @Test fun legacyTwoArgRejectsNonDefaultDisplayAndWorksForDefaultDisplay() {
        val service = LegacyTwoArgService()
        val invoker = ShizukuWindowRotation.resolveRotationInvoker(LegacyTwoArgService::class.java)
        assertNotNull(invoker)
        invoker!!.invoke(service, 0, 1)
        assertEquals(listOf("legacy2:1:JJ Gesture"), service.calls)

        val rejected = runCatching { invoker.invoke(service, 2, 1) }.isFailure
        assertTrue(rejected)
    }

    @Test fun legacyOneArgRejectsNonDefaultDisplayAndWorksForDefaultDisplay() {
        val service = LegacyOneArgService()
        val invoker = ShizukuWindowRotation.resolveRotationInvoker(LegacyOneArgService::class.java)
        assertNotNull(invoker)
        invoker!!.invoke(service, 0, 2)
        assertEquals(listOf("legacy1:2"), service.calls)

        val rejected = runCatching { invoker.invoke(service, 1, 2) }.isFailure
        assertTrue(rejected)
    }

    @Test fun returnsNullWhenNoFreezeMethodExists() {
        assertNull(ShizukuWindowRotation.resolveRotationInvoker(String::class.java))
    }

    @Test fun rotateDisplayRejectsInvalidArguments() {
        assertFalse(ShizukuWindowRotation.rotateDisplay(-1, 0))
        assertFalse(ShizukuWindowRotation.rotateDisplay(0, -1))
        assertFalse(ShizukuWindowRotation.rotateDisplay(0, 4))
    }

    @Test fun invocationFailurePropagatesToCallerForFallback() {
        class FailingService {
            fun freezeDisplayRotation(displayId: Int, rotation: Int, caller: String) {
                throw SecurityException("denied $displayId:$rotation:$caller")
            }
        }
        val invoker = ShizukuWindowRotation.resolveRotationInvoker(FailingService::class.java)!!
        val error = runCatching { invoker.invoke(FailingService(), 0, 1) }.exceptionOrNull()
        assertTrue(error is InvocationTargetException)
    }
}
