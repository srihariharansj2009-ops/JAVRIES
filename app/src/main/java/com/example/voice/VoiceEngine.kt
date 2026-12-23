package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.sin

class VoiceEngine(
    private val context: Context,
    private val onTranscript: (String) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val tag = "VoiceEngine"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null
    private var ttsReady = false
    private var continuousMode = true
    private var isListening = false
    private var isSpeaking = false
    private var destroyed = false
    private var isPaused = false
    private var consecutiveErrorCount = 0
    private var activeLanguageCode = "EN" // English-only mode
    private var lastAppliedVoiceKey = ""
    private var speakWavePhase = 0f
    // Deep, resonant, commanding baritone cadence matching the JAVRIES voice clip
    private var speechPitch = 0.64f
    private var speechRate = 0.90f

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _ttsAvailable = MutableStateFlow(false)
    val ttsAvailable: StateFlow<Boolean> = _ttsAvailable.asStateFlow()

    private val restartRunnable = Runnable {
        if (!destroyed && !isPaused && continuousMode && !isSpeaking && !isListening) {
            startListeningInternal()
        }
    }

    private val speakingWaveRunnable = object : Runnable {
        override fun run() {
            if (isSpeaking && !destroyed) {
                speakWavePhase += 0.42f
                val level = (0.45f + 0.35f * sin(speakWavePhase) + 0.15f * sin(speakWavePhase * 2.3f))
                    .coerceIn(0.15f, 1f)
                _amplitude.value = level
                mainHandler.postDelayed(this, 60L)
            }
        }
    }

    init {
        initTts()
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    _ttsAvailable.value = true
                    applyPreferredVoice(activeLanguageCode)
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            mainHandler.post {
                                isSpeaking = true
                                onSpeakingChanged(true)
                                mainHandler.removeCallbacks(speakingWaveRunnable)
                                mainHandler.post(speakingWaveRunnable)
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                finishSpeaking()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                finishSpeaking()
                            }
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            mainHandler.post {
                                finishSpeaking()
                            }
                        }
                    })
                } else {
                    Log.w(tag, "TTS init returned status $status")
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to initialize TTS", e)
        }
    }

    private fun finishSpeaking(scheduleMicRestart: Boolean = true) {
        isSpeaking = false
        _amplitude.value = 0f
        onSpeakingChanged(false)
        mainHandler.removeCallbacks(speakingWaveRunnable)
        if (scheduleMicRestart && continuousMode && !isPaused && !destroyed) {
            scheduleRestart(350L)
        }
    }

    fun setLanguage(@Suppress("UNUSED_PARAMETER") code: String) {
        activeLanguageCode = "EN"
        if (ttsReady) {
            applyPreferredVoice("EN")
        }
    }

    fun setContinuousMode(enabled: Boolean) {
        continuousMode = enabled
        if (!enabled) {
            mainHandler.removeCallbacks(restartRunnable)
        } else if (!isSpeaking && !isListening) {
            scheduleRestart(250L)
        }
    }

    fun setVoiceTuning(pitch: Float, rate: Float) {
        speechPitch = pitch.coerceIn(0.60f, 1.35f)
        speechRate = rate.coerceIn(0.70f, 1.40f)
        tts?.setPitch(speechPitch)
        tts?.setSpeechRate(speechRate)
    }

    fun setVoiceProfile(profile: String) {
        when (profile.uppercase()) {
            "DEEP", "DOOM" -> setVoiceTuning(0.64f, 0.90f)
            "FAST" -> setVoiceTuning(0.84f, 1.12f)
            else -> setVoiceTuning(0.90f, 0.98f)
        }
    }

    fun playRawClip(resId: Int, onComplete: (() -> Unit)? = null) {
        if (destroyed) return
        mainHandler.post {
            stopListening()
            stopMediaPlayerInternal()
            tts?.stop()
            try {
                val player = MediaPlayer.create(context.applicationContext, resId) ?: run {
                    onComplete?.invoke()
                    return@post
                }
                mediaPlayer = player
                isSpeaking = true
                onSpeakingChanged(true)
                mainHandler.removeCallbacks(speakingWaveRunnable)
                mainHandler.post(speakingWaveRunnable)
                player.setOnCompletionListener {
                    stopMediaPlayerInternal()
                    // Avoid starting the mic right before a chained TTS reply runs
                    finishSpeaking(scheduleMicRestart = onComplete == null)
                    onComplete?.invoke()
                }
                player.setOnErrorListener { _, _, _ ->
                    stopMediaPlayerInternal()
                    finishSpeaking(scheduleMicRestart = onComplete == null)
                    onComplete?.invoke()
                    true
                }
                player.start()
            } catch (e: Exception) {
                Log.e(tag, "Failed to play raw voice clip", e)
                stopMediaPlayerInternal()
                finishSpeaking(scheduleMicRestart = onComplete == null)
                onComplete?.invoke()
            }
        }
    }

    private fun stopMediaPlayerInternal() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    private fun applyPreferredVoice(@Suppress("UNUSED_PARAMETER") langCode: String) {
        val engine = tts ?: return
        val voiceKey = "EN:$speechPitch:$speechRate"
        if (voiceKey == lastAppliedVoiceKey) return

        val locale = Locale.US
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.ENGLISH)
        }

        // Prefer a deep commanding male English voice matching the uploaded JAVRIES clip.
        try {
            val voices = engine.voices.orEmpty()
            val match = voices.firstOrNull { v ->
                val name = v.name.lowercase()
                v.locale.language == "en" &&
                    (name.contains("male") || name.contains("iom") || name.contains("enc") ||
                        name.contains("rishi") || name.contains("daniel") || name.contains("sfg") ||
                        name.contains("iol") || name.contains("en-us-x-tpd"))
            } ?: voices.firstOrNull { v -> v.locale.language == "en" && !v.isNetworkConnectionRequired }
            if (match != null) {
                engine.voice = match
            }
        } catch (e: Exception) {
            Log.w(tag, "Voice preference selection skipped", e)
        }

        engine.setPitch(speechPitch)
        engine.setSpeechRate(speechRate)
        lastAppliedVoiceKey = voiceKey
    }

    fun speak(text: String, @Suppress("UNUSED_PARAMETER") languageCode: String = "EN") {
        if (destroyed) return
        val cleaned = sanitizeForSpeech(text)
        if (cleaned.isEmpty()) {
            if (continuousMode && !isPaused && !isSpeaking && !isListening) {
                scheduleRestart(350L)
            }
            return
        }
        mainHandler.post {
            if (destroyed) return@post
            stopListening()
            stopMediaPlayerInternal()
            val engine = tts
            if (engine == null || !ttsReady) {
                Log.w(tag, "TTS not ready yet; skipping utterance and resuming mic")
                finishSpeaking(scheduleMicRestart = true)
                return@post
            }
            try {
                applyPreferredVoice("EN")
                isSpeaking = true
                onSpeakingChanged(true)
                mainHandler.removeCallbacks(speakingWaveRunnable)
                mainHandler.post(speakingWaveRunnable)
                val utteranceId = "javries_${System.nanoTime()}"
                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                }
                val result = engine.speak(cleaned, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                if (result == TextToSpeech.ERROR) {
                    Log.w(tag, "TTS speak() returned ERROR; resuming mic")
                    finishSpeaking(scheduleMicRestart = true)
                }
            } catch (e: Exception) {
                Log.e(tag, "TTS speak() failed", e)
                finishSpeaking(scheduleMicRestart = true)
            }
        }
    }

    private fun sanitizeForSpeech(raw: String): String {
        val withoutFences = raw.replace(Regex("```[\\s\\S]*?```"), " Code block is shown on screen. ")
        val withoutInlineCode = withoutFences.replace(Regex("`([^`]*)`"), "$1")
        val withoutMarkdown = withoutInlineCode
            .replace(Regex("[*_#>~]+"), " ")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace("•", ", ")
            .replace("—", ", ")
            .replace("–", ", ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (withoutMarkdown.length > 420) {
            val cut = withoutMarkdown.substring(0, 420)
            val lastStop = maxOf(cut.lastIndexOf('.'), cut.lastIndexOf('!'), cut.lastIndexOf('?'))
            if (lastStop > 180) cut.substring(0, lastStop + 1) else "$cut."
        } else {
            withoutMarkdown
        }
    }

    fun pause() {
        isPaused = true
        mainHandler.post {
            mainHandler.removeCallbacks(restartRunnable)
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            isListening = false
            _partialText.value = ""
            onListeningChanged(false)
        }
    }

    fun resume(hasMicPermission: Boolean) {
        isPaused = false
        if (hasMicPermission && continuousMode && !isSpeaking && !isListening && !destroyed) {
            scheduleRestart(400L)
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            stopMediaPlayerInternal()
            tts?.stop()
            isSpeaking = false
            _amplitude.value = 0f
            onSpeakingChanged(false)
            mainHandler.removeCallbacks(speakingWaveRunnable)
        }
    }

    fun startListening() {
        mainHandler.post {
            if (isSpeaking) {
                stopSpeaking()
            }
            startListeningInternal()
        }
    }

    fun stopListening() {
        mainHandler.post {
            mainHandler.removeCallbacks(restartRunnable)
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            isListening = false
            _partialText.value = ""
            onListeningChanged(false)
        }
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        if (destroyed) return null
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Speech recognition service unavailable on this device.")
            return null
        }
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        consecutiveErrorCount = 0
                        isListening = true
                        onListeningChanged(true)
                    }

                    override fun onBeginningOfSpeech() {
                        _amplitude.value = 0.28f
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                        _amplitude.value = normalized
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        isListening = false
                        _amplitude.value = 0f
                        onListeningChanged(false)
                    }

                    override fun onError(error: Int) {
                        mainHandler.post {
                            isListening = false
                            _amplitude.value = 0f
                            _partialText.value = ""
                            onListeningChanged(false)
                            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                                onError("Microphone permission is required for hands-free voice control.")
                                return@post
                            }
                            if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            ) {
                                consecutiveErrorCount = 0
                                if (continuousMode && !isPaused && !isSpeaking && !destroyed) {
                                    scheduleRestart(300L)
                                }
                                return@post
                            }
                            consecutiveErrorCount++
                            // Recreate recognizer cleanly if Android leaves it wedged in BUSY/CLIENT state.
                            if (consecutiveErrorCount >= 3 || error == SpeechRecognizer.ERROR_CLIENT) {
                                try {
                                    speechRecognizer?.destroy()
                                } catch (_: Exception) {
                                }
                                speechRecognizer = null
                                consecutiveErrorCount = 0
                            }
                            val delayMs = when (error) {
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                                SpeechRecognizer.ERROR_AUDIO -> 1_200L
                                SpeechRecognizer.ERROR_NETWORK,
                                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1_500L
                                else -> 800L
                            }
                            if (continuousMode && !isPaused && !isSpeaking && !destroyed) {
                                scheduleRestart(delayMs)
                            }
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        mainHandler.post {
                            consecutiveErrorCount = 0
                            isListening = false
                            _amplitude.value = 0f
                            _partialText.value = ""
                            onListeningChanged(false)
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val spoken = matches?.firstOrNull()?.trim().orEmpty()
                            if (spoken.isNotEmpty()) {
                                onTranscript(spoken)
                            }
                            // Always keep zero-touch hands-free loop alive after processing every utterance.
                            if (continuousMode && !isPaused && !isSpeaking && !destroyed) {
                                scheduleRestart(650L)
                            }
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        _partialText.value = partial
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
            }
        }
        return speechRecognizer
    }

    private fun startListeningInternal() {
        if (destroyed || isPaused || isSpeaking) return
        val recognizer = ensureRecognizer() ?: return
        try {
            val localeTag = "en-US"
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(tag, "startListening failed", e)
            isListening = false
            onListeningChanged(false)
            if (continuousMode && !destroyed) {
                scheduleRestart(1500L)
            }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    fun release() {
        destroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        stopMediaPlayerInternal()
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
    }
}
