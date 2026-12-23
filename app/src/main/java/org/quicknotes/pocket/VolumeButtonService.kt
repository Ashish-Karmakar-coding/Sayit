package org.quicknotes.pocket

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User-enabled hardware control. On-demand screenshots only. No node access, accessibility event subscriptions or key log. */
class VolumeButtonService : AccessibilityService() {
    private val chord = VolumeChord()
    private var consumed = KeyEvent.KEYCODE_UNKNOWN

    override fun onServiceConnected() {
        super.onServiceConnected()
        current = this
        connected.value = true
    }

    public override fun onKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN) return false

        // Keep the key stream balanced. A normal first key and its release go to Android.
        // Only swallow repeats and the release of a second key whose down we consumed.
        if (key == consumed) {
            if (event.action == KeyEvent.ACTION_UP) {
                consumed = KeyEvent.KEYCODE_UNKNOWN
                return true
            }
            if (event.repeatCount > 0) return true
            consumed = KeyEvent.KEYCODE_UNKNOWN
        }
        if (consumed != KeyEvent.KEYCODE_UNKNOWN) return false
        if (!chord.press(key, event.action, event.eventTime, event.repeatCount)) return false
        startActivity(captureIntent())
        consumed = key
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        chord.reset()
        consumed = KeyEvent.KEYCODE_UNKNOWN
    }

    override fun onUnbind(intent: Intent): Boolean {
        if (current === this) {
            current = null
            connected.value = false
        }
        onInterrupt()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (current === this) {
            current = null
            connected.value = false
        }
        super.onDestroy()
    }

    companion object {
        internal var current: VolumeButtonService? = null
            private set
        private val connected = MutableStateFlow(false)
        val active = connected.asStateFlow()
    }
}
