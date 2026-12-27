package org.quicknotes.pocket

import android.Manifest
import androidx.core.content.edit
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.VibrationEffect
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.graphics.drawable.toDrawable
import android.view.Gravity
import android.view.WindowInsets
import kotlin.math.roundToInt
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

enum class Phase { REVIEW, CONSENT, PREPARING, PROMPT, LISTENING, DECODING, SAVING, SAVED, ERROR }
data class CaptureState(
    val phase: Phase = Phase.PREPARING,
    val title: String = "Getting ready…",
    val detail: String = "",
    val showMessage: Boolean = phase == Phase.REVIEW || phase == Phase.CONSENT || phase == Phase.ERROR || phase == Phase.SAVED,
    val hearing: Boolean = false
)

class CaptureActivity : ComponentActivity() {
    private val app get() = application as QuickNotes
    private val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private var state by mutableStateOf(CaptureState())
    private var conversation: Job? = null
    private val stopTurn = AtomicBoolean()
    private val approved = CompletableDeferred<Unit>()
    private val allowScreenshot = CompletableDeferred<Unit>()
    private var started = false
    private var capturing = false
    private var spread = 0f
    private var pop = 0f
    private var closing by mutableStateOf(false)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startConversation()
        else problem("Microphone is off", "Allow microphone access in Android settings to use voice capture.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only Compose paints the island. The window supplies its soft outline shadow.
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val available = metrics.bounds.width() - insets.left - insets.right - dp(24)
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        // Keep one surface for the whole conversation. Resizing a bottom-gravity
        // floating window for each prompt can animate the entire surface again.
        val availableHeight = metrics.bounds.height() - insets.top - insets.bottom - dp(24)
        window.attributes = window.attributes.apply { y = dp(12) }
        window.setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
        window.setBackgroundBlurRadius(0)
        // The outline casts the island shadow only. Hardware clipping to it hides
        // every pixel of the message above the island on floating windows.
        window.decorView.clipToOutline = false
        window.decorView.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                val height = minOf(view.height, dp(98))
                val top = view.height - height
                val bounds = islandBounds(androidx.compose.ui.geometry.Size(view.width.toFloat(), height.toFloat()),
                    resources.displayMetrics.density, spread, pop)
                outline.setRoundRect(bounds.left.roundToInt(), top + bounds.top.roundToInt(),
                    bounds.right.roundToInt(), top + bounds.bottom.roundToInt(), bounds.topLeftCornerRadius.x)
                // Smoothstep keeps the shadow soft at both ends of the motion.
                outline.alpha = if (capturing) 0f else .42f * spread * spread * (3f - 2f * spread)
            }
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.setDimAmount(0f)
        window.isNavigationBarContrastEnforced = false
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            NotesTheme {
                BackHandler { leave() }
                CaptureScreen(state, modifier = Modifier.fillMaxHeight(), closing = closing, onDismissed = { finish() }, level = { app.speech.level },
                    onMotion = { scale, width ->
                        pop = scale.coerceAtLeast(0f)
                        spread = width
                        window.decorView.invalidateOutline()
                    }, cancel = ::leave, done = {
                    if (!closing) {
                        when (state.phase) {
                            Phase.CONSENT -> allowScreenshot.complete(Unit)
                            Phase.REVIEW -> approved.complete(Unit)
                            else -> stopTurn.set(true)
                        }
                    }
                })
            }
        }
        // Installing the floating decor resets layout parameters to WRAP_CONTENT.
        window.setLayout(available.coerceIn(1, dp(560)), availableHeight.coerceIn(1, dp(400)))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Android applies the floating window theme when attaching the decor.
        window.decorView.clipToOutline = false
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!started) {
            started = true
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startConversation()
            } else if (locked) {
                problem("Unlock to get started", "Open Quick Notes settings and tap Start setup to allow recording.")
            } else {
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun startConversation() {
        conversation = lifecycleScope.launch {
            try {
                var pending: Kind? = null
                val book = app.notebook
                book.load()
                var plan: ReminderPlan? = null
                var destination: Long? = null
                var label: String? = null
                var retries = 0
                while (isActive) {
                    val askingTime = plan != null && pending == null
                    val question = if (askingTime) "What time? Say a time with AM or PM." else when (pending) {
                        Kind.NOTE -> "What should I write down?"
                        Kind.TASK -> "What should I add?"
                        null -> if (retries == 0) "I’m listening" else "Note or task?"
                    }
                    val prompt = if (askingTime) null else when (pending) {
                        Kind.NOTE -> R.raw.note
                        Kind.TASK -> R.raw.task
                        null -> if (retries == 0) null else R.raw.choice
                    }
                    val turn = CaptureState(Phase.PROMPT, question,
                        showMessage = askingTime || pending != null || retries > 0)
                    state = turn
                    if (prompt != null) play(prompt)
                    stopTurn.set(false)
                    val text = app.speech.listen(stopTurn, pending != null) { stage ->
                        runOnUiThread {
                            if (isActive) when (stage) {
                                SpeechStage.READY -> {
                                    state = turn.copy(phase = Phase.LISTENING)
                                    buzz(45)
                                }
                                SpeechStage.HEARING -> state = state.copy(hearing = true)
                                SpeechStage.DECODING -> state = CaptureState(Phase.DECODING, "Transcribing")
                            }
                        }
                    }
                    ensureActive()
                    val picture = if (pending==null && plan==null) pictureRequest(text) else null
                    val categoryMatch = if (picture==null && pending == null && plan == null && !locked)
                        Regex("""(?i) (?:in (?:the )?category|under) (.+?)[.!]?$""").find(text) else null
                    if (categoryMatch != null) {
                        label = book.categories.value.find { it.equals(categoryMatch.groupValues[1], true) }
                        if (label == null && categoryMatch.value.contains("category",true)) { problem("Unknown category", "Create it first in Quick Notes."); return@launch }
                    }
                    val command = if (label==null) text else text.take(categoryMatch?.range?.first ?: text.length)
                    var action = withContext(Dispatchers.Default) { Commands.parse(command, pending) }
                    val collection = if (picture==null && pending == null && plan == null) collectionPlan(command) else null
                    // Route only fresh turns. Follow-up dictation and screenshot consent stay local.
                    if (action != Action.Cancel && pending == null && plan == null && picture == null &&
                        collection == null && app.agent.enabled && command.isNotBlank() &&
                        !Commands.explicitCreation(command) && SpokenTime.parse(command) == null &&
                        action !is Action.Screenshot && AgentHarness.candidate(command,action)) {
                        runPlanner(command,book)
                        return@launch
                    }
                    var photoFolder: Album? = null
                    if (collection != null && !collection.shot && locked) {
                        problem("Unlock to edit collections","Try again after unlocking."); return@launch
                    }
                    val taskReminder = if (pending == Kind.TASK && plan == null && action is Action.Save)
                        SpokenTime.parse("add a task $text") else null
                    if (action != Action.Cancel && (pending == null || taskReminder != null)) {
                        pending = null
                        plan = taskReminder ?: SpokenTime.parse(command,plan)
                        val reminder = plan
                        if (reminder != null) {
                            if (reminder.due <= System.currentTimeMillis()) {
                                if (retries++ >= 2 || text.isBlank()) {
                                    problem("Time unclear","Try again with a future time and AM or PM."); return@launch
                                }
                                continue
                            }
                            action = if (reminder.body.isBlank()) Action.Ask(Kind.TASK)
                                else Action.Save(Kind.TASK, reminder.body)
                        } else if (picture!=null) {
                            if (locked) { problem("Unlock to capture","Please unlock your phone."); return@launch }
                            if (!picture.current && (picture.name.isBlank() || picture.name.length>64)) {
                                problem("Folder name unclear","Say a folder name up to 64 characters."); return@launch
                            }
                            photoFolder=if(picture.current) book.recentFolder() else
                                book.folders.value.singleOrNull { it.name.equals(picture.name,true) }
                            if(photoFolder==null && picture.current) {
                                problem("No recent folder","Open a folder in Pictures or say its name.")
                                return@launch
                            }
                            action=Action.Screenshot("")
                        } else if (collection != null) {
                            if (collection.finish) { book.activate(0); buzz(100); break }
                            if (collection.freshNote) {
                                action = Action.Screenshot(collection.body)
                            } else if (collection.create) {
                                if (book.entries.value.any { it.kind == Kind.NOTE && it.text.substringBefore('\n').equals(collection.name,true) }) {
                                    problem("Note already exists","Say switch to note followed by its name."); return@launch
                                }
                                action = Action.Save(Kind.NOTE,collection.name)
                            } else {
                                if (locked) { problem("Unlock to capture","Please unlock your phone."); return@launch }
                                val target = if (collection.name.isBlank()) book.active() else
                                    book.entries.value.singleOrNull { it.kind == Kind.NOTE &&
                                        it.text.substringBefore('\n').trim().trimEnd('.').equals(collection.name,true) }
                                if (target == null && (collection.name.isNotBlank() || !collection.shot || command.contains("same note",true))) {
                                    problem("No unique note","Use the exact title or create a named note first."); return@launch
                                }
                                destination = target?.id
                                if (collection.select) { book.activate(checkNotNull(destination)); buzz(100); break }
                                action = when {
                                    collection.shot -> Action.Screenshot(collection.body)
                                    collection.body.lowercase() in listOf("this","this explanation","this text") -> Action.Ask(Kind.NOTE)
                                    else -> Action.Save(Kind.NOTE,collection.body)
                                }
                            }
                        }
                    }
                    var image: ByteArray? = null
                    if (action is Action.Screenshot) {
                        if (locked) {
                            problem("Unlock to capture", "Try again while your phone is unlocked. Nothing saved.")
                            return@launch
                        }
                        if (!app.preferences.getBoolean("screenshots", false)) {
                            state = CaptureState(Phase.CONSENT, "Allow voice screenshots?",
                                "When you ask, Quick Notes can capture the current screen while unlocked and save it to a note or Pictures on this phone. Turn this off in Settings.")
                            allowScreenshot.await()
                            if (locked) { finish(); return@launch }
                            app.preferences.edit { putBoolean("screenshots", true) }
                        }
                        state = CaptureState(Phase.PREPARING, "Capturing screen…", "")
                        image = captureBehindPanel()
                        if (locked) { finish(); return@launch }
                        android.util.Log.i("QuickNotesFrame", "Frame encoded")
                        if (picture != null) {
                            state = CaptureState(Phase.SAVING, "Saving…")
                            val savedTo=book.saveScreenshot(photoFolder,picture.name.takeUnless { picture.current },image)
                            buzz(100)
                            state = CaptureState(Phase.SAVED,"Saved to $savedTo")
                            delay(2000)
                            break
                        }
                        if (collection == null) destination = book.active()?.id
                        action = Action.Save(Kind.NOTE,action.caption)
                    }
                    when (action) {
                        is Action.Screenshot -> error("Screenshot already handled")
                        Action.Cancel -> {
                            state = CaptureState(Phase.PROMPT, "Cancelled", showMessage = true)
                            play(R.raw.cancelled)
                            delay(1000)
                            break
                        }
                        Action.Clarify -> {
                            if (retries++ >= 1 || (text.isBlank() && pending == null)) {
                                state = CaptureState(Phase.ERROR, "Didn’t catch that",
                                    if (text.isBlank()) "No speech detected. Check microphone access." else "Try again with a note or task.")
                                play(R.raw.nothing)
                                delay(3000)
                                break
                            }
                        }
                        is Action.Ask -> {
                            pending = action.kind
                            retries = 0
                        }
                        is Action.Save -> {
                            state = CaptureState(Phase.SAVING, "Saving…", "")
                            if ((image != null || destination != null) && locked) { finish(); return@launch }
                            val body = action.text.replaceFirstChar { it.titlecase() }
                            val reminder = plan
                            val target = destination
                            if (target != null) book.append(target,body,image)
                            else {
                                val entry = Entry(kind = action.kind, text = body.ifBlank { "Screenshot" },
                                    category = label.orEmpty(), manual = label != null,
                                    due = reminder?.due ?: 0L, repeatDays = reminder?.days ?: 0, alarm = reminder?.alarm ?: false)
                                val id = book.save(entry,image)
                                if (!locked && action.kind == Kind.NOTE) book.activate(id)
                            }
                            if (reminder != null && !Alerts.enabled(app)) {
                                problem("Task saved", "Enable notifications in Quick Notes to receive reminders."); return@launch
                            }
                            val note = action.kind == Kind.NOTE
                            state = CaptureState(Phase.SAVED, if (note) "Note saved" else "To-do added")
                            buzz(100)
                            play(if (note) R.raw.saved_note else R.raw.saved_task)
                            if (reminder != null && !locked) {
                                state = CaptureState(Phase.SAVED, reminderLabel(reminder.due))
                                delay(2200)
                            } else delay(1500)
                            break
                        }
                    }
                }
                dismissPanel()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ScreenFailure) {
                android.util.Log.w("QuickNotesFrame", failure.reason)
                problem(failure.reason, failure.hint)
            } catch (_: LinkageError) {
                problem("Voice engine unavailable", "This device cannot load the offline recognition library.")
            } catch (failure: Exception) {
                android.util.Log.e("QuickNotes","Capture failed: " + failure.javaClass.simpleName)
                if (state.phase == Phase.SAVING) problem("Couldn’t save", "Check available storage and try again.")
                else problem("Couldn’t listen", "Check microphone access and storage. Close other recording apps and try again.")
            }
        }
    }

    private suspend fun runPlanner(command: String, book: Notebook) {
        if (locked) return problem("Unlock to continue","Existing items stay private while locked.")
        if (!AgentHarness.supported(command)) return problem("No changes made","Try a single request.")
        setShowWhenLocked(false)
        state = CaptureState(Phase.DECODING,"Checking request…",showMessage=true)
        val request = app.agent.predict(command)
            ?: return problem("No changes made","Try one clear request with the exact item name.")
        currentCoroutineContext().ensureActive()
        if (locked) return leave()
        if (request.tool == Tool.SEARCH) {
            val matches = book.entries.value.filter { entry ->
                entry.text.contains(request.value,true) || entry.parts.any { it.caption.contains(request.value,true) }
            }
            val summary = matches.take(3).joinToString("\n") { it.text.substringBefore('\n').take(60) }
            state = CaptureState(Phase.SAVED,summary.ifBlank { "No matches" })
            delay(4000)
        } else {
            val preview = AgentHarness.preview(book,request)
                ?: return problem("No changes made","Check the item name and time. Use a unique name.")
            if (request.tool == Tool.RESCHEDULE && !Alerts.enabled(app))
                return problem("Notifications are off","Enable notifications before rescheduling.")
            state = CaptureState(Phase.REVIEW,"Review change",preview.description)
            if (withTimeoutOrNull(30_000) { approved.await() } == null || locked || !app.agent.enabled)
                return leave()
            currentCoroutineContext().ensureActive()
            state = CaptureState(Phase.SAVING,"Saving…")
            preview.apply()
            state = CaptureState(Phase.SAVED,"Change saved")
            buzz(100)
            delay(1500)
        }
        dismissPanel()
    }

    private suspend fun captureBehindPanel(): ByteArray {
        // Keep the window focusable. Only hide our content, then let the empty frame
        // reach the compositor before removing protection from the blank window.
        val content = findViewById<android.view.View>(android.R.id.content)
        val original = content.alpha
        content.alpha = 0f
        capturing = true
        try {
            window.decorView.invalidateOutline()
            delay(100)
            if (locked) throw ScreenFailure("Screen locked", "Unlock and try again.")
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            delay(100)
            if (locked) throw ScreenFailure("Screen locked", "Unlock and try again.")
            return app.screenshot(this)
        } finally {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            capturing = false
            window.decorView.invalidateOutline()
            content.alpha = original
        }
    }

    private fun problem(title: String, detail: String) {
        state = CaptureState(Phase.ERROR, title, detail)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lifecycleScope.launch { delay(7000); dismissPanel() }
    }

    private suspend fun play(resource: Int) {
        if (!app.preferences.getBoolean("spoken", true)) return
        val player = runCatching { MediaPlayer.create(this, resource) }.getOrNull() ?: return
        try {
            withTimeoutOrNull(4000) {
                suspendCancellableCoroutine { continuation ->
                    player.setOnCompletionListener { if (continuation.isActive) continuation.resume(Unit) }
                    player.setOnErrorListener { _, _, _ ->
                        if (continuation.isActive) continuation.resume(Unit)
                        true
                    }
                    player.start()
                }
            }
        } catch (_: IllegalStateException) {
            currentCoroutineContext().ensureActive()
        } finally {
            player.release()
        }
    }

    private fun buzz(millis: Long) {
        getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(
            VibrationEffect.createOneShot(millis, VibrationEffect.DEFAULT_AMPLITUDE)
        )
    }

    private fun dismissPanel() {
        if (closing || isFinishing) return
        closing = true
    }

    private fun leave() {
        // Stop listening immediately. Only the visual dismissal waits for motion.
        conversation?.cancel()
        dismissPanel()
    }

    override fun onPause() {
        if ((conversation != null || closing) && !isFinishing) {
            conversation?.cancel()
            finish()
        }
        super.onPause()
    }
}
