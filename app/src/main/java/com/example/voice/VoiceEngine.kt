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
    private var activeLanguageCode = "EN" // "EN" or "TA"
    private var speakWavePhase = 0f
    // Tuned deep, calm, resonant baritone cadence matching the uploaded JAVRIES voice clips
    private var speechPitch = 0.68f
    private var speechRate = 0.88f

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _ttsAvailable = MutableStateFlow(false)
    val ttsAvailable: StateFlow<Boolean> = _ttsAvailable.asStateFlow()

    private val restartRunnable = Runnable {
        if (!destroyed && continuousMode && !isSpeaking && !isListening) {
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

    private fun finishSpeaking() {
        isSpeaking = false
        _amplitude.value = 0f
        onSpeakingChanged(false)
        mainHandler.removeCallbacks(speakingWaveRunnable)
        if (continuousMode && !destroyed) {
            scheduleRestart(350L)
        }
    }

    fun setLanguage(code: String) {
        activeLanguageCode = if (code.equals("TA", ignoreCase = true)) "TA" else "EN"
        if (ttsReady) {
            applyPreferredVoice(activeLanguageCode)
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
            "DEEP", "DOOM" -> setVoiceTuning(0.68f, 0.88f)
            "FAST" -> setVoiceTuning(0.84f, 1.12f)
            else -> setVoiceTuning(0.90f, 0.98f)
        }
    }

    fun playRawClip(resId: Int, onComplete: () -> Unit = {}) {
        if (destroyed) return
        mainHandler.post {
            stopListening()
            stopMediaPlayerInternal()
            tts?.stop()
            try {
                val player = MediaPlayer.create(context.applicationContext, resId) ?: run {
                    onComplete()
                    return@post
                }
                mediaPlayer = player
                isSpeaking = true
                onSpeakingChanged(true)
                mainHandler.removeCallbacks(speakingWaveRunnable)
                mainHandler.post(speakingWaveRunnable)
                player.setOnCompletionListener {
                    stopMediaPlayerInternal()
                    finishSpeaking()
                    onComplete()
                }
                player.setOnErrorListener { _, _, _ ->
                    stopMediaPlayerInternal()
                    finishSpeaking()
                    onComplete()
                    true
                }
                player.start()
            } catch (e: Exception) {
                Log.e(tag, "Failed to play raw voice clip", e)
                stopMediaPlayerInternal()
                finishSpeaking()
                onComplete()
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

    private fun applyPreferredVoice(langCode: String) {
        val engine = tts ?: return
        val locale = if (langCode == "TA") Locale.forLanguageTag("ta-IN") else Locale.forLanguageTag("en-IN")
        val fallbackLocale = if (langCode == "TA") Locale.forLanguageTag("en-IN") else Locale.US

        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(fallbackLocale)
        }

        // Prefer a natural male voice for JAVRIES when present on the device.
        try {
            val voices = engine.voices.orEmpty()
            val match = voices.firstOrNull { v ->
                val name = v.name.lowercase()
                v.locale.language == locale.language &&
                    (name.contains("male") || name.contains("iom") || name.contains("enc") ||
                        name.contains("rishi") || name.contains("daniel") || name.contains("sfg"))
            } ?: voices.firstOrNull { v -> v.locale.language == locale.language && !v.isNetworkConnectionRequired }
            if (match != null) {
                engine.voice = match
            }
        } catch (e: Exception) {
            Log.w(tag, "Voice preference selection skipped", e)
        }

        engine.setPitch(speechPitch)
        engine.setSpeechRate(speechRate)
    }

    fun speak(text: String, languageCode: String = activeLanguageCode) {
        if (destroyed || text.isBlank()) return
        mainHandler.post {
            stopListening()
            val cleanText = text
                .replace("**", "")
                .replace("*", "")
                .replace("`", "")
                .replace("#", "")
                .trim()
            if (!ttsReady) {
                Log.w(tag, "TTS not ready yet for speech output")
                return@post
            }
            applyPreferredVoice(languageCode)
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "javries_${System.currentTimeMillis()}")
            }
            tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, "javries_${System.currentTimeMillis()}")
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
                        isListening = false
                        _amplitude.value = 0f
                        _partialText.value = ""
                        onListeningChanged(false)
                        val delayMs = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 450L
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1100L
                            SpeechRecognizer.ERROR_AUDIO -> 1500L
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                onError("Microphone permission is required for hands-free voice control.")
                                return
                            }
                            else -> 1200L
                        }
                        if (continuousMode && !isSpeaking && !destroyed) {
                            scheduleRestart(delayMs)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        isListening = false
                        _amplitude.value = 0f
                        _partialText.value = ""
                        onListeningChanged(false)
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spoken = matches?.firstOrNull()?.trim().orEmpty()
                        if (spoken.isNotEmpty()) {
                            onTranscript(spoken)
                        } else if (continuousMode && !isSpeaking && !destroyed) {
                            scheduleRestart(450L)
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
        if (destroyed || isSpeaking) return
        val recognizer = ensureRecognizer() ?: return
        try {
            val localeTag = if (activeLanguageCode == "TA") "ta-IN" else "en-IN"
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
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
