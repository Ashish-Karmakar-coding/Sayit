package org.quicknotes.pocket

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.view.KeyEvent
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VolumeButtonServiceTest {
    private val controller = Robolectric.buildService(VolumeButtonService::class.java).create()
    private val service = controller.get()
    private val app get() = shadowOf(service.application)
    private val up = KeyEvent.KEYCODE_VOLUME_UP
    private val down = KeyEvent.KEYCODE_VOLUME_DOWN

    private fun key(code: Int, time: Long, action: Int = KeyEvent.ACTION_DOWN, repeats: Int = 0) =
        service.onKeyEvent(KeyEvent(time, time, action, code, repeats))

    @After fun destroy() { controller.destroy() }

    @Test fun startsCaptureInEitherOrderWithoutOpeningMainActivity() {
        for ((first, second) in listOf(up to down, down to up)) {
            assertFalse(key(first, 100))
            assertTrue(key(second, 185))
            val launched = app.nextStartedActivity
            assertEquals(ComponentName(service, CaptureActivity::class.java), launched.component)
            assertTrue(launched.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertFalse(key(first, 190, repeats = 1))
            assertTrue(key(second, 200, repeats = 1))
            assertTrue(key(second, 250, KeyEvent.ACTION_UP))
            assertFalse(key(first, 260, KeyEvent.ACTION_UP))
            assertNull(app.peekNextStartedActivity())
        }
    }

    @Test fun unrelatedKeysAndSeparatePressesPassThrough() {
        assertFalse(key(KeyEvent.KEYCODE_A, 1))
        assertFalse(key(KeyEvent.KEYCODE_POWER, 50))
        assertFalse(key(up, 100))
        assertFalse(key(up, 120, KeyEvent.ACTION_UP))
        assertFalse(key(down, 140))
        assertFalse(key(down, 200, repeats = 1))
        assertFalse(key(up, 900))
        service.onInterrupt()
        assertFalse(key(down, 920))
        assertNull(app.peekNextStartedActivity())
    }

    @Test fun systemBoundOnlyWithoutNodeAccessOrGestureInjection() {
        val pm = service.packageManager
        val intent = Intent(AccessibilityService.SERVICE_INTERFACE).setPackage(service.packageName)
        val info = pm.queryIntentServices(intent, PackageManager.GET_META_DATA).single().serviceInfo
        assertEquals(Manifest.permission.BIND_ACCESSIBILITY_SERVICE, info.permission)
        assertEquals(VolumeButtonService::class.java.name, info.name)
        val ns = "http://schemas.android.com/apk/res/android"
        info.loadXmlMetaData(pm, AccessibilityService.SERVICE_META_DATA)!!.use { xml ->
            while (xml.eventType != XmlPullParser.START_TAG && xml.eventType != XmlPullParser.END_DOCUMENT) {
                xml.next()
            }
            assertEquals("accessibility-service", xml.name)
            assertTrue(xml.getAttributeBooleanValue(ns, "canRequestFilterKeyEvents", false))
            assertTrue(xml.getAttributeBooleanValue(ns, "canTakeScreenshot", false))
            assertFalse(xml.getAttributeBooleanValue(ns, "canRetrieveWindowContent", true))
            assertFalse(xml.getAttributeBooleanValue(ns, "canPerformGestures", true))
            assertNull(xml.getAttributeValue(ns, "accessibilityEventTypes"))
        }
    }
}
