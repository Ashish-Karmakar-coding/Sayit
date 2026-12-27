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
    var proposed: String? = null
    internal override val agent = object : CommandPlanner {
        override val enabled get() = proposed != null
        override suspend fun predict(text: String) = AgentHarness.decode(text,checkNotNull(proposed))
    }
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

    // Export just the visible content, excluding the transparent space reserved for prompts.
    private fun visiblePanel(): Bitmap {
        val top = (ui.onAllNodesWithTag("voice-message").fetchSemanticsNodes().firstOrNull()
            ?: ui.onNodeWithTag("voice-island").fetchSemanticsNode()).boundsInRoot.top.toInt()
        val bitmap = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        return Bitmap.createBitmap(bitmap, 0, top, bitmap.width, bitmap.height - top)
    }

    @Test fun islandRemainsAnchoredAcrossMessageTransitions() {
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        ui.waitForIdle()
        val application = app
        val island = ui.onNodeWithTag("voice-island")
        val initial = island.fetchSemanticsNode().boundsInRoot
        val decor = ui.activity.window.decorView
        val height = decor.height
        assertEquals(height.toFloat(), initial.bottom, 1f)
        ui.mainClock.autoAdvance = false
        try {
            fun checkFrames() {
                repeat(20) {
                    ui.mainClock.advanceTimeByFrame()
                    assertEquals(initial, island.fetchSemanticsNode().boundsInRoot)
                    ui.runOnIdle {
                        assertEquals(height, decor.height)
                        val outline = android.graphics.Outline()
                        decor.outlineProvider.getOutline(decor, outline)
                        val rect = android.graphics.Rect()
                        assertTrue(outline.getRect(rect))
                        assertEquals(initial.width.toInt(), rect.width())
                        assertEquals(height, rect.bottom)
                    }
                }
            }
            say("Add a task")
            checkFrames()
            ui.onNodeWithText("What should I add?").assertIsDisplayed()
            ui.runOnIdle { checkNotNull(application.signal).invoke(SpeechStage.DECODING) }
            checkFrames()
            ui.onNodeWithTag("voice-message").assertDoesNotExist()
            ui.runOnIdle { checkNotNull(application.signal).invoke(SpeechStage.READY) }
            checkFrames()
            ui.onNodeWithText("What should I add?").assertIsDisplayed()
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    private fun awaitPrompt(text: String) {
        ui.waitUntil(5000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(text).assertIsDisplayed()
        ui.waitForIdle()
        val message = ui.onNodeWithTag("voice-message").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val island = ui.onNodeWithTag("voice-island").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(message.bottom < island.top)
        ui.runOnIdle {
            val decor = ui.activity.window.decorView
            assertFalse("Island shadow must not clip message pixels", decor.clipToOutline)
            assertTrue(message.top >= 0f && message.bottom <= decor.height)
        }
    }

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun darkGlassPanel() {
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        val folder = File("build/reports/screens").apply { mkdirs() }
        val bitmap = visiblePanel()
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

    @Test fun questionStaysVisibleWhileSpeaking() {
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        ui.onNodeWithContentDescription("Cancel").assertIsDisplayed()
        ui.onNode(hasText("", substring = true)).assertDoesNotExist()
        ui.onNodeWithContentDescription("I’m listening").assertExists()
        say("add a note")
        awaitPrompt("What should I write down?")
        val bitmap = visiblePanel()
        val folder = File("build/reports/screens").apply { mkdirs() }
        File(folder,"voice-message.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        val application = app
        ui.runOnIdle { checkNotNull(application.signal).invoke(SpeechStage.HEARING) }
        awaitPrompt("What should I write down?")
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
    }

    @Test fun plannerOnlyChangesTaskAfterReview() {
        val application = app
        val book = application.notebook
        kotlinx.coroutines.runBlocking { book.save(Entry(kind=Kind.TASK,text="Buy groceries")) }
        application.proposed = """["complete","buy groceries",""]"""
        say("Mark buy groceries as done")
        awaitPrompt("Review change")
        assertFalse(book.entries.value.single().done)
        ui.onNodeWithText("Apply").performClick()
        ui.waitUntil(5000) { book.entries.value.single().done }
        awaitPrompt("Change saved")
    }

    @Test fun cancelledModelProposalDoesNotCreateFolder() {
        val application = app
        application.proposed = """["folder","","Travel"]"""
        say("Make a picture folder named Travel")
        awaitPrompt("Review change")
        ui.onNodeWithText("Cancel").performClick()
        ui.waitForIdle()
        assertTrue(application.notebook.folders.value.isEmpty())
    }

    @Test fun retryAndCancellationShowMessagesWithoutAudio() {
        say("something unrelated")
        awaitPrompt("Note or task?")
        say("cancel")
        awaitPrompt("Cancelled")
    }

    @Test fun saveConfirmationWithoutAudio() {
        say("Add a note pack the charger")
        awaitPrompt("Note saved")
    }

    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    @Test fun timeQuestionStaysAboveIslandOnNarrowDisplay() {
        say("Remind me tomorrow to call")
        awaitPrompt("What time? Say a time with AM or PM.")
        val application = app
        ui.runOnIdle { checkNotNull(application.signal).invoke(SpeechStage.HEARING) }
        awaitPrompt("What time? Say a time with AM or PM.")
        val bitmap = visiblePanel()
        val folder = File("build/reports/screens").apply { mkdirs() }
        File(folder, "time-message.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
    }

    @Test fun twoStepNote() {
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        val folder = File("build/reports/screens").apply { mkdirs() }
        val bitmap = visiblePanel()
        File(folder, "listening.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val attributes = ui.activity.window.attributes
        assertEquals(0, attributes.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        assertEquals(0f, attributes.dimAmount, 0f)
        assertEquals(0, attributes.flags and android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        assertTrue(attributes.height > 0)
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

    @Test fun screenshotCreatesMissingFolder() {
        val application=app
        application.preferences.edit { putBoolean("screenshots",true) }
        say("Take a screenshot of this and save it to the Missing folder")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            application.notebook.folders.value.singleOrNull()?.pictures?.size==1
        }
        assertEquals("Missing",application.notebook.folders.value.single().name)
        assertEquals(1,application.shots)
        assertTrue(application.notebook.entries.value.isEmpty())
    }

    @Test fun screenshotItReusesFolderIgnoringCase() {
        val application=app
        application.preferences.edit { putBoolean("screenshots",true) }
        val book=application.notebook
        val id=kotlinx.coroutines.runBlocking { book.createAlbum("Road Trips") }
        say("Screenshot it, and save it to road trips folder.")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            book.folders.value.singleOrNull()?.pictures?.size==1
        }
        assertEquals(id,book.folders.value.single().id)
        assertTrue(book.entries.value.isEmpty())
    }

    @Test fun screenshotAndWriteStartsFreshNote() {
        val application=app
        application.preferences.edit { putBoolean("screenshots",true) }
        val book=application.notebook
        kotlinx.coroutines.runBlocking { book.activate(book.save(Entry(text="Keep this"))) }
        say("Take a screenshot and write check the price")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            book.entries.value.size==2
        }
        val note=book.entries.value.single { it.hasImage }
        assertEquals("Check the price",note.text)
        assertEquals(Kind.NOTE,note.kind)
        assertArrayEquals(byteArrayOf(9,8,7),kotlinx.coroutines.runBlocking { book.attachment(note.id) })
    }

    @Test fun callAtEightFifty() = checkCallReminder(false)
    @Test fun callAtEightFiftyInTwoTurns() = checkCallReminder(true)

    private fun checkCallReminder(twoTurns: Boolean) {
        val book = app.notebook
        if (twoTurns) {
            say("Add a task")
            awaitPrompt("What should I add?")
            say("call and set a reminder of eight fifty p.m.")
        } else say("Add a task, call and set a reminder of 8:50 p.m.")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            book.entries.value.isNotEmpty()
        }
        val task = book.entries.value.single()
        assertEquals(Kind.TASK,task.kind)
        assertEquals("Call",task.text)
        assertEquals(java.time.LocalTime.of(20,50), java.time.Instant.ofEpochMilli(task.due)
            .atZone(java.time.ZoneId.systemDefault()).toLocalTime())
    }

    @Test fun taskWithReminderKeepsBothFields() {
        val book=app.notebook
        say("Add a task call Alex and set a reminder tomorrow at 9 AM")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            book.entries.value.isNotEmpty()
        }
        val task=book.entries.value.single()
        assertEquals("Call Alex",task.text)
        assertEquals(Kind.TASK,task.kind)
        assertEquals(java.time.LocalDate.now().plusDays(1).atTime(9,0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),task.due)
    }

    @Test fun missingTaskNameKeepsSpokenTime() {
        val book=app.notebook
        say("Add a task and set remainder in ten minutes")
        awaitPrompt("What should I add?")
        assertTrue(book.entries.value.isEmpty())
        say("call Alex")
        ui.waitUntil(5000) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            book.entries.value.isNotEmpty()
        }
        val saved=book.entries.value.single()
        assertEquals("Call Alex",saved.text)
        assertTrue(saved.due-System.currentTimeMillis() in 540000L..600000L)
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
