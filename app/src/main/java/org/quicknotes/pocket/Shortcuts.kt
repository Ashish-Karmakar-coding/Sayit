package org.quicknotes.pocket

import android.content.Intent
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.service.quicksettings.TileService
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

class VolumeChord {
    private var first = 0
    private var downAt = 0L
    fun reset() { first = 0 }

    fun press(key: Int, action: Int, time: Long, repeats: Int): Boolean {
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (action == KeyEvent.ACTION_UP) {
            reset()
            return false
        }
        if (action != KeyEvent.ACTION_DOWN || repeats > 0) return false
        val together = first != 0 && first != key && time - downAt in 0L..400L
        first = if (together) 0 else key
        downAt = time
        return together
    }
}

fun Context.captureIntent() = Intent(this, CaptureActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)

class CaptureTile : TileService() {
    override fun onClick() {
        super.onClick()
        val action = PendingIntentActivityWrapper(this, 0, captureIntent(), 0, false)
        TileServiceCompat.startActivityAndCollapse(this, action)
    }
}

class QuickAssistant : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
    }

    override fun onLaunchVoiceAssistFromKeyguard() = startActivity(captureIntent())
}

class AssistantSessions : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        object : VoiceInteractionSession(this) {
            override fun onPrepareShow(args: Bundle?, showFlags: Int) {
                setUiEnabled(false)
            }

            override fun onShow(args: Bundle?, showFlags: Int) {
                startAssistantActivity(captureIntent())
                hide()
            }
        }
}

/** Android requires an assistant to declare a recognition service. Use the same offline engine. */
class EnglishRecognition : RecognitionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recording: Job? = null
    private var stop = AtomicBoolean()

    override fun onStartListening(recognizerIntent: Intent, listener: Callback) {
        val end = AtomicBoolean()
        stop = end
        recording = scope.launch {
            try {
                val text = (application as QuickNotes).speech.listen(end, true) { stage ->
                    when (stage) {
                        SpeechStage.READY -> listener.readyForSpeech(Bundle())
                        SpeechStage.HEARING -> listener.beginningOfSpeech()
                        SpeechStage.DECODING -> listener.endOfSpeech()
                    }
                }
                if (text.isEmpty()) listener.error(SpeechRecognizer.ERROR_NO_MATCH)
                else listener.results(Bundle().apply {
                    putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
                })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                runCatching { listener.error(SpeechRecognizer.ERROR_AUDIO) }
            }
        }
    }

    override fun onStopListening(listener: Callback) { stop.set(true) }
    override fun onCancel(listener: Callback) { recording?.cancel() }
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
