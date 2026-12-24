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
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.WindowInsets
import java.util.function.Consumer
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
    private var blurred by mutableStateOf(false)
    private var capturing = false
    private var spread = 0f
    private var expanded by mutableStateOf(false)
    private var closing by mutableStateOf(false)
    private val blurListener = Consumer<Boolean> { enabled ->
        blurred = enabled
        updateBlur()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun updateBlur() {
        window.decorView.invalidateOutline()
        window.setBackgroundBlurRadius(if (expanded && blurred && !capturing) dp(26).coerceAtMost(100) else 0)
    }

    override fun onDestroy() {
        windowManager.removeCrossWindowBlurEnabledListener(blurListener)
        super.onDestroy()
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startConversation()
        else problem("Microphone is off", "Allow microphone access in Android settings to use voice capture.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Background blur is scoped to the window. Size that window to the panel,
        // never to the display, and keep the area behind it fully undimmed.
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val available = metrics.bounds.width() - insets.left - insets.right - dp(24)
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        window.setLayout(available.coerceIn(1, dp(560)), WindowManager.LayoutParams.WRAP_CONTENT)
        window.attributes = window.attributes.apply { y = dp(12) }
        window.setBackgroundDrawable(GradientDrawable().apply {
            setColor(android.graphics.Color.TRANSPARENT)
            cornerRadius = dp(42).toFloat()
        })
        window.decorView.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                val bounds = islandBounds(androidx.compose.ui.geometry.Size(view.width.toFloat(), view.height.toFloat()),
                    resources.displayMetrics.density, spread)
                outline.setRoundRect(bounds.left.roundToInt(), bounds.top.roundToInt(),
                    bounds.right.roundToInt(), bounds.bottom.roundToInt(), bounds.topLeftCornerRadius.x)
                // Smoothstep keeps the shadow soft at both ends of the motion.
                outline.alpha = if (capturing) 0f else .58f * spread * spread * (3f - 2f * spread)
            }
        }
        windowManager.addCrossWindowBlurEnabledListener(blurListener)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0f)
        window.isNavigationBarContrastEnforced = false
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            NotesTheme {
                BackHandler { leave() }
                CaptureScreen(state, closing = closing, onDismissed = { finish() },
                    onSpread = {
                        spread = it
                        window.decorView.invalidateOutline()
                    },
                    blurred = expanded && blurred, onExpanded = {
                        if (!closing) {
                            expanded = true
                            updateBlur()
                        }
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
                var image: ByteArray? = null
                var retries = 0
                while (isActive) {
                    val question = when (pending) {
                        Kind.NOTE -> "What should I write down?"
                        Kind.TASK -> "What should I add?"
                        null -> if (retries == 0) "I’m listening" else "Note or task?"
                    }
                    val prompt = when (pending) {
                        Kind.NOTE -> R.raw.note
                        Kind.TASK -> R.raw.task
                        null -> if (retries == 0) null else R.raw.choice
                    }
                    state = CaptureState(Phase.PROMPT, question, showQuestion = prompt != null)
                    if (prompt != null) play(prompt)
                    stopTurn.set(false)
                    val text = app.speech.listen(stopTurn, pending != null) { stage ->
                        runOnUiThread {
                            if (isActive) when (stage) {
                                SpeechStage.READY -> {
                                    state = CaptureState(Phase.LISTENING, question, showQuestion = prompt != null)
                                    buzz(45)
                                }
                                SpeechStage.HEARING -> state = state.copy(hearing = true)
                                SpeechStage.DECODING -> state = CaptureState(Phase.DECODING, "Transcribing")
                            }
                        }
                    }
                    ensureActive()
                    var action = withContext(Dispatchers.Default) { Commands.parse(text, pending) }
                    if (action is Action.Screenshot) {
                        if (locked) {
                            problem("Unlock to capture", "Try again while your phone is unlocked. Nothing saved.")
                            return@launch
                        }
                        if (!app.preferences.getBoolean("screenshots", false)) {
                            state = CaptureState(Phase.CONSENT, "Allow voice screenshots?",
                                "When you ask, Quick Notes can capture the current screen while unlocked and attach it to a note on this phone. Turn this off in Settings.")
                            allowScreenshot.await()
                            if (locked) { finish(); return@launch }
                            app.preferences.edit { putBoolean("screenshots", true) }
                        }
                        state = CaptureState(Phase.PREPARING, "Capturing screen…", "")
                        image = captureBehindPanel()
                        if (locked) { finish(); return@launch }
                        android.util.Log.i("QuickNotesFrame", "Frame encoded")
                        action = if (action.caption.isBlank()) Action.Ask(Kind.NOTE)
                            else Action.Save(Kind.NOTE, action.caption)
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
                            if (image != null && locked) { finish(); return@launch }
                            app.notebook.save(Entry(kind = action.kind, text = action.text.replaceFirstChar { it.titlecase() }), image)
                            val note = action.kind == Kind.NOTE
                            state = CaptureState(Phase.SAVED, if (note) "Note saved" else "To-do added")
                            buzz(100)
                            play(if (note) R.raw.saved_note else R.raw.saved_task)
                            delay(550)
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
            } catch (_: Exception) {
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
            updateBlur()
            delay(100)
            if (locked) throw ScreenFailure("Screen locked", "Unlock and try again.")
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            delay(100)
            if (locked) throw ScreenFailure("Screen locked", "Unlock and try again.")
            return app.screenshot(this)
        } finally {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            capturing = false
            updateBlur()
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
        expanded = false
        updateBlur()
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
