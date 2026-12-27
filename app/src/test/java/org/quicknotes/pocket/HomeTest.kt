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
    @Test fun linksPreserveNoteTextAndOpenWebAddresses() {
        val url = "https://example.com/docs?a=1&b=2#part"
        val body = "$url. More text"
        org.junit.Assert.assertEquals(listOf(url,"https://www.example.org"),
            webLinks("$body www.example.org user@example.com").map { it.url })
        ui.onNodeWithContentDescription("New note").performClick()
        val field = ui.onNodeWithTag("entry-text")
        field.performTextInput(body)
        field.performTouchInput { click(androidx.compose.ui.geometry.Offset(24.dp.toPx(),28.dp.toPx())) }
        fun assertBrowser() {
            val intent = org.robolectric.Shadows.shadowOf(ui.activity).nextStartedActivity
            org.junit.Assert.assertEquals(android.content.Intent.ACTION_VIEW,intent?.action)
            org.junit.Assert.assertEquals(url,intent.dataString)
        }
        assertBrowser()
        field.assertTextEquals(body)
        ui.onNodeWithText("Save").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Save").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText(body,useUnmergedTree=true).performTouchInput {
            click(androidx.compose.ui.geometry.Offset(18.dp.toPx(),13.dp.toPx()))
        }
        assertBrowser()
    }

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

    @Test fun cardsFadeBelowCategories() = checkScrollingCards("light")

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun darkCardsFadeBelowCategories() = checkScrollingCards("dark")

    private fun checkScrollingCards(theme: String) {
        val book = (ui.activity.application as QuickNotes).notebook
        kotlinx.coroutines.runBlocking {
            for (kind in Kind.entries) repeat(12) {
                book.save(Entry(kind=kind,text="Sketch idea ${it+1}"))
            }
        }
        for ((tab, kind) in listOf("Notes" to Kind.NOTE, "To-dos" to Kind.TASK)) {
            ui.onNodeWithText(tab).performClick()
            val list = ui.onNodeWithTag("entries-${kind.name}")
            val y = list.fetchSemanticsNode().boundsInRoot.top.toInt()
            fun frame() = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
            val original = frame()
            list.performScrollToIndex(1)
            ui.waitForIdle()
            val faded = frame()
            screen("scroll-$theme-${kind.name}")
            // At the leading edge the paper shows through the card border.
            val x = faded.width / 2
            org.junit.Assert.assertEquals(original.getPixel(x,y),faded.getPixel(x,y))
            org.junit.Assert.assertNotEquals(original.getPixel(x,y+90),faded.getPixel(x,y+90))
            list.performScrollToIndex(0)
            ui.waitForIdle()
            val reset = frame()
            for (row in y until y+100) {
                org.junit.Assert.assertEquals(original.getPixel(55,row),reset.getPixel(55,row))
            }
        }
    }

    @Test fun dashboardPaperFade() = checkDashboardFade("light")

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun darkDashboardPaperFade() = checkDashboardFade("dark")

    private fun checkDashboardFade(theme: String) {
        for (tab in listOf("Notes","To-dos")) {
            ui.onNodeWithText(tab).performClick()
            ui.waitForIdle()
            screen("paper-$theme-$tab")
            val top = ui.onNodeWithTag("notebook-pages").fetchSemanticsNode().boundsInRoot.top.toInt()
            val frame = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
            val base = android.graphics.Color.red(frame.getPixel(0,1))
            // Compare the same dot one tile apart in the clear left margin at xhdpi.
            fun contrast(y:Int) = (17..22).maxOf { x ->
                (y-3..y+3).maxOf { dy ->
                    kotlin.math.abs(android.graphics.Color.red(frame.getPixel(x,top+dy))-base)
                }
            }
            org.junit.Assert.assertTrue("$theme $tab", contrast(20) < contrast(260))
        }
    }

    @Test fun dashboardHasOneFloatingCreateButtonOverPaperInEveryTab() {
        for ((tab, action) in listOf("Notes" to "New note","To-dos" to "New to-do","Pictures" to "New folder")) {
            ui.onNodeWithText(tab).performClick()
            ui.onNodeWithContentDescription("Start voice capture").assertDoesNotExist()
            ui.onNodeWithText(action).assertDoesNotExist()
            val button = ui.onNodeWithContentDescription(action).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val root = ui.onRoot().fetchSemanticsNode().boundsInRoot
            org.junit.Assert.assertTrue(button.center.x > root.width * .75f && button.center.y > root.height * .8f)
            org.junit.Assert.assertEquals(button.width,button.height,1f)
            val frame = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
            val paper = (20..220).map { frame.getPixel(it,frame.height-6) }
            org.junit.Assert.assertTrue("Missing paper at bottom of $tab",paper.distinct().size > 3)
        }
    }

    @org.robolectric.annotation.Implements(android.os.Debug::class)
    class MemorySample {
        companion object {
            @JvmStatic @org.robolectric.annotation.Implementation
            fun getPss(): Long = 250_000L
        }
    }

    @Config(shadows = [MemorySample::class])
    @Test fun ramAppearsInSettings() {
        val manager = ui.activity.getSystemService(android.app.ActivityManager::class.java)
        org.robolectric.Shadows.shadowOf(manager).setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply {
            totalMem = 8_000_000_000L
            availMem = 2_000_000_000L
        })
        ui.onNodeWithContentDescription("Settings and shortcuts").performClick()
        ui.onNodeWithText("RAM").assertIsDisplayed()
        ui.onNodeWithText("Sayit usage").assertIsDisplayed()
        ui.onNodeWithText("Other apps & Android").assertIsDisplayed()
        ui.onNodeWithText("Available on phone").assertIsDisplayed()
        ui.waitUntil(5000) { ui.onAllNodesWithText("75% used on phone").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("75% used on phone").assertIsDisplayed()
        ui.onNodeWithText("256 MB").assertIsDisplayed()
        ui.onNodeWithText("5.74 GB").assertIsDisplayed()
        ui.onNodeWithText("2.00 GB").assertIsDisplayed()
        screen("ram-settings")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("RAM").assertDoesNotExist()
    }

    @Test fun shortcutSetupShowsBothChoices() {
        ui.onNodeWithContentDescription("Settings and shortcuts").performClick()
        ui.onNodeWithText("Hold the power button").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Open accessibility").assertIsDisplayed()
    }

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun screen(name: String) {
        val folder = File("build/reports/screens").apply { mkdirs() }
        val bitmap = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun assertEditorPaper() {
        val frame = ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        // The left margin is clear of the editor tools. At xhdpi the tile repeats every 240px.
        fun row(y: Int) = (1..34).map { frame.getPixel(it,y) }
        org.junit.Assert.assertEquals(1, row(90).distinct().size)
        val bottom = frame.height-2
        org.junit.Assert.assertTrue(row(bottom).distinct().size > 3)
        org.junit.Assert.assertEquals(row(bottom-240),row(bottom))
    }

    private fun enter(button: String, text: String) {
        ui.onNodeWithContentDescription(button).performClick()
        ui.onNode(hasSetTextAction()).performTextInput(text)
        if (button == "New note") screen("editor")
        ui.onNodeWithText("Save").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Save").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText(text).assertIsDisplayed()
    }

    @Test fun screenshotOpensInEditor() {
        ui.onNodeWithContentDescription("New note").assertIsDisplayed()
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
        ui.onNodeWithContentDescription("New note").assertIsDisplayed()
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
        ui.onNodeWithContentDescription("New note").assertIsDisplayed()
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
        ui.onNodeWithContentDescription("New note").assertIsDisplayed()
        screen("home-dark")
    }

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun sketchbookPaperStaysFixedBehindScrollingNotes() {
        val book = (ui.activity.application as QuickNotes).notebook
        kotlinx.coroutines.runBlocking {
            repeat(10) { book.save(Entry(text = "Sketch idea ${it + 1}")) }
        }
        ui.onNodeWithText("Sketch idea 10").assertIsDisplayed()
        screen("sketch-dark")
        // Sample the margin outside the cards, inside the list viewport.
        fun margin() = ui.runOnIdle {
            val frame = ui.activity.window.decorView.drawToBitmap()
            List(160) { frame.getPixel(20, frame.height / 2 + it) }
        }
        val before = margin()
        org.junit.Assert.assertTrue(before.distinct().size > 3)
        ui.onNodeWithTag("notebook-pages").performTouchInput { swipeUp() }
        ui.waitForIdle()
        org.junit.Assert.assertEquals(before, margin())
    }

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun toggleStylesBeforeTyping() {
        ui.onNodeWithContentDescription("New note").performClick()
        val field=ui.onNodeWithTag("entry-text")
        ui.onNodeWithContentDescription("Heading").performClick()
        field.assertIsFocused().performTextInput("Shopping list")
        field.performTextInput("\n")
        ui.onNodeWithContentDescription("Heading").assertIsOff()
        ui.onNodeWithContentDescription("Bold").performClick()
        ui.onNodeWithContentDescription("Underline").performClick()
        field.performTextInput("Coffee")
        ui.onNodeWithContentDescription("Bold").assertIsOn()
        screen("formatted-dark")
        assertEditorPaper()
        ui.onNodeWithText("To-do").assertDoesNotExist()
        ui.onNodeWithText("Note").assertDoesNotExist()
        ui.onNodeWithContentDescription("Underline").assertIsOn()
        field.assertIsFocused()
    }

    @Test fun styleSelectionAndReopenNote() {
        val book=(ui.activity.application as QuickNotes).notebook
        val body="Weekend plans\nWalk by the river before sunset."
        ui.onNodeWithContentDescription("New note").performClick()
        val field=ui.onNodeWithTag("entry-text")
        field.performTextInput(body)
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(4))
        ui.onNodeWithContentDescription("Heading").performClick().assertIsOn()
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(14,18))
        ui.onNodeWithContentDescription("Bold").performClick().assertIsOn()
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(26,31))
        ui.onNodeWithContentDescription("Italic").performClick().assertIsOn()
        ui.onNodeWithContentDescription("Underline").performClick().assertIsOn()
        field.assertIsFocused().performTextInputSelection(androidx.compose.ui.text.TextRange(body.length))
        screen("formatted-editor")
        assertEditorPaper()
        ui.onNodeWithText("Save").performClick()
        ui.waitUntil(5000) { book.entries.value.isNotEmpty() }
        val note=book.entries.value.single()
        org.junit.Assert.assertEquals(body,note.text)
        org.junit.Assert.assertEquals("B".repeat(13)+"A"+"C".repeat(4)+"A".repeat(8)+"M".repeat(5)+"A".repeat(body.length-31), note.formatting)
        ui.onNodeWithText(body).assertIsDisplayed()
        screen("formatted-card")
        ui.onNodeWithText(body).performClick()
        field.performTextInputSelection(androidx.compose.ui.text.TextRange(26,31))
        ui.onNodeWithContentDescription("Italic").assertIsOn()
        ui.onNodeWithContentDescription("Underline").assertIsOn().performClick().assertIsOff()
        ui.onNodeWithContentDescription("Close editor").performClick()
        ui.onNodeWithText("Discard changes?").assertIsDisplayed()
    }

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun darkTaskEditorHasContinuousPaper() {
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithContentDescription("New to-do").performClick()
        ui.onNodeWithTag("entry-text").performTextInput("Pick up coffee")
        ui.onNodeWithText("+ Set reminder").assertIsDisplayed()
        screen("task-editor-dark")
        assertEditorPaper()
    }

    @Test fun taskEditorKeepsTypeWhenCreatedAndReopened() {
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithContentDescription("New to-do").performClick()
        val field = ui.onNodeWithTag("entry-text")
        fun checkTaskEditor() {
            ui.onNodeWithText("Note").assertDoesNotExist()
            ui.onNodeWithText("To-do").assertDoesNotExist()
            ui.onNodeWithContentDescription("Bold").assertDoesNotExist()
            ui.onNodeWithText("+ Set reminder").assertIsDisplayed()
        }
        checkTaskEditor()
        field.assertIsFocused().performTextInput("Pick up coffee")
        screen("task-editor")
        assertEditorPaper()
        ui.onNodeWithText("Save").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Save").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("To-dos").assertIsSelected()
        ui.onNodeWithText("Pick up coffee").performClick()
        checkTaskEditor()
    }

    @Test fun swipeBetweenListsAndSwitchBackByTap() {
        val pages = ui.onNodeWithTag("notebook-pages")
        pages.performTouchInput { swipeLeft() }
        ui.onNodeWithText("To-dos").assertIsSelected()
        ui.onNodeWithContentDescription("New to-do").assertIsDisplayed()
        pages.performTouchInput { swipeRight() }
        ui.onNodeWithText("Notes").assertIsSelected()
        ui.onNodeWithContentDescription("New note").assertIsDisplayed()
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithText("To-dos").assertIsSelected()
    }

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun wheelSwipeSnapsAndRejectsPastTime() {
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithContentDescription("New to-do").performClick()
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
        ui.onNodeWithContentDescription("New to-do").performClick()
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

    @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    @Test fun darkPictureFolders() {
        val book=(ui.activity.application as QuickNotes).notebook
        kotlinx.coroutines.runBlocking {
            book.createAlbum("Travel ideas")
            book.createAlbum("Reading list")
        }
        ui.onNodeWithText("Pictures").performClick()
        ui.onNodeWithText("Travel ideas").assertIsDisplayed()
        screen("folders-dark")
        ui.onNodeWithText("Reading list").performClick()
        ui.onNodeWithText("No pictures yet").assertIsDisplayed()
        screen("album-dark")
    }

    @Test fun createFolderAndCopyFromNotes() {
        val book=(ui.activity.application as QuickNotes).notebook
        val frame=ui.runOnIdle { ui.activity.window.decorView.drawToBitmap() }
        val jpeg=checkNotNull(encodeScreen(frame))
        kotlinx.coroutines.runBlocking { book.save(Entry(text="Receipt"),jpeg) }
        ui.onNodeWithText("Pictures").performClick()
        ui.onNodeWithContentDescription("New folder").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Receipts")
        ui.onNodeWithText("Create").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("From notes").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("From notes").performClick()
        ui.onNodeWithText("Receipt").performClick()
        ui.waitUntil(5000) { book.folders.value.single().pictures.size==1 }
        ui.onNodeWithContentDescription("All folders").performClick()
        ui.onNodeWithText("1 picture").assertIsDisplayed()
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("Picture").fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
        screen("pictures")
        ui.onNodeWithText("Receipts").performClick()
        ui.onNodeWithText("Add photos").assertIsDisplayed()
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("Picture").fetchSemanticsNodes().isNotEmpty() }
        screen("album")
        ui.onNodeWithContentDescription("Picture").performClick()
        ui.onNodeWithText("Close").performClick()
        ui.onNodeWithText("From notes").assertIsDisplayed()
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
        ui.onNodeWithContentDescription("New note").assertIsDisplayed()
        screen("home")
        enter("New note", "Try a new route along the river next weekend.")
        ui.onNodeWithText("To-dos").performClick()
        ui.onNodeWithContentDescription("New note").assertDoesNotExist()
        enter("New to-do", "Pick up coffee")
        screen("tasks")
        ui.onNodeWithText("river", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Notes").performClick()
        ui.onNodeWithText("Pick up coffee").assertDoesNotExist()
        ui.onNodeWithContentDescription("New to-do").assertDoesNotExist()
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
