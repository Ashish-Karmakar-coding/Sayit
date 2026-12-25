package org.quicknotes.pocket

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeTest {
    @Test fun volumePairStartsCaptureFromForeground() {
        val up = android.view.KeyEvent.KEYCODE_VOLUME_UP
        val down = android.view.KeyEvent.KEYCODE_VOLUME_DOWN
        ui.runOnIdle {
            val activity = ui.activity
            val shadow = org.robolectric.Shadows.shadowOf(activity)
            activity.onKeyDown(up, android.view.KeyEvent(10L, 10L, 0, up, 0))
            org.junit.Assert.assertNull(shadow.peekNextStartedActivity())
            activity.onKeyDown(down, android.view.KeyEvent(70L, 70L, 0, down, 0))
            org.junit.Assert.assertEquals(CaptureActivity::class.java.name, shadow.nextStartedActivity.component?.className)
        }
    }

    @Test fun dashboardMicStartsCaptureInBothSections() {
        val shadow = org.robolectric.Shadows.shadowOf(ui.activity)
        ui.onNodeWithText("Tap to speak").assertDoesNotExist()
        ui.onNodeWithText("Voice capture").assertDoesNotExist()
        ui.onNodeWithText("All").assertIsDisplayed()
        for (section in listOf("Notes", "To-dos")) {
            ui.onNodeWithText(section).performClick()
            val mic = ui.onNodeWithContentDescription("Start voice capture")
            mic.assertIsDisplayed()
            val button = mic.fetchSemanticsNode().boundsInRoot
            val root = ui.onRoot().fetchSemanticsNode().boundsInRoot
            org.junit.Assert.assertTrue(button.center.x > root.width * .75f && button.center.y > root.height * .8f)
            mic.performClick()
            ui.runOnIdle {
                org.junit.Assert.assertEquals(CaptureActivity::class.java.name, shadow.nextStartedActivity.component?.className)
            }
        }
    }

    @Test fun shortcutSetupShowsBothChoices() {
        ui.onNodeWithContentDescription("Settings and shortcuts").performClick()
        ui.onNodeWithText("Hold the power button").assertIsDisplayed()
        ui.onNodeWithText("Open accessibility").assertIsDisplayed()
    }

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun screen(name: String) {
        val folder = File("build/reports/screens").apply { mkdirs() }
        val bitmap = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun enter(button: String, text: String) {
        ui.onNodeWithText(button).performClick()
        ui.onNode(hasSetTextAction()).performTextInput(text)
        if (button == "New note") screen("editor")
        ui.onNodeWithText("Save").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Save").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText(text).assertIsDisplayed()
    }

    @Test fun screenshotOpensInEditor() {
        ui.onNodeWithContentDescription("Start voice capture").assertIsDisplayed()
        val home = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        val book = (ui.activity.application as QuickNotes).notebook
        kotlinx.coroutines.runBlocking {
            book.save(Entry(text = "Try the voice panel"), checkNotNull(encodeScreen(home)))
        }
        ui.waitUntil(5000) { ui.onAllNodesWithText("Try the voice panel").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Try the voice panel").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("View screenshot").fetchSemanticsNodes().isNotEmpty() }
        screen("attachment")
        ui.onNodeWithText("View screenshot").performClick()
        ui.onNodeWithContentDescription("Screenshot").assertIsDisplayed()
        ui.onNodeWithText("Close").performClick()
    }

    @Test fun islandGrowsFromCircleAndRebounds() {
        ui.onNodeWithContentDescription("Start voice capture").assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        val closing = androidx.compose.runtime.mutableStateOf(false)
        var expansions = 0
        var finishes = 0
        val folder = File("build/reports/entrance").apply { mkdirs() }
        val panel = ui.runOnIdle {
            androidx.compose.ui.platform.ComposeView(ui.activity).apply {
                setContent {
                    NotesTheme {
                        Box(Modifier.fillMaxWidth().padding(12.dp)) {
                            CaptureScreen(CaptureState(Phase.LISTENING, "Listening"), {}, {},
                                closing = closing.value, onExpanded = { expansions++ }, onDismissed = { finishes++ })
                        }
                    }
                }
                ui.activity.addContentView(this, android.view.ViewGroup.LayoutParams(-1, -2))
            }
        }
        val widths = mutableListOf<Int>()
        repeat(125) { i ->
            if (i == 78) ui.runOnIdle { closing.value = true }
            ui.mainClock.advanceTimeBy(16)
            val frame = ui.runOnIdle { panel.drawToBitmap() }
            // Sample inside the glass rim above the opaque mic. Ignore antialiased edges.
            val column = frame.width / 2
            val top = (0 until frame.height).firstOrNull { y ->
                android.graphics.Color.alpha(frame.getPixel(column, y)) > 0
            }
            val bottom = (0 until frame.height).lastOrNull { y ->
                android.graphics.Color.alpha(frame.getPixel(column, y)) > 0
            }
            // Below 36 px the scaled rim has no reliable interior sample.
            if (top != null && bottom != null && bottom - top >= 36) {
                val alpha = android.graphics.Color.alpha(frame.getPixel(column, top + 2))
                org.junit.Assert.assertTrue("Tint changed at $i: $alpha", alpha in 182..185)
            }
            val mid = frame.height / 2
            val pixels = (0 until frame.width).filter { android.graphics.Color.alpha(frame.getPixel(it, mid)) > 100 }
            widths += pixels.size
            if (pixels.isNotEmpty()) org.junit.Assert.assertTrue(
                kotlin.math.abs(pixels.first() + pixels.last() - frame.width) < 4)
            File(folder, "frame$i.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (i == 9) {
                val height = (0 until frame.height).count { y ->
                    android.graphics.Color.alpha(frame.getPixel(frame.width / 2, y)) > 100
                }
                org.junit.Assert.assertTrue("Circle was ${pixels.size} x $height", height > 0 &&
                    kotlin.math.abs(height - pixels.size) <= 6)
            }
        }
        ui.mainClock.autoAdvance = true
        val full = widths[70]
        org.junit.Assert.assertTrue("Expected expansion and rebound: $widths",
            widths[9] in 100..220 && widths[16] in (widths[9]+1) until full &&
            widths.slice(25..30).max() > widths.slice(32..37).min() + 30 &&
            widths.slice(58..76).all { it == full })
        org.junit.Assert.assertTrue("Expected collapse and dismissal: $widths",
            widths[88] in 1 until full && widths[100] in 100..200 &&
            widths.takeLast(5).all { it == 0 } && finishes == 1 && expansions == 1)
    }

    @Test fun cancelDuringSpreadSkipsExpansion() {
        ui.mainClock.autoAdvance = false
        val closing = androidx.compose.runtime.mutableStateOf(false)
        var expansions = 0
        var finishes = 0
        ui.runOnIdle {
            val panel = androidx.compose.ui.platform.ComposeView(ui.activity)
            panel.setContent {
                NotesTheme {
                    CaptureScreen(CaptureState(Phase.LISTENING, "Listening"), {}, {},
                        closing = closing.value, onExpanded = { expansions++ }, onDismissed = { finishes++ })
                }
            }
            ui.activity.addContentView(panel, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        ui.mainClock.advanceTimeBy(270)
        ui.runOnIdle { closing.value = true }
        ui.mainClock.advanceTimeBy(900)
        ui.mainClock.autoAdvance = true
        org.junit.Assert.assertEquals(0, expansions)
        org.junit.Assert.assertEquals(1, finishes)
    }

    @Test fun captureLeavesHomeUndimmed() {
        ui.onNodeWithContentDescription("Start voice capture").assertIsDisplayed()
        val before = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        ui.mainClock.autoAdvance = false
        ui.runOnIdle {
            val panel = androidx.compose.ui.platform.ComposeView(ui.activity)
            panel.setContent {
                NotesTheme {
                    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.BottomCenter) {
                        CaptureScreen(CaptureState(Phase.LISTENING, "I’m listening",
                            hearing = true), {}, {})
                    }
                }
            }
            ui.activity.addContentView(panel, android.view.ViewGroup.LayoutParams(-1, -1))
        }
        ui.mainClock.advanceTimeBy(1200)
        ui.mainClock.autoAdvance = true
        ui.onNodeWithContentDescription("Done speaking").assertIsDisplayed()
        screen("overlay")
        val after = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        for (y in 0 until before.height / 3 step 10) {
            val x = before.width / 4
            org.junit.Assert.assertEquals(before.getPixel(x, y), after.getPixel(x, y))
        }
    }

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun darkTheme() {
        ui.waitForIdle()
        ui.runOnIdle {
            val bitmap = ui.activity.window.decorView.drawToBitmap()
            org.junit.Assert.assertEquals(0xFF0B0B0B.toInt(), bitmap.getPixel(bitmap.width / 2, 1))
        }
        ui.onNodeWithContentDescription("Start voice capture").assertIsDisplayed()
        screen("home-dark")
    }

    @Test fun editorTabReleaseMovesDraftSmoothlyAndKeepsFocus() {
        ui.onNodeWithText("New note").performClick()
        val field = ui.onNodeWithTag("entry-text")
        field.performTextInput("Draft")
        ui.waitForIdle()
        fun top() = field.fetchSemanticsNode().boundsInRoot.top
        val initial = top()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("To-do").performClick()
        val positions = List(48) {
            ui.mainClock.advanceTimeByFrame()
            top()
        }
        val end = positions.last()
        org.junit.Assert.assertTrue("Expected smooth travel: $positions",
            end > initial && positions.any { it > initial && it < end } &&
            positions.zipWithNext().all { (a,b) -> kotlin.math.abs(a-b) < (end-initial)*.4f })
        ui.mainClock.autoAdvance = true
        ui.onNodeWithText("Note").performClick()
        ui.waitForIdle()
        org.junit.Assert.assertEquals(initial, top(), 1f)
        field.assertIsFocused().performTextInput(" remains")
        ui.onNodeWithText("Draft remains").assertIsDisplayed()
    }

    @Test fun swipeBetweenListsAndSwitchBackByTap() {
        val pages = ui.onNodeWithTag("notebook-pages")
        pages.performTouchInput { swipeLeft() }
        ui.onNodeWithText("To-dos").assertIsSelected()
        ui.onNodeWithText("New to-do").assertIsDisplayed()
        pages.performTouchInput { swipeRight() }
        ui.onNodeWithText("Notes").assertIsSelected()
        ui.onNodeWithText("New note").assertIsDisplayed()
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithText("To-dos").assertIsSelected()
    }

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun wheelSwipeSnapsAndRejectsPastTime() {
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithText("New to-do").performClick()
        ui.onNodeWithText("+ Set reminder").performClick()
        ui.onNodeWithText("Today").performClick()
        ui.onNodeWithTag("Hours").performScrollToIndex(6000)
        val wheel=ui.onNodeWithTag("Minutes")
        wheel.performScrollToIndex(30000)
        ui.onNodeWithTag("Period").performScrollToIndex(0)
        ui.onNodeWithText("Set reminder").assertIsNotEnabled()
        ui.onNodeWithText("In a week").performClick()
        wheel.performTouchInput {
            swipe(center.copy(y=height*.85f), center.copy(y=height*.29f), 450)
        }
        ui.waitForIdle()
        val minute=wheel.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription]
        org.junit.Assert.assertNotEquals("00",minute)
        val frame=ui.runOnIdle { org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.drawToBitmap() }
        File("build/reports/screens").mkdirs()
        File("build/reports/screens/calendar-dark.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG,100,it) }
        ui.onNodeWithText("Set reminder").performClick()
        val due=java.time.LocalDate.now().plusDays(7).atTime(0,minute.toInt())
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        ui.onNodeWithText(reminderLabel(due)).assertIsDisplayed()
    }

    @Test fun calendarAndWheelsSetAnExactTime() {
        org.junit.Assert.assertEquals(0,reminderHour(12,false))
        org.junit.Assert.assertEquals(12,reminderHour(12,true))
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithText("New to-do").performClick()
        ui.onNodeWithTag("entry-text").performTextInput("Call Mom")
        ui.onNodeWithText("+ Set reminder").performClick()
        ui.onNodeWithContentDescription("Next month").performClick()
        ui.onNodeWithContentDescription("Previous month").performClick()
        ui.onNodeWithText("Tomorrow").performClick()
        ui.onNodeWithTag("Hours").performScrollToIndex(6009)
        ui.onNodeWithTag("Minutes").performScrollToIndex(30030)
        ui.onNodeWithTag("Period").performScrollToIndex(1)
        ui.waitForIdle()
        val frame = ui.runOnIdle {
            org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.drawToBitmap()
        }
        File("build/reports/screens").mkdirs()
        File("build/reports/screens/calendar.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG,100,it) }
        ui.onNodeWithText("Set reminder").performClick()
        val due = java.time.LocalDate.now().plusDays(1).atTime(21,30)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        ui.onNodeWithText(reminderLabel(due)).assertIsDisplayed()
        ui.onNodeWithText(reminderLabel(due)).performClick()
        ui.onNodeWithText("In a week").performClick()
        ui.onNodeWithContentDescription("Close reminder picker").performClick()
        ui.onNodeWithText(reminderLabel(due)).assertIsDisplayed()
    }

    @Test fun reminderFiltersAndManualLabel() {
        val book = (ui.activity.application as QuickNotes).notebook
        val now = System.currentTimeMillis()
        kotlinx.coroutines.runBlocking {
            book.save(Entry(kind=Kind.TASK,text="Project review",due=now+3600000))
            book.save(Entry(kind=Kind.TASK,text="Book flight",due=now-3600000))
        }
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithText("Upcoming").performClick()
        ui.onNodeWithText("Project review").assertIsDisplayed()
        ui.onNodeWithText("Book flight").assertDoesNotExist()
        ui.onNodeWithText("Overdue").performClick()
        ui.onNodeWithText("Book flight").assertIsDisplayed().performClick()
        ui.onNodeWithText("Daily").performClick()
        ui.onNodeWithText("Alarm sound").performClick()
        ui.onNodeWithText("Health").performClick()
        screen("reminder")
        ui.onNodeWithText("Save").performClick()
        ui.waitUntil(5000) { book.entries.value.any { it.manual && it.category=="Health" && it.alarm && it.repeatDays==1 } }
    }

    @Test fun createFolderAndCopyFromNotes() {
        val book=(ui.activity.application as QuickNotes).notebook
        val frame=ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        val jpeg=checkNotNull(encodeScreen(frame))
        kotlinx.coroutines.runBlocking { book.save(Entry(text="Receipt"),jpeg) }
        ui.onNodeWithText("Pictures").performClick()
        ui.onNodeWithText("New folder").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Receipts")
        ui.onNodeWithText("Create").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("From notes").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("From notes").performClick()
        ui.onNodeWithText("Receipt").performClick()
        ui.waitUntil(5000) { book.folders.value.single().pictures.size==1 }
        ui.onNodeWithContentDescription("All folders").performClick()
        ui.onNodeWithText("1 picture").assertIsDisplayed()
        screen("pictures")
        ui.onNodeWithText("Receipts").performClick()
        ui.onNodeWithText("Add photos").assertIsDisplayed()
        org.junit.Assert.assertTrue(book.entries.value.single().hasImage)
    }

    @Test fun backupPanelOpens() {
        ui.onNodeWithContentDescription("Settings and shortcuts").performClick()
        ui.onNodeWithText("Google Drive backup & restore").performClick()
        ui.onNodeWithText("Back up to Drive or Files").assertIsDisplayed()
        ui.onNodeWithText("Restore from file").assertIsDisplayed()
        ui.onNodeWithText("Back up to Drive or Files").performClick()
        val intent=org.robolectric.Shadows.shadowOf(ui.activity).nextStartedActivity
        org.junit.Assert.assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT,intent.action)
        org.junit.Assert.assertTrue(intent.getStringExtra(android.content.Intent.EXTRA_TITLE)!!.endsWith(".qnotes"))
    }

    @Test fun categoryTravelsWithItsTab() {
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithText("Upcoming").performClick()
        ui.onNodeWithText("No matches").assertIsDisplayed()
        ui.onNodeWithTag("notebook-pages").performTouchInput { swipeRight() }
        ui.onNodeWithText("No notes yet").assertIsDisplayed()
        ui.onNodeWithTag("notebook-pages").performTouchInput { swipeLeft() }
        ui.onNodeWithText("No matches").assertIsDisplayed()
        ui.onNodeWithText("All").performClick()
        ui.onNodeWithText("No to-dos yet").assertIsDisplayed()
    }

    @Test fun createSearchCompleteAndDelete() {
        ui.onNodeWithContentDescription("Start voice capture").assertIsDisplayed()
        screen("home")
        enter("New note", "Try a new route along the river next weekend.")
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithText("New note").assertDoesNotExist()
        enter("New to-do", "Pick up coffee")
        screen("tasks")
        ui.onNodeWithText("river", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Notes").performClick()
        ui.onNodeWithText("Pick up coffee").assertDoesNotExist()
        ui.onNodeWithText("New to-do").assertDoesNotExist()
        ui.onNodeWithText("river", substring = true).assertIsDisplayed()
        screen("entries")
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithText("Pick up coffee").assertIsDisplayed()
        ui.onNodeWithContentDescription("Completed").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Completed").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Search").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("coffee")
        ui.onNodeWithText("river", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Pick up coffee").performClick()
        ui.onNodeWithContentDescription("Delete").performClick()
        ui.onNodeWithText("Delete").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("No matches").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Close search").performClick()
        ui.onNodeWithContentDescription("Settings and shortcuts").performClick()
        ui.onNodeWithText("Press both volume buttons").assertIsDisplayed()
        screen("shortcuts")
    }
}
