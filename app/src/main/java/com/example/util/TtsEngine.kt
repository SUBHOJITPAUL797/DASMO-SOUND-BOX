package com.example.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.domain.parser.IndianNumberFormatter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

data class VoiceOption(
    val name: String,
    val displayName: String,
    val language: String,
    val isNetwork: Boolean
)

data class TonePreset(
    val id: String,
    val title: String,
    val description: String,
    val pitch: Float,
    val speed: Float
)

enum class TtsInitState {
    UNINITIALIZED,
    INITIALIZING,
    READY,
    FAILED,
    SHUTDOWN
}

class TtsEngine(private val context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    @Volatile
    var currentInitState: TtsInitState = TtsInitState.UNINITIALIZED
        private set
    @Volatile private var isInitialized = false
    private val initLock = Any()
    private val initDeferredRef = AtomicReference<CompletableDeferred<Boolean>>(CompletableDeferred())

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val sessionLock = Any()
    private val activeSessions = AtomicInteger(0)
    private val sessionGeneration = AtomicInteger(0)
    private val activeCompletionRef = AtomicReference<CompletableDeferred<Unit>?>(null)
    @Volatile private var originalStreamVolume: Int = -1
    private var pendingLanguage: Locale? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    @Volatile private var cachedLanguageTag: String? = null
    @Volatile private var cachedRate: Float? = null
    @Volatile private var cachedPitch: Float? = null
    @Volatile private var cachedVoiceName: String? = null

    init {
        ensureInitialized()
    }

    companion object {
        private const val TAG = "TtsEngine"
        val TONE_PRESETS = listOf(
            TonePreset("DEEP_WARM", "Deep & Warm", "Relaxed bass tone for natural announcement", pitch = 0.75f, speed = 0.95f),
            TonePreset("NATURAL_SOFT", "Soft & Natural", "Gentle human-like vocal profile", pitch = 0.9f, speed = 0.95f),
            TonePreset("STANDARD_STUDIO", "Standard Studio", "Default clear soundbox voice", pitch = 1.0f, speed = 1.0f),
            TonePreset("BRIGHT_CLEAR", "Bright & Crisp", "High clarity for noisy shop environments", pitch = 1.15f, speed = 1.0f),
            TonePreset("HIGH_ENERGETIC", "Energetic High", "Distinct high-pitch prompt", pitch = 1.35f, speed = 1.05f)
        )
    }

    private fun setInitStateLocked(newState: TtsInitState) {
        currentInitState = newState
        isInitialized = (newState == TtsInitState.READY)
    }

    fun ensureInitialized() {
        synchronized(initLock) {
            if (tts == null && currentInitState != TtsInitState.INITIALIZING) {
                val currentDeferred = initDeferredRef.get()
                if (currentDeferred.isCompleted) {
                    initDeferredRef.set(CompletableDeferred())
                }
                setInitStateLocked(TtsInitState.INITIALIZING)
                try {
                    tts = TextToSpeech(context.applicationContext, this)
                } catch (e: Exception) {
                    Log.e(TAG, "Error initializing TextToSpeech: ${e.message}")
                    setInitStateLocked(TtsInitState.FAILED)
                    initDeferredRef.get().complete(false)
                }
            }
        }
    }

    fun reinitialize() {
        synchronized(initLock) {
            try {
                setInitStateLocked(TtsInitState.UNINITIALIZED)
                tts?.shutdown()
            } catch (e: Exception) {
                Log.w(TAG, "Error shutting down previous TTS: ${e.message}")
            } finally {
                tts = null
                clearCachedSettings()
                initDeferredRef.set(CompletableDeferred())
                ensureInitialized()
            }
        }
    }

    override fun onInit(status: Int) {
        synchronized(initLock) {
            if (currentInitState == TtsInitState.SHUTDOWN || tts == null) {
                Log.d(TAG, "Ignoring late TTS onInit callback in state $currentInitState")
                return
            }
            if (status == TextToSpeech.SUCCESS) {
                setInitStateLocked(TtsInitState.READY)
                try {
                    pendingLanguage?.let { setLanguage(it) } ?: run { setLanguage("en-IN") }
                } catch (e: Exception) {
                    Log.w(TAG, "Error setting language onInit: ${e.message}")
                }
                initDeferredRef.get().complete(true)
            } else {
                setInitStateLocked(TtsInitState.FAILED)
                Log.e(TAG, "TTS onInit failed with status: $status")
                try {
                    tts?.shutdown()
                } catch (e: Exception) {
                    // Ignore cleanup error on failed init
                }
                tts = null
                initDeferredRef.get().complete(false)
            }
        }
    }

    suspend fun awaitInitialization(timeoutMs: Long = 3000L): Boolean {
        ensureInitialized()
        if (currentInitState == TtsInitState.READY) return true
        val deferred = initDeferredRef.get()
        return withTimeoutOrNull(timeoutMs) {
            deferred.await()
        } ?: (currentInitState == TtsInitState.READY)
    }

    fun preWarm(language: String? = null, rate: Float? = null, pitch: Float? = null, voiceName: String? = null) {
        ensureInitialized()
        if (isInitialized) {
            language?.let { setLanguage(it) }
            rate?.let { setSpeechRate(it) }
            pitch?.let { setPitch(it) }
            if (!voiceName.isNullOrBlank()) setVoiceByName(voiceName)
        }
    }

    fun setLanguage(languageCode: String): Boolean {
        val locale = Locale.forLanguageTag(languageCode)
        return setLanguage(locale)
    }

    fun setLanguage(locale: Locale): Boolean {
        val targetTag = locale.toLanguageTag()
        if (cachedLanguageTag == targetTag && isInitialized) {
            return true
        }

        pendingLanguage = locale
        ensureInitialized()
        if (!isInitialized) return false

        return try {
            val t = tts ?: return false
            val res1 = t.setLanguage(locale)
            if (res1 >= TextToSpeech.LANG_AVAILABLE) {
                cachedLanguageTag = targetTag
                return true
            }

            val baseLocale = Locale.forLanguageTag(locale.language)
            val res2 = t.setLanguage(baseLocale)
            if (res2 >= TextToSpeech.LANG_AVAILABLE) {
                cachedLanguageTag = baseLocale.toLanguageTag()
                return true
            }

            t.setLanguage(Locale.forLanguageTag("en-IN"))
            cachedLanguageTag = "en-IN"
            false
        } catch (e: Exception) {
            Log.w(TAG, "Failed setLanguage: ${e.message}")
            false
        }
    }

    fun setSpeechRate(rate: Float) {
        val coerced = rate.coerceIn(0.5f, 2.0f)
        if (cachedRate == coerced && isInitialized) return

        ensureInitialized()
        if (isInitialized) {
            try {
                tts?.setSpeechRate(coerced)
                cachedRate = coerced
            } catch (e: Exception) {
                Log.w(TAG, "Failed setSpeechRate: ${e.message}")
            }
        }
    }

    fun setPitch(pitch: Float) {
        val coerced = pitch.coerceIn(0.5f, 2.0f)
        if (cachedPitch == coerced && isInitialized) return

        ensureInitialized()
        if (isInitialized) {
            try {
                tts?.setPitch(coerced)
                cachedPitch = coerced
            } catch (e: Exception) {
                Log.w(TAG, "Failed setPitch: ${e.message}")
            }
        }
    }

    fun setVoiceByName(voiceName: String): Boolean {
        if (voiceName.isBlank()) return false
        if (cachedVoiceName == voiceName && isInitialized) return true

        ensureInitialized()
        if (!isInitialized) return false
        return try {
            val voices = tts?.voices ?: return false
            val matchedVoice = voices.find { it.name.equals(voiceName, ignoreCase = true) }
            if (matchedVoice != null) {
                tts?.voice = matchedVoice
                cachedVoiceName = voiceName
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed setVoiceByName: ${e.message}")
            false
        }
    }

    fun applyVoiceSettings(language: String, rate: Float, pitch: Float, voiceName: String = "") {
        setLanguage(language)
        setSpeechRate(rate)
        setPitch(pitch)
        if (voiceName.isNotBlank()) {
            setVoiceByName(voiceName)
        }
    }

    fun getAvailableVoices(languageCode: String): List<VoiceOption> {
        ensureInitialized()
        if (!isInitialized) return emptyList()
        val result = mutableListOf<VoiceOption>()
        try {
            val targetLocale = Locale.forLanguageTag(languageCode)
            val baseLang = targetLocale.language
            val voices = tts?.voices ?: return emptyList()

            for (v in voices) {
                if (v.locale.language == baseLang) {
                    val cleanName = v.name
                        .replace("language", "")
                        .replace("network", "(Online)")
                        .replace("local", "(Offline)")
                        .replace("_", " ")
                    val option = VoiceOption(
                        name = v.name,
                        displayName = cleanName.take(30),
                        language = v.locale.displayName,
                        isNetwork = v.isNetworkConnectionRequired
                    )
                    result.add(option)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed getAvailableVoices: ${e.message}")
        }
        return result
    }

    fun buildAnnouncementText(
        amount: Double,
        prefixEnabled: Boolean,
        prefix: String,
        suffixEnabled: Boolean,
        suffix: String,
        language: String = "en-IN",
        payerName: String? = null,
        bilingualEnabled: Boolean = false
    ): String {
        val amountWords = IndianNumberFormatter.format(amount, language)
        val timeStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())

        fun processTemplate(template: String): String =
            template.replace("{amount}", amountWords).replace("{time}", timeStr).replace("{name}", payerName ?: "")

        val coreAnnouncement = when {
            payerName != null -> when (language) {
                "hi-IN" -> "$payerName से $amountWords रुपये प्राप्त हुए"
                "bn-IN" -> "$payerName থেকে $amountWords টাকা পাওয়া গেছে"
                "mr-IN" -> "$payerName कडून $amountWords रुपये मिळाले"
                "ta-IN" -> "$payerName இடமிருந்து $amountWords ரூபாய் பெறப்பட்டது"
                "te-IN" -> "$payerName నుండి $amountWords రూపాయలు పొందబడ్డాయి"
                "gu-IN" -> "$payerName થી $amountWords રૂપિયા મળ્યા"
                "kn-IN" -> "$payerName ಇಂದ $amountWords ರೂಪಾಯಿ ಸ್ವೀಕರಿಸಲಾಗಿದೆ"
                "pa-IN" -> "$payerName ਤੋਂ $amountWords ਰੁਪਏ ਪ੍ਰਾਪਤ ਹੋਏ"
                "ml-IN" -> "$payerName ൽ നിന്ന് $amountWords രൂപ ലഭിച്ചു"
                else -> "Rupees $amountWords received from $payerName"
            }
            else -> when (language) {
                "hi-IN" -> "$amountWords रुपये प्राप्त हुए"
                "bn-IN" -> "$amountWords টাকা পাওয়া গেছে"
                "mr-IN" -> "$amountWords रुपये मिळाले"
                "ta-IN" -> "$amountWords ரூபாய் பெறப்பட்டது"
                "te-IN" -> "$amountWords రూపాయలు పొందబడ్డాయి"
                "gu-IN" -> "$amountWords રૂપિયા મળ્યા"
                "kn-IN" -> "$amountWords ರೂಪಾಯಿ ಸ್ವೀಕರಿಸಲಾಗಿದೆ"
                "pa-IN" -> "$amountWords ਰੁਪਏ ਪ੍ਰਾਪਤ ਹੋਏ"
                "ml-IN" -> "$amountWords രൂപ ലഭിച്ചു"
                else -> "Rupees $amountWords received"
            }
        }

        val englishSuffix = if (bilingualEnabled && language != "en-IN") {
            val engWords = IndianNumberFormatter.format(amount, "en-IN")
            if (payerName != null) {
                ". $engWords rupees received from $payerName"
            } else {
                ". $engWords rupees received"
            }
        } else ""

        return buildString {
            if (prefixEnabled && prefix.isNotBlank()) {
                append(processTemplate(prefix))
                append(". ")
            }
            append(coreAnnouncement)
            if (englishSuffix.isNotBlank()) {
                append(englishSuffix)
            }
            if (suffixEnabled && suffix.isNotBlank()) {
                append(". ")
                append(processTemplate(suffix))
            }
        }
    }

    fun buildDailySummaryText(count: Int, totalAmount: Double, language: String = "hi-IN"): String {
        val amountWords = IndianNumberFormatter.format(totalAmount, language)
        return when (language) {
            "hi-IN" -> "आज का हिसाब: कुल $count भुगतान प्राप्त हुए। कुल संग्रह $amountWords रुपये है।"
            "bn-IN" -> "আজকের হিসাব: মোট $count টি পেমেন্ট পেয়েছেন। মোট সংগ্রহ $amountWords টাকা।"
            "mr-IN" -> "आजचा हिशोब: एकूण $count पेमेंट मिळाले. एकूण जमा $amountWords रुपये आहे."
            "ta-IN" -> "இன்றைய சுருக்கம்: மொத்தம் $count பணம் பெறப்பட்டது. மொத்த தொகை $amountWords ரூபாய்."
            "te-IN" -> "ఈరోజు సారాంశం: మొత్తం $count చెల్లింపులు వచ్చాయి. మొత్తం సేకరణ $amountWords రూపాయలు."
            "gu-IN" -> "આજનો હિસાબ: કુલ $count પેમેન્ટ મળ્યા. કુલ રકમ $amountWords રૂપિયા છે."
            "kn-IN" -> "ಇಂದಿನ ಸಾರಾಂಶ: ಒಟ್ಟು $count ಪಾವತಿಗಳು ಬಂದಿವೆ. ಒಟ್ಟು ಮೊತ್ತ $amountWords ರೂಪಾಯಿ."
            "pa-IN" -> "ਅੱਜ ਦਾ ਹਿਸਾਬ: ਕੁੱਲ $count ਭੁਗਤਾਨ ਪ੍ਰਾਪਤ ਹੋਏ। ਕੁੱਲ ਰਕਮ $amountWords ਰੁਪਏ ਹੈ।"
            "ml-IN" -> "ഇന്നത്തെ കണക്ക്: ആകെ $count പേയ്‌മെന്റുകൾ ലഭിച്ചു. ആകെ തുക $amountWords രൂപ."
            else -> "Today's summary: Total $count payments received. Total collection is Rupees $amountWords."
        }
    }

    private fun requestAudioFocus() {
        try {
            audioManager?.let { am ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener { focusChange ->
                            if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
                                stop()
                            }
                        }
                        .build()
                    audioFocusRequest = req
                    am.requestAudioFocus(req)
                } else {
                    @Suppress("DEPRECATION")
                    am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio focus request failed: ${e.message}")
        }
    }

    private fun releaseAudioFocus() {
        try {
            audioManager?.let { am ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                    audioFocusRequest = null
                } else {
                    @Suppress("DEPRECATION")
                    am.abandonAudioFocus(null)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio focus release failed: ${e.message}")
        }
    }

    fun acquireAudioSession(volumePercent: Int) {
        synchronized(sessionLock) {
            val count = activeSessions.getAndIncrement()
            if (count == 0) {
                requestAudioFocus()
                setVolumeMaxLocked(volumePercent)
            } else {
                updateVolumeIfHigherLocked(volumePercent)
            }
        }
    }

    fun releaseAudioSession() {
        synchronized(sessionLock) {
            val remaining = activeSessions.decrementAndGet()
            if (remaining <= 0) {
                activeSessions.set(0)
                restoreVolumeLocked()
                releaseAudioFocus()
            }
        }
    }

    fun acquireSessionToken(volumePercent: Int): Int {
        synchronized(sessionLock) {
            acquireAudioSession(volumePercent)
            return sessionGeneration.get()
        }
    }

    fun releaseSessionToken(token: Int) {
        synchronized(sessionLock) {
            if (sessionGeneration.get() == token) {
                releaseAudioSession()
            }
        }
    }

    suspend fun announceSuspend(
        text: String,
        volume: Int,
        rate: Float? = null,
        pitch: Float? = null,
        voiceName: String? = null,
        manageSession: Boolean = true
    ) {
        ensureInitialized()
        if (!isInitialized) {
            awaitInitialization(3000L)
        }
        if (!isInitialized) {
            Log.e(TAG, "Cannot announce: TTS failed to initialize")
            return
        }

        val sessionToken = if (manageSession) acquireSessionToken(volume) else null
        val completion = CompletableDeferred<Unit>()
        activeCompletionRef.set(completion)
        try {
            rate?.let { setSpeechRate(it) }
            pitch?.let { setPitch(it) }
            voiceName?.let { setVoiceByName(it) }

            val utteranceId = UUID.randomUUID().toString()

            val currentTts = tts ?: return
            currentTts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id == utteranceId) completion.complete(Unit)
                }
                override fun onError(id: String?) {
                    if (id == utteranceId) completion.complete(Unit)
                }
                override fun onStop(id: String?, interrupted: Boolean) {
                    if (id == utteranceId) completion.complete(Unit)
                }
            })

            val safetyTimeoutMs = (text.length * 140L).coerceIn(5000L, 12000L)
            val speakResult = currentTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (speakResult == TextToSpeech.ERROR) {
                Log.e(TAG, "TTS speak returned ERROR code, retrying after reinit")
                reinitialize()
                val reinitSuccess = awaitInitialization(2000L)
                if (reinitSuccess) {
                    val retryTts = tts
                    if (retryTts != null) {
                        retryTts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) {}
                            override fun onDone(id: String?) {
                                if (id == utteranceId) completion.complete(Unit)
                            }
                            override fun onError(id: String?) {
                                if (id == utteranceId) completion.complete(Unit)
                            }
                            override fun onStop(id: String?, interrupted: Boolean) {
                                if (id == utteranceId) completion.complete(Unit)
                            }
                        })
                        val retryResult = retryTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                        if (retryResult != TextToSpeech.ERROR) {
                            withTimeoutOrNull(safetyTimeoutMs) { completion.await() }
                        }
                    }
                }
            } else {
                withTimeoutOrNull(safetyTimeoutMs) {
                    completion.await()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception during announceSuspend: ${e.message}", e)
        } finally {
            activeCompletionRef.compareAndSet(completion, null)
            if (sessionToken != null) {
                releaseSessionToken(sessionToken)
            }
        }
    }

    fun announce(
        text: String,
        volume: Int,
        rate: Float? = null,
        pitch: Float? = null,
        voiceName: String? = null
    ) {
        ensureInitialized()
        if (!isInitialized) return
        val sessionToken = acquireSessionToken(volume)
        val released = AtomicBoolean(false)
        fun releaseOnce() {
            if (released.compareAndSet(false, true)) {
                releaseSessionToken(sessionToken)
            }
        }

        try {
            rate?.let { setSpeechRate(it) }
            pitch?.let { setPitch(it) }
            voiceName?.let { setVoiceByName(it) }

            val utteranceId = UUID.randomUUID().toString()
            val currentTts = tts ?: run {
                releaseOnce()
                return
            }
            currentTts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    if (id == utteranceId) releaseOnce()
                }
                override fun onError(id: String?) {
                    if (id == utteranceId) releaseOnce()
                }
                override fun onStop(id: String?, interrupted: Boolean) {
                    if (id == utteranceId) releaseOnce()
                }
            })
            val res = currentTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (res == TextToSpeech.ERROR) {
                releaseOnce()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception in announce: ${e.message}")
            releaseOnce()
        }
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping TTS: ${e.message}")
        } finally {
            synchronized(sessionLock) {
                sessionGeneration.incrementAndGet()
                activeCompletionRef.getAndSet(null)?.complete(Unit)
                activeSessions.set(0)
                restoreVolumeLocked()
                releaseAudioFocus()
            }
        }
    }

    private fun setVolumeMaxLocked(volumePercent: Int) {
        try {
            audioManager?.let { am ->
                val stream = AudioManager.STREAM_MUSIC
                if (originalStreamVolume == -1) {
                    originalStreamVolume = am.getStreamVolume(stream)
                }
                val maxVol = am.getStreamMaxVolume(stream)
                val targetVol = (maxVol * volumePercent / 100.0).toInt().coerceIn(0, maxVol)
                am.setStreamVolume(stream, targetVol, 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not set volume: ${e.message}")
        }
    }

    private fun updateVolumeIfHigherLocked(volumePercent: Int) {
        try {
            audioManager?.let { am ->
                val stream = AudioManager.STREAM_MUSIC
                val maxVol = am.getStreamMaxVolume(stream)
                val targetVol = (maxVol * volumePercent / 100.0).toInt().coerceIn(0, maxVol)
                val currentVol = am.getStreamVolume(stream)
                if (targetVol > currentVol) {
                    am.setStreamVolume(stream, targetVol, 0)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not update volume for nested session: ${e.message}")
        }
    }

    private fun restoreVolumeLocked() {
        try {
            audioManager?.let { am ->
                if (originalStreamVolume >= 0) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, originalStreamVolume, 0)
                    originalStreamVolume = -1
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not restore volume: ${e.message}")
        }
    }

    private fun clearCachedSettings() {
        cachedLanguageTag = null
        cachedRate = null
        cachedPitch = null
        cachedVoiceName = null
    }

    fun shutdown() {
        stop()
        synchronized(initLock) {
            try {
                setInitStateLocked(TtsInitState.SHUTDOWN)
                tts?.shutdown()
                tts = null
                clearCachedSettings()
                val current = initDeferredRef.get()
                if (!current.isCompleted) {
                    current.complete(false)
                }
                initDeferredRef.set(CompletableDeferred())
            } catch (e: Exception) {
                Log.w(TAG, "TTS shutdown error: ${e.message}")
            }
        }
    }
}
