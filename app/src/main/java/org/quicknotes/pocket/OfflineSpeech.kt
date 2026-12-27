package org.quicknotes.pocket

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

enum class SpeechStage { READY, HEARING, DECODING }

interface SpeechInput {
    val level: Float get() = 0f
    suspend fun listen(finish: AtomicBoolean, dictation: Boolean, update: (SpeechStage) -> Unit): String
}

private const val RATE = 16_000
private const val FRAME = 512

// One reading per 32 ms audio frame. Compress the range, with a fast attack
// and slower decay so quiet syllables show up without individual peaks flashing.
internal fun meterLevel(frame:FloatArray, previous:Float):Float {
    if(frame.isEmpty()) return 0f
    var power=0f
    for(sample in frame) power+=sample*sample
    val rms=kotlin.math.sqrt(power/frame.size)
    val target=kotlin.math.sqrt(((rms-.002f)/.12f).coerceIn(0f,1f))
    return previous+(target-previous)*(if(target>previous) .62f else .19f)
}

/** Each spoken turn owns its decoder. Silence never loads Whisper. */
class OfflineSpeech(private val context: Context) : SpeechInput {
    @Volatile override var level=0f
        private set
    private val microphone = Mutex()
    private fun openRecognizer(): OfflineRecognizer {
        val whisper = OfflineWhisperModelConfig(
            encoder = "base.en-encoder.int8.onnx",
            decoder = "base.en-decoder.int8.onnx",
            language = "en", task = "transcribe", tailPaddings = -1
        )
        val config = OfflineModelConfig(whisper = whisper, tokens = "base.en-tokens.txt", numThreads = 3)
        return OfflineRecognizer(context.assets, OfflineRecognizerConfig(modelConfig = config))
    }

    override suspend fun listen(
        finish: AtomicBoolean, dictation: Boolean, update: (SpeechStage) -> Unit
    ): String = withContext(Dispatchers.IO) {
        microphone.withLock {
            val config = SileroVadModelConfig(
                model = "silero_vad.onnx", threshold = .4f, windowSize = FRAME,
                minSilenceDuration = if (dictation) 1.55f else .85f,
                minSpeechDuration = .15f, maxSpeechDuration = 48f
            )
            val vad = Vad(context.assets, VadModelConfig(sileroVadModelConfig = config))
            val audio = FloatArray(RATE * 46)
            var count = 0
            var hearing = false
            var firstSpeech = 0
            try {
                ensureActive()
                check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                val channel = AudioFormat.CHANNEL_IN_MONO
                val format = AudioFormat.ENCODING_PCM_16BIT
                val min = AudioRecord.getMinBufferSize(RATE, channel, format)
                check(min > 0)
                val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, channel,
                    format, maxOf(min, RATE))
                try {
                    recorder.startRecording()
                    check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    update(SpeechStage.READY)
                    val samples = ShortArray(FRAME)
                    val frame = FloatArray(FRAME)
                    while (!finish.get() && count + FRAME <= audio.size) {
                        ensureActive()
                        val n = recorder.read(samples, 0, FRAME, AudioRecord.READ_BLOCKING)
                        check(n > 0)
                        for (i in 0 until n) frame[i] = samples[i] / 32768f
                        if (n < FRAME) frame.fill(0f, n)
                        level=meterLevel(frame,level)
                        frame.copyInto(audio, count)
                        count += FRAME
                        vad.acceptWaveform(frame)
                        if (!hearing && (vad.isSpeechDetected() || !vad.empty())) {
                            hearing = true
                            // Preserve the initial consonant before the detector committed to speech.
                            firstSpeech = (count - RATE).coerceAtLeast(0)
                            update(SpeechStage.HEARING)
                        }
                        if (!vad.empty() || (!hearing && count >= RATE * 8)) break
                    }
                } finally {
                    level=0f
                    recorder.release()
                }
            } finally {
                vad.release()
            }

            // Whisper can produce words on silence. Never decode a turn with no detected speech.
            if (!hearing) return@withLock ""
            ensureActive()
            update(SpeechStage.DECODING)
            val model = openRecognizer()
            try {
                val text = mutableListOf<String>()
                var start = firstSpeech
                while (start < count) {
                    ensureActive()
                    // Whisper has a 30 second window. Prefer a quiet frame when splitting long notes.
                    val end = if (count - start <= 27 * RATE) count else {
                        (start + 20 * RATE..start + 25 * RATE step FRAME).minBy { index ->
                            var energy = 0f
                            for (j in index until index + FRAME) energy += abs(audio[j])
                            energy
                        } + FRAME / 2
                    }
                    val clip = audio.copyOfRange(start, end)
                    val gain = (.85f / clip.maxOf { abs(it) }).coerceAtMost(8f)
                    for (i in clip.indices) clip[i] *= gain
                    val stream = model.createStream()
                    try {
                        stream.acceptWaveform(clip, RATE)
                        model.decode(stream)
                        text += model.getResult(stream).text.trim()
                    } finally {
                        stream.release()
                    }
                    start = end
                }
                text.joinToString(" ").trim()
            } finally {
                // Free native weights after every turn, even on cancellation or decode failure.
                model.release()
            }
        }
    }
}
