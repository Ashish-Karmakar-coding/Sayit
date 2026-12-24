package org.quicknotes.pocket

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR
import android.accessibilityservice.AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT
import android.accessibilityservice.AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS
import android.app.KeyguardManager
import android.accessibilityservice.AccessibilityServiceInfo
import android.util.Log
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Display
import androidx.core.graphics.scale
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

internal class ScreenFailure(val reason: String, val hint: String) : Exception(reason)

internal fun screenError(code: Int): ScreenFailure = when (code) {
    AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS ->
        ScreenFailure("Access denied", "Android denied screenshot access. Turn Quick Notes volume buttons off and on in Accessibility.")
    AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
        ScreenFailure("Too soon", "Wait a moment before requesting another screenshot.")
    AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY ->
        ScreenFailure("Display unavailable", "Try again on the phone’s main display.")
    AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ->
        ScreenFailure("Protected screen", "The app blocks screenshots. Try a different screen.")
    else -> ScreenFailure("Capture error $code", "Android couldn’t provide this frame. Try again on an unprotected screen.")
}

private fun conversionFailure(step: String) = ScreenFailure("Image error · $step",
    "Android returned a frame that couldn’t be converted to an image. Nothing saved.")

/** Only retry a platform error that returned no frame. Never retry a denial or a protected screen. */
internal suspend fun VolumeButtonService.captureScreen(activity: CaptureActivity): ByteArray {
    val keyguard = getSystemService(KeyguardManager::class.java)
    repeat(2) { attempt ->
        if (keyguard.isKeyguardLocked || !activity.hasWindowFocus() || activity.isFinishing)
            throw ScreenFailure("Screen changed", "Unlock and keep the voice agent in front while capturing.")
        if (!(application as QuickNotes).preferences.getBoolean("screenshots", false))
            throw ScreenFailure("Screenshots off", "Enable Voice screenshots in Quick Notes settings.")
        if (serviceInfo?.capabilities?.and(AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT) !=
            AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT)
            throw ScreenFailure("Service needs a restart", "Turn Quick Notes volume buttons off and on in Accessibility.")
        try {
            return withTimeoutOrNull(5000) { requestFrame(keyguard) }
                ?: throw ScreenFailure("Capture timed out", "Android didn’t return a screenshot. Try again.")
        } catch (e: FrameError) {
            if (attempt != 0 || (e.code != ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT &&
                    e.code != ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR)) throw screenError(e.code)
            delay(600)
        }
    }
    error("unreachable")
}

private class FrameError(val code: Int) : Exception()

private suspend fun VolumeButtonService.requestFrame(keyguard: KeyguardManager): ByteArray =
    suspendCancellableCoroutine { continuation ->
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onFailure(errorCode: Int) {
                Log.w("QuickNotesFrame", "Android error $errorCode")
                continuation.resumeWith(Result.failure(FrameError(errorCode)))
            }
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                var step = "buffer"
                try {
                    result.hardwareBuffer.use { buffer ->
                        if (!continuation.isActive) return
                        if (keyguard.isKeyguardLocked) throw ScreenFailure("Screen locked", "Unlock and try again.")
                        val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                            ?: throw conversionFailure(step)
                        try {
                            step = "copy"
                            val bitmap = hardware.copy(Bitmap.Config.ARGB_8888, false) ?: throw conversionFailure(step)
                            try {
                                step = "JPEG"
                                val bytes = encodeScreen(bitmap) ?: throw conversionFailure(step)
                                continuation.resume(bytes)
                            } finally { bitmap.recycle() }
                        } finally { hardware.recycle() }
                    }
                } catch (e: Exception) {
                    Log.w("QuickNotesFrame", "$step: " + e.javaClass.simpleName)
                    if (continuation.isActive) continuation.resumeWith(Result.failure(
                        e as? ScreenFailure ?: conversionFailure(step)))
                }
            }
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, Dispatchers.Default.asExecutor(), callback)
        } catch (_: SecurityException) {
            continuation.resumeWith(Result.failure(screenError(ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS)))
        }
    }

// Limit the JPEG to a single SQLite cursor window even on high-resolution displays.
internal fun encodeScreen(bitmap: Bitmap): ByteArray? {
    val factor = minOf(1f, 1920f / maxOf(bitmap.width, bitmap.height))
    val small = bitmap.scale((bitmap.width * factor).toInt().coerceAtLeast(1),
        (bitmap.height * factor).toInt().coerceAtLeast(1), true)
    try {
        val stream = ByteArrayOutputStream()
        for (quality in listOf(92, 78, 58, 38)) {
            stream.reset()
            if (small.compress(Bitmap.CompressFormat.JPEG, quality, stream) && stream.size() < 950000)
                return stream.toByteArray()
        }
        return null
    } finally { if (small !== bitmap) small.recycle() }
}

@Composable
fun Attachment(id: Long, part: Long) {
    val app = LocalContext.current.applicationContext as QuickNotes
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, id, part) {
        val data = app.notebook.attachment(id,part) ?: return@produceState
        value = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap() }
    }
    var expanded by remember { mutableStateOf(false) }
    val bitmap = image ?: return
    Row(Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable { expanded = true }.padding(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Image(bitmap, null, Modifier.size(46.dp, 62.dp))
        Text("View screenshot", Modifier.padding(horizontal = 12.dp))
    }
    Spacer(Modifier.height(12.dp))
    if (expanded) Dialog(onDismissRequest = { expanded = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Column {
            Image(bitmap, "Screenshot", Modifier.fillMaxWidth().weight(1f))
            Button({ expanded = false }, Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}
