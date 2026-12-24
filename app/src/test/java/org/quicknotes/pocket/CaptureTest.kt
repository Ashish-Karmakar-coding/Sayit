package org.quicknotes.pocket

import android.Manifest
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.edit
import androidx.core.view.drawToBitmap
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class ScriptedApp : QuickNotes() {
    var signal: ((SpeechStage) -> Unit)? = null
    var shots = 0
    internal var failure: ScreenFailure? = null
    override suspend fun screenshot(activity: CaptureActivity): ByteArray {
        assertEquals(0f, activity.findViewById<android.view.View>(android.R.id.content).alpha, 0f)
        assertEquals(0, activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        shots++
        failure?.let { throw it }
        return byteArrayOf(9, 8, 7)
    }
    val phrases = Channel<String>(Channel.UNLIMITED)
    override val speech = object : SpeechInput {
        override suspend fun prepare() = Unit
        override suspend fun listen(finish: AtomicBoolean, dictation: Boolean, update: (SpeechStage) -> Unit): String {
            signal = update
            update(SpeechStage.READY)
            return phrases.receive()
        }
    }
    override fun onCreate() {
        super.onCreate()
        shadowOf(this).grantPermissions(Manifest.permission.RECORD_AUDIO)
        preferences.edit { putBoolean("spoken", false) }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = ScriptedApp::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptureTest {
    @get:Rule val ui = createAndroidComposeRule<CaptureActivity>()
    private val app get() = ui.activity.application as ScriptedApp
    private fun say(text: String) = ui.runOnIdle { app.phrases.trySend(text) }

    private fun awaitPrompt(text: String) {
        ui.waitUntil(5000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(text).assertIsDisplayed()
    }

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun darkGlassPanel() {
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        val folder = File("build/reports/screens").apply { mkdirs() }
        val bitmap = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        File(folder, "listening-dark.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(0, android.graphics.Color.alpha(bitmap.getPixel(0, 0)))
        val glassAlpha = android.graphics.Color.alpha(bitmap.getPixel(bitmap.width / 3, bitmap.height / 8))
        assertTrue("Expected translucent glass, alpha=$glassAlpha", glassAlpha in 120..185)
        assertEquals(0f, ui.activity.window.attributes.dimAmount, 0f)
    }

    @Test fun noListeningCopy() {
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        ui.onNodeWithContentDescription("Cancel").assertIsDisplayed()
        ui.onNode(hasText("", substring = true)).assertDoesNotExist()
        ui.onNodeWithContentDescription("I’m listening").assertExists()
        say("add a note")
        awaitPrompt("What should I write down?")
        val application = app
        ui.runOnIdle { checkNotNull(application.signal).invoke(SpeechStage.HEARING) }
        ui.onNodeWithText("What should I write down?").assertDoesNotExist()
        ui.onNode(hasText("", substring = true)).assertDoesNotExist()
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
    }

    @Test fun twoStepNote() {
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        val folder = File("build/reports/screens").apply { mkdirs() }
        val bitmap = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        File(folder, "listening.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val attributes = ui.activity.window.attributes
        assertEquals(0, attributes.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        assertEquals(0f, attributes.dimAmount, 0f)
        assertEquals(0, attributes.flags and android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        assertEquals(android.view.WindowManager.LayoutParams.WRAP_CONTENT, attributes.height)
        assertTrue(attributes.width < ui.activity.resources.displayMetrics.widthPixels)
        assertEquals(0, android.graphics.Color.alpha(bitmap.getPixel(0, 0)))
        val glassAlpha = android.graphics.Color.alpha(bitmap.getPixel(bitmap.width / 3, bitmap.height / 8))
        assertTrue("Expected translucent glass, alpha=$glassAlpha", glassAlpha in 120..185)
        say("Add a note.")
        awaitPrompt("What should I write down?")
        assertTrue(app.notebook.entries.value.isEmpty())
        say("the meeting starts at eight")
        ui.waitUntil(5000) { app.notebook.entries.value.isNotEmpty() }
        val entry = app.notebook.entries.value.single()
        assertEquals(Kind.NOTE, entry.kind)
        assertEquals("The meeting starts at eight", entry.text)
    }

    @Test fun screenshotRequiresOptInAndCaption() {
        val application = app
        say("take a screenshot")
        awaitPrompt("Allow & capture")
        assertEquals(0, application.shots)
        ui.onNodeWithText("Allow & capture").performClick()
        ui.runOnIdle { shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250)) }
        awaitPrompt("What should I write down?")
        assertEquals(1, application.shots)
        assertTrue(application.notebook.entries.value.isEmpty())
        say("read this tomorrow")
        ui.waitUntil(5000) { app.notebook.entries.value.isNotEmpty() }
        val note = application.notebook.entries.value.single()
        assertTrue(note.hasImage)
        assertEquals("Read this tomorrow", note.text)
    }

    @Test fun protectedScreenRestoresPanelWithoutSaving() {
        val application = app
        application.failure = screenError(android.accessibilityservice.AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW)
        application.preferences.edit { putBoolean("screenshots", true) }
        say("take a screenshot of this and add to my notes")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            application.shots == 1
        }
        awaitPrompt("Protected screen")
        assertTrue(application.notebook.entries.value.isEmpty())
        val activity = ui.activity
        val content = activity.findViewById<android.view.View>(android.R.id.content)
        assertEquals(1f, content.alpha, 0f)
        assertTrue(activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test fun cancelScreenshotBeforeSaving() {
        val application = app
        application.preferences.edit { putBoolean("screenshots", true) }
        say("take a screenshot")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            application.shots == 1
        }
        awaitPrompt("What should I write down?")
        ui.onNodeWithContentDescription("Cancel").performClick()
        ui.waitForIdle()
        assertTrue(application.notebook.entries.value.isEmpty())
    }

    @Test fun twoStepTask() {
        say("Add a task.")
        awaitPrompt("What should I add?")
        say("buy groceries tomorrow")
        ui.waitUntil(5000) { app.notebook.entries.value.isNotEmpty() }
        assertEquals(Kind.TASK, app.notebook.entries.value.single().kind)
        assertEquals("Buy groceries tomorrow", app.notebook.entries.value.single().text)
    }

    @Test fun cancelDoesNotSave() {
        say("add a task")
        awaitPrompt("What should I add?")
        val book = app.notebook
        say("cancel")
        ui.waitForIdle()
        assertTrue(book.entries.value.isEmpty())
    }
    @Test fun missedDictationRetainsTheTaskPrompt() {
        say("Add a task.")
        say("")
        awaitPrompt("What should I add?")
        assertTrue(app.notebook.entries.value.isEmpty())
        say("Call my brother.")
        ui.waitUntil(5000) { app.notebook.entries.value.size == 1 }
        assertEquals(Kind.TASK, app.notebook.entries.value.single().kind)
    }
}
