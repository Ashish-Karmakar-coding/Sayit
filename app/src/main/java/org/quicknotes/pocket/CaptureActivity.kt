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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

enum class Phase { CONSENT, PREPARING, PROMPT, LISTENING, DECODING, SAVING, SAVED, ERROR }
data class CaptureState(
    val phase: Phase = Phase.PREPARING,
    val title: String = "Getting ready…",
    val detail: String = "",
    val showQuestion: Boolean = false,
    val hearing: Boolean = false
)

class CaptureActivity : ComponentActivity() {
    private val app get() = application as QuickNotes
    private val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private var state by mutableStateOf(CaptureState())
    private var conversation: Job? = null
    private val stopTurn = AtomicBoolean()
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
        window.setLayout(available.coerceIn(1, dp(560)), WindowManager.LayoutParams.WRAP_CONTENT)
        window.attributes = window.attributes.apply { y = dp(12) }
        window.setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
        window.setBackgroundBlurRadius(0)
        window.decorView.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                val bounds = islandBounds(androidx.compose.ui.geometry.Size(view.width.toFloat(), view.height.toFloat()),
                    resources.displayMetrics.density, spread, pop)
                outline.setRoundRect(bounds.left.roundToInt(), bounds.top.roundToInt(),
                    bounds.right.roundToInt(), bounds.bottom.roundToInt(), bounds.topLeftCornerRadius.x)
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
                CaptureScreen(state, closing = closing, onDismissed = { finish() }, level = { app.speech.level },
                    onMotion = { scale, width ->
                        pop = scale.coerceAtLeast(0f)
                        spread = width
                        window.decorView.invalidateOutline()
                    }, cancel = ::leave, done = {
                    if (!closing) {
                        if (state.phase == Phase.CONSENT) allowScreenshot.complete(Unit) else stopTurn.set(true)
                    }
                })
            }
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!started) {
            started = true
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startConversation()
            } else if (locked) {
                problem("Unlock to get started", "Tap the mic in Quick Notes once while unlocked to allow recording.")
            } else {
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun startConversation() {
        conversation = lifecycleScope.launch {
            try {
                app.speech.prepare()
                var pending: Kind? = null
                val book = app.notebook
                book.load()
                var plan: ReminderPlan? = null
                var destination: Long? = null
                var label: String? = null
                var retries = 0
                while (isActive) {
                    val question = if (plan != null) "What time? Say a time with AM or PM." else when (pending) {
                        Kind.NOTE -> "What should I write down?"
                        Kind.TASK -> "What should I add?"
                        null -> if (retries == 0) "I’m listening" else "Note or task?"
                    }
                    val prompt = if (plan!=null) null else when (pending) {
                        Kind.NOTE -> R.raw.note
                        Kind.TASK -> R.raw.task
                        null -> if (retries == 0) null else R.raw.choice
                    }
                    state = CaptureState(Phase.PROMPT, question, showQuestion = prompt != null || plan != null)
                    if (prompt != null) play(prompt)
                    stopTurn.set(false)
                    val text = app.speech.listen(stopTurn, pending != null) { stage ->
                        runOnUiThread {
                            if (isActive) when (stage) {
                                SpeechStage.READY -> {
                                    state = CaptureState(Phase.LISTENING, question, showQuestion = prompt != null || plan != null)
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
                    var photoFolder: Album? = null
                    if (collection != null && !collection.shot && locked) {
                        problem("Unlock to edit collections","Try again after unlocking."); return@launch
                    }
                    if (action != Action.Cancel && pending == null) {
                        plan = SpokenTime.parse(command,plan)
                        val reminder = plan
                        if (reminder != null) {
                            if (reminder.due <= System.currentTimeMillis()) {
                                if (retries++ >= 2 || text.isBlank()) {
                                    problem("Time unclear","Try again with a future time and AM or PM."); return@launch
                                }
                                continue
                            }
                            action = Action.Save(Kind.TASK, reminder.body)
                        } else if (picture!=null) {
                            if (locked) { problem("Unlock to capture","Please unlock your phone."); return@launch }
                            if (!picture.current && (picture.name.isBlank() || picture.name.length>64)) {
                                problem("Folder name unclear","Say a folder name up to 64 characters."); return@launch
                            }
                            photoFolder=if(picture.current) book.recentFolder() else
                                book.folders.value.singleOrNull { it.name.equals(picture.name,true) }
                            if(photoFolder==null && !picture.create) {
                                if(picture.current) problem("No recent folder","Open a folder in Pictures or say its name.")
                                else problem("Folder not found","Say “Take a screenshot and create a folder named …”")
                                return@launch
                            }
                            action=Action.Screenshot("")
                        } else if (collection != null) {
                            if (collection.finish) { book.activate(0); buzz(100); break }
                            if (collection.create) {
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
                            val savedTo=book.saveScreenshot(photoFolder,picture.name.takeIf { picture.create },image)
                            buzz(100)
                            state = CaptureState(Phase.SAVED,"Saved to $savedTo",showQuestion=true)
                            delay(950)
                            break
                        }
                        if (collection == null) destination = book.active()?.id
                        action = Action.Save(Kind.NOTE,action.caption)
                    }
                    when (action) {
                        is Action.Screenshot -> error("Screenshot already handled")
                        Action.Cancel -> {
                            state = CaptureState(Phase.PROMPT, "Cancelled")
                            play(R.raw.cancelled)
                            break
                        }
                        Action.Clarify -> {
                            if (retries++ >= 1 || (text.isBlank() && pending == null)) {
                                state = CaptureState(Phase.ERROR, "Didn’t catch that",
                                    if (text.isBlank()) "No speech detected. Check microphone access." else "Try again with a note or task.")
                                play(R.raw.nothing)
                                delay(1200)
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
                                state = CaptureState(Phase.SAVED, reminderLabel(reminder.due), showQuestion=true)
                                delay(1500)
                            } else delay(550)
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
