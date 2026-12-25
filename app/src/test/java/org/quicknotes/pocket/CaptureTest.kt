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

    @Test fun onlyTheIslandPaintsTheWindow() {
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        ui.runOnIdle {
            val decor = ui.activity.window.decorView
            val background = decor.background as android.graphics.drawable.ColorDrawable
            assertEquals(android.graphics.Color.TRANSPARENT, background.color)
            val bitmap = decor.drawToBitmap()
            for (x in listOf(1, bitmap.width - 2)) {
                for (y in listOf(1, bitmap.height - 2)) {
                    assertEquals(0, android.graphics.Color.alpha(bitmap.getPixel(x, y)))
                }
            }
            val outline = android.graphics.Outline()
            decor.outlineProvider.getOutline(decor, outline)
            assertTrue(outline.radius > 0f && outline.alpha in 0.01f..0.45f)
        }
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

    @Test fun screenshotRequiresOptInThenSavesImmediately() {
        val application = app
        say("take a screenshot")
        awaitPrompt("Allow & capture")
        assertEquals(0, application.shots)
        ui.onNodeWithText("Allow & capture").performClick()
        ui.runOnIdle { shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250)) }
        ui.waitUntil(5000) { application.notebook.entries.value.isNotEmpty() }
        assertEquals(1, application.shots)
        val note = application.notebook.entries.value.single()
        assertTrue(note.hasImage)
        assertEquals("Screenshot",note.text)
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

    @Test fun cancelScreenshotBeforeConsent() {
        val application = app
        say("take a screenshot")
        awaitPrompt("Allow & capture")
        ui.onNodeWithText("Cancel").performClick()
        ui.waitForIdle()
        assertEquals(0, application.shots)
        assertTrue(application.notebook.entries.value.isEmpty())
    }

    @Test fun screenshotGoesDirectlyToFolder() {
        val application = app
        application.preferences.edit { putBoolean("screenshots", true) }
        val book=application.notebook
        kotlinx.coroutines.runBlocking { book.createAlbum("Receipts") }
        say("Take a screenshot and save it to folder Receipts")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            book.folders.value.single().pictures.isNotEmpty()
        }
        assertTrue(book.entries.value.isEmpty())
        assertArrayEquals(byteArrayOf(9,8,7), kotlinx.coroutines.runBlocking {
            book.picture(book.folders.value.single().pictures.single())
        })
    }

    @Test fun createsPictureFolderOnlyAfterConsent() {
        val application=app
        val book=application.notebook
        say("Take a screenshot of this and make a folder named Travel Ideas.")
        awaitPrompt("Allow & capture")
        assertTrue(book.folders.value.isEmpty())
        ui.onNodeWithText("Allow & capture").performClick()
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            book.folders.value.singleOrNull()?.pictures?.size==1
        }
        assertEquals("Travel Ideas",book.folders.value.single().name)
        assertEquals(1,application.shots)
        assertTrue(book.entries.value.isEmpty())
    }

    @Test fun currentFolderWinsOverActiveNote() {
        val application=app
        application.preferences.edit { putBoolean("screenshots",true) }
        val book=application.notebook
        kotlinx.coroutines.runBlocking {
            book.activate(book.save(Entry(text="Work")))
            book.selectFolder(book.createAlbum("Work"))
        }
        say("Take a screenshot of this and save it to this folder")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            book.folders.value.single().pictures.size==1
        }
        assertFalse(book.entries.value.single().hasImage)
    }

    @Test fun missingFolderNeverFallsBackToNotes() {
        val application=app
        application.preferences.edit { putBoolean("screenshots",true) }
        say("Take a screenshot of this and save it to the Missing folder")
        awaitPrompt("Folder not found")
        assertEquals(0,application.shots)
        assertTrue(application.notebook.entries.value.isEmpty())
    }

    @Test fun namedScreenshotGoesToExistingNote() {
        val application = app
        application.preferences.edit { putBoolean("screenshots", true) }
        val id = kotlinx.coroutines.runBlocking { application.notebook.save(Entry(text="Python")) }
        say("Take a screenshot and add it to Python with the caption loops")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            application.notebook.entries.value.singleOrNull()?.hasImage == true
        }
        val saved = application.notebook.entries.value.single()
        assertEquals(id,saved.id)
        assertEquals("Loops",saved.parts.single().caption)
    }

    @Test fun asksForMissingTime() {
        val book = app.notebook
        say("remind me tomorrow to call mom")
        awaitPrompt("What time? Say a time with AM or PM.")
        say("9 AM")
        ui.waitUntil(5000) { book.entries.value.isNotEmpty() ||
            ui.onAllNodesWithText("Couldn’t listen").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ui.onRoot().printToString(),book.entries.value.isNotEmpty())
        val saved=book.entries.value.single()
        assertEquals("Call mom",saved.text)
        assertTrue(saved.due > System.currentTimeMillis())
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
