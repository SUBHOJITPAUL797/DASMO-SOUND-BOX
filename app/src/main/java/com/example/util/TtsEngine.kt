package com.example.util

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.domain.parser.IndianNumberFormatter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

data class VoiceOption(
    val name: String,
    val displayName: String,
    val language: String,
    val isNetwork: Boolean
)

data class TtsEngineOption(
    val packageName: String,
    val label: String,
    val isRecommendedIndian: Boolean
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

enum class LanguageVoiceStatus {
    READY_OFFLINE,
    AVAILABLE_ONLINE_ONLY,
    MISSING_DATA,
    NOT_SUPPORTED,
    UNKNOWN
}

class TtsEngine(private val context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    @Volatile
    var currentInitState: TtsInitState = TtsInitState.UNINITIALIZED
        private set
    @Volatile private var isInitialized = false
    @Volatile private var activeEnginePackage: String? = null
    @Volatile private var desiredEnginePackage: String = ""

    private val initLock = Any()
    private val initDeferredRef = AtomicReference<CompletableDeferred<Boolean>>(CompletableDeferred())

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val sessionLock = Any()
    private val speakMutex = Mutex()
    private val activeSessions = AtomicInteger(0)
    private val sessionGeneration = AtomicInteger(0)
    private val activeCompletionRef = AtomicReference<CompletableDeferred<Boolean>?>(null)
    private val activeMediaPlayerRef = AtomicReference<MediaPlayer?>(null)
    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val pendingCallbacks = ConcurrentHashMap<String, () -> Unit>()

    @Volatile private var originalStreamVolume: Int = -1
    private var pendingLanguage: Locale? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    @Volatile private var cachedLanguageTag: String? = null
    @Volatile private var cachedRate: Float? = null
    @Volatile private var cachedPitch: Float? = null
    @Volatile private var cachedVoiceName: String? = null

    private val speechAudioAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    init {
        ensureInitialized()
    }

    companion object {
        private const val TAG = "TtsEngine"
        private const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"

        val PREFERRED_INDIAN_ENGINES = listOf(
            GOOGLE_TTS_PACKAGE,
            "org.hear2read.indic",
            "org.hear2read.TTS.Tamil",
            "org.hear2read.TTS",
            "com.samsung.SMT"
        )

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

    private fun resolveBestEnginePackage(requestedPackage: String): String? {
        val cleanRequest = requestedPackage.trim()
        val installed = getInstalledEngines().map { it.packageName }.toSet()
        if (cleanRequest.isNotEmpty()) {
            if (installed.isEmpty() || installed.contains(cleanRequest)) {
                return cleanRequest
            }
        }
        // Auto-pick best installed engine for Indian languages & Tamil
        for (candidate in PREFERRED_INDIAN_ENGINES) {
            if (installed.contains(candidate)) {
                return candidate
            }
        }
        // Check any Hear2Read / Indic / Sherpa / Piper engine variant
        val indicMatch = installed.firstOrNull { pkg ->
            val lower = pkg.lowercase(Locale.ROOT)
            lower.contains("hear2read") || lower.contains("indic") ||
                lower.contains("sherpa") || lower.contains("piper") || lower.contains("tobesaid")
        }
        if (indicMatch != null) return indicMatch
        return null // Fall back to device default engine
    }

    fun getInstalledEngines(): List<TtsEngineOption> {
        return try {
            val probeTts = tts
            val rawEngines = probeTts?.engines
                ?: return emptyList()
            rawEngines.map { info ->
                val lower = info.name.lowercase(Locale.ROOT)
                val recommended = PREFERRED_INDIAN_ENGINES.contains(info.name) ||
                    lower.contains("hear2read") || lower.contains("indic") ||
                    lower.contains("sherpa") || lower.contains("piper")
                TtsEngineOption(
                    packageName = info.name,
                    label = info.label?.takeIf { it.isNotBlank() } ?: info.name,
                    isRecommendedIndian = recommended
                )
            }.sortedWith(
                compareByDescending<TtsEngineOption> { it.packageName == GOOGLE_TTS_PACKAGE }
                    .thenByDescending { it.isRecommendedIndian }
                    .thenBy { it.label.lowercase(Locale.ROOT) }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to query TTS engines: ${e.message}")
            emptyList()
        }
    }

    fun setPreferredEngine(enginePackage: String) {
        val clean = enginePackage.trim()
        if (clean == desiredEnginePackage && currentInitState == TtsInitState.READY) return
        desiredEnginePackage = clean
        reinitialize(clean)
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
                    val chosen = resolveBestEnginePackage(desiredEnginePackage)
                    activeEnginePackage = chosen
                    tts = if (chosen != null) {
                        Log.i(TAG, "Initializing TextToSpeech with engine: $chosen")
                        TextToSpeech(context.applicationContext, this, chosen)
                    } else {
                        Log.i(TAG, "Initializing TextToSpeech with system default engine")
                        TextToSpeech(context.applicationContext, this)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error initializing TextToSpeech: ${e.message}")
                    try {
                        activeEnginePackage = null
                        tts = TextToSpeech(context.applicationContext, this)
                    } catch (e2: Exception) {
                        Log.e(TAG, "Fallback default TTS init failed: ${e2.message}")
                        setInitStateLocked(TtsInitState.FAILED)
                        initDeferredRef.get().complete(false)
                    }
                }
            }
        }
    }

    fun reinitialize(enginePackage: String = desiredEnginePackage) {
        desiredEnginePackage = enginePackage.trim()
        synchronized(initLock) {
            try {
                setInitStateLocked(TtsInitState.UNINITIALIZED)
                completeAllPending(false)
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

    private fun attachPermanentProgressListener(instance: TextToSpeech) {
        instance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
                if (utteranceId == null) return
                pendingUtterances.remove(utteranceId)?.complete(true)
                pendingCallbacks.remove(utteranceId)?.invoke()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == null) return
                pendingUtterances.remove(utteranceId)?.complete(false)
                pendingCallbacks.remove(utteranceId)?.invoke()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.w(TAG, "TTS utterance $utteranceId error code=$errorCode")
                if (utteranceId == null) return
                pendingUtterances.remove(utteranceId)?.complete(false)
                pendingCallbacks.remove(utteranceId)?.invoke()
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (utteranceId == null) return
                pendingUtterances.remove(utteranceId)?.complete(false)
                pendingCallbacks.remove(utteranceId)?.invoke()
            }
        })
    }

    override fun onInit(status: Int) {
        synchronized(initLock) {
            if (currentInitState == TtsInitState.SHUTDOWN || tts == null) {
                Log.d(TAG, "Ignoring late TTS onInit callback in state $currentInitState")
                return
            }
            if (status == TextToSpeech.SUCCESS) {
                val instance = tts
                if (instance != null) {
                    try {
                        instance.setAudioAttributes(speechAudioAttributes)
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not set AudioAttributes on TTS: ${e.message}")
                    }
                    attachPermanentProgressListener(instance)
                }
                setInitStateLocked(TtsInitState.READY)
                // If user had default auto-engine and Google TTS is available but we started on something else, switch once
                if (desiredEnginePackage.isEmpty() && activeEnginePackage == null) {
                    val betterEngine = resolveBestEnginePackage("")
                    if (betterEngine != null) {
                        Log.i(TAG, "Auto-switching to better Indian TTS engine: $betterEngine")
                        activeEnginePackage = betterEngine
                        try {
                            tts?.shutdown()
                        } catch (_: Exception) {}
                        tts = null
                        clearCachedSettings()
                        setInitStateLocked(TtsInitState.INITIALIZING)
                        try {
                            tts = TextToSpeech(context.applicationContext, this, betterEngine)
                            return
                        } catch (e: Exception) {
                            Log.w(TAG, "Auto-switch failed, falling back to default: ${e.message}")
                            activeEnginePackage = betterEngine // prevent loop
                            tts = TextToSpeech(context.applicationContext, this)
                            return
                        }
                    }
                }
                try {
                    pendingLanguage?.let { setLanguage(it) } ?: setLanguage("en-IN")
                } catch (e: Exception) {
                    Log.w(TAG, "Error setting language onInit: ${e.message}")
                }
                initDeferredRef.get().complete(true)
            } else {
                setInitStateLocked(TtsInitState.FAILED)
                Log.e(TAG, "TTS onInit failed with status: $status (engine=$activeEnginePackage)")
                try {
                    tts?.shutdown()
                } catch (_: Exception) {}
                tts = null
                initDeferredRef.get().complete(false)
            }
        }
    }

    suspend fun awaitInitialization(timeoutMs: Long = 3500L): Boolean {
        ensureInitialized()
        if (currentInitState == TtsInitState.READY) return true
        val deferred = initDeferredRef.get()
        return withTimeoutOrNull(timeoutMs) {
            deferred.await()
        } ?: (currentInitState == TtsInitState.READY)
    }

    fun preWarm(
        language: String? = null,
        rate: Float? = null,
        pitch: Float? = null,
        voiceName: String? = null,
        enginePackage: String? = null
    ) {
        if (!enginePackage.isNullOrBlank() && enginePackage != desiredEnginePackage) {
            setPreferredEngine(enginePackage)
        } else {
            ensureInitialized()
        }
        if (isInitialized) {
            language?.let { setLanguage(it) }
            rate?.let { setSpeechRate(it) }
            pitch?.let { setPitch(it) }
            if (!voiceName.isNullOrBlank()) setVoiceByName(voiceName, language)
        }
    }

    fun checkLanguageVoiceStatus(languageCode: String): LanguageVoiceStatus {
        if (!isInitialized) return LanguageVoiceStatus.UNKNOWN
        val t = tts ?: return LanguageVoiceStatus.UNKNOWN
        return try {
            val locale = Locale.forLanguageTag(languageCode)
            val availability = t.isLanguageAvailable(locale)
            when (availability) {
                TextToSpeech.LANG_MISSING_DATA -> LanguageVoiceStatus.MISSING_DATA
                TextToSpeech.LANG_NOT_SUPPORTED -> LanguageVoiceStatus.NOT_SUPPORTED
                TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE,
                TextToSpeech.LANG_COUNTRY_AVAILABLE,
                TextToSpeech.LANG_AVAILABLE -> {
                    val voices = t.voices.orEmpty().filter {
                        it.locale.language.equals(locale.language, ignoreCase = true)
                    }
                    when {
                        voices.any { !it.isNetworkConnectionRequired } -> LanguageVoiceStatus.READY_OFFLINE
                        voices.isNotEmpty() -> LanguageVoiceStatus.AVAILABLE_ONLINE_ONLY
                        else -> LanguageVoiceStatus.READY_OFFLINE
                    }
                }
                else -> LanguageVoiceStatus.UNKNOWN
            }
        } catch (_: Exception) {
            LanguageVoiceStatus.UNKNOWN
        }
    }

    fun openInstallVoiceData(ctx: Context = context): Boolean {
        return try {
            val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                activeEnginePackage?.let { setPackage(it) }
            }
            ctx.startActivity(intent)
            true
        } catch (_: Exception) {
            try {
                val fallback = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(fallback)
                true
            } catch (_: Exception) {
                try {
                    val settings = Intent("com.android.settings.TTS_SETTINGS").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(settings)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }
    }

    fun setLanguage(languageCode: String): Boolean {
        val locale = Locale.forLanguageTag(languageCode)
        return setLanguage(locale)
    }

    fun setLanguage(locale: Locale): Boolean {
        val targetTag = locale.toLanguageTag()
        pendingLanguage = locale
        ensureInitialized()
        if (!isInitialized) return false

        return try {
            val t = tts ?: return false
            if (cachedLanguageTag != targetTag) {
                // Switching languages clears any mismatched cached voice so Tamil never speaks with an English voice!
                cachedVoiceName = null
            }
            val res1 = t.setLanguage(locale)
            if (res1 >= TextToSpeech.LANG_AVAILABLE) {
                cachedLanguageTag = targetTag
                // Prefer offline local voice for zero network pauses/skips
                selectBestOfflineVoiceIfUnset(t, locale)
                return true
            }

            val baseLocale = Locale.forLanguageTag(locale.language)
            val res2 = t.setLanguage(baseLocale)
            if (res2 >= TextToSpeech.LANG_AVAILABLE) {
                cachedLanguageTag = baseLocale.toLanguageTag()
                selectBestOfflineVoiceIfUnset(t, baseLocale)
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

    private fun isNeuralLikeVoiceName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.contains("neural") || lower.contains("wavenet") ||
            lower.contains("studio") || lower.contains("natural") ||
            lower.contains("hd") || lower.contains("-x-")
    }

    private fun selectBestOfflineVoiceIfUnset(instance: TextToSpeech, targetLocale: Locale) {
        if (!cachedVoiceName.isNullOrBlank()) return
        try {
            val voices = instance.voices.orEmpty()
            val candidates = voices.filter {
                it.locale.language.equals(targetLocale.language, ignoreCase = true)
            }
            if (candidates.isEmpty()) return

            val targetCountry = targetLocale.country.ifBlank { "IN" }
            // Strongly prefer local/offline + exact country (IN) + higher quality + neural/natural voice models
            val best = candidates.sortedWith(
                compareByDescending<Voice> { it.locale.country.equals(targetCountry, ignoreCase = true) }
                    .thenByDescending { !it.isNetworkConnectionRequired }
                    .thenByDescending { isNeuralLikeVoiceName(it.name) }
                    .thenByDescending { it.quality }
            ).firstOrNull()

            if (best != null) {
                instance.voice = best
                cachedVoiceName = best.name
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not auto-pick offline voice: ${e.message}")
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

    fun setVoiceByName(voiceName: String, expectedLanguageCode: String? = null): Boolean {
        if (voiceName.isBlank()) {
            cachedVoiceName = null
            expectedLanguageCode?.let { setLanguage(it) }
            return false
        }
        if (cachedVoiceName == voiceName && isInitialized) return true

        ensureInitialized()
        if (!isInitialized) return false
        return try {
            val t = tts ?: return false
            val voices = t.voices ?: return false
            val matchedVoice = voices.find { it.name.equals(voiceName, ignoreCase = true) }
            if (matchedVoice != null) {
                // Guard against applying a mismatched-language voice (e.g., old en-US voice while language is ta-IN)
                if (!expectedLanguageCode.isNullOrBlank()) {
                    val targetLang = Locale.forLanguageTag(expectedLanguageCode).language
                    if (!matchedVoice.locale.language.equals(targetLang, ignoreCase = true)) {
                        Log.i(TAG, "Skipping mismatched voice '${matchedVoice.name}' for language '$expectedLanguageCode'")
                        cachedVoiceName = null
                        return false
                    }
                }
                t.voice = matchedVoice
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

    fun applyVoiceSettings(
        language: String,
        rate: Float,
        pitch: Float,
        voiceName: String = "",
        enginePackage: String? = null
    ) {
        if (enginePackage != null && enginePackage != desiredEnginePackage) {
            setPreferredEngine(enginePackage)
        }
        setLanguage(language)
        if (voiceName.isNotBlank()) {
            setVoiceByName(voiceName, language)
        }
        setSpeechRate(rate)
        setPitch(pitch)
    }

    fun getAvailableVoices(languageCode: String): List<VoiceOption> {
        ensureInitialized()
        if (!isInitialized) return emptyList()
        val result = mutableListOf<VoiceOption>()
        try {
            val targetLocale = Locale.forLanguageTag(languageCode)
            val baseLang = targetLocale.language
            val voices = tts?.voices ?: return emptyList()

            val sorted = voices
                .filter { it.locale.language.equals(baseLang, ignoreCase = true) }
                .sortedWith(
                    compareByDescending<Voice> { it.locale.country.equals("IN", ignoreCase = true) }
                        .thenByDescending { !it.isNetworkConnectionRequired }
                        .thenByDescending { isNeuralLikeVoiceName(it.name) }
                        .thenByDescending { it.quality }
                        .thenBy { it.name }
                )

            for (v in sorted) {
                val cleanName = v.name
                    .replace("language", "")
                    .replace("network", "")
                    .replace("local", "")
                    .replace("_", " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val qualityBadge = when {
                    isNeuralLikeVoiceName(v.name) -> " • Neural"
                    v.quality >= Voice.QUALITY_HIGH -> " • HD"
                    else -> ""
                }
                val connectivityBadge = if (v.isNetworkConnectionRequired) " • Online" else " • Offline"
                val option = VoiceOption(
                    name = v.name,
                    displayName = (cleanName.take(22) + qualityBadge + connectivityBadge).trim(),
                    language = v.locale.displayName,
                    isNetwork = v.isNetworkConnectionRequired
                )
                result.add(option)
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
        val cleanPayer = IndianSpeechNormalizer.normalizeIndianName(payerName)

        fun processTemplate(template: String): String {
            val replaced = template
                .replace("{amount}", amountWords)
                .replace("{time}", timeStr)
                .replace("{name}", cleanPayer ?: "")
            return IndianSpeechNormalizer.sanitizeForTts(replaced)
        }

        val coreAnnouncement = when {
            cleanPayer != null -> when (language) {
                "hi-IN" -> "$cleanPayer से, $amountWords रुपये प्राप्त हुए"
                "bn-IN" -> "$cleanPayer থেকে, $amountWords টাকা পাওয়া গেছে"
                "mr-IN" -> "$cleanPayer कडून, $amountWords रुपये मिळाले"
                "ta-IN" -> "$cleanPayer இடமிருந்து, $amountWords ரூபாய், பெறப்பட்டது"
                "te-IN" -> "$cleanPayer నుండి, $amountWords రూపాయలు పొందబడ్డాయి"
                "gu-IN" -> "$cleanPayer થી, $amountWords રૂપિયા મળ્યા"
                "kn-IN" -> "$cleanPayer ಇಂದ, $amountWords ರೂಪಾಯಿ ಸ್ವೀಕರಿಸಲಾಗಿದೆ"
                "pa-IN" -> "$cleanPayer ਤੋਂ, $amountWords ਰੁਪਏ ਪ੍ਰਾਪਤ ਹੋਏ"
                "ml-IN" -> "$cleanPayer ൽ നിന്ന്, $amountWords രൂപ ലഭിച്ചു"
                else -> "Rupees $amountWords received from $cleanPayer"
            }
            else -> when (language) {
                "hi-IN" -> "$amountWords रुपये प्राप्त हुए"
                "bn-IN" -> "$amountWords টাকা পাওয়া গেছে"
                "mr-IN" -> "$amountWords रुपये मिळाले"
                "ta-IN" -> "$amountWords ரூபாய், பெறப்பட்டது"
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
            if (cleanPayer != null) {
                ". $engWords rupees received from $cleanPayer"
            } else {
                ". $engWords rupees received"
            }
        } else ""

        val raw = buildString {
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
                val hasTemplatePlaceholder = suffix.contains("{amount}") ||
                    suffix.contains("{time}") || suffix.contains("{name}")
                val processedSuffix = if (hasTemplatePlaceholder) {
                    processTemplate(suffix)
                } else {
                    IndianSpeechNormalizer.localizeDefaultSuffix(suffix, language)
                }
                append(processedSuffix)
            }
        }
        return IndianSpeechNormalizer.finalizeUtterance(raw)
    }

    fun buildDailySummaryText(count: Int, totalAmount: Double, language: String = "hi-IN"): String {
        val amountWords = IndianNumberFormatter.format(totalAmount, language)
        val raw = when (language) {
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
        return IndianSpeechNormalizer.finalizeUtterance(raw)
    }

    fun buildDebitAnnouncementText(
        amount: Double,
        merchantOrBank: String? = null,
        language: String = "en-IN",
        bilingualEnabled: Boolean = false
    ): String {
        val amountWords = IndianNumberFormatter.format(amount, language)
        val cleanName = IndianSpeechNormalizer.normalizeIndianName(merchantOrBank)
        val core = when {
            cleanName != null -> when (language) {
                "hi-IN" -> "$amountWords रुपये, $cleanName के लिए डेबिट हुए"
                "bn-IN" -> "$amountWords টাকা, $cleanName থেকে কাটা হয়েছে"
                "mr-IN" -> "$amountWords रुपये, $cleanName साठी डेबिट झाले"
                "ta-IN" -> "$amountWords ரூபாய், $cleanName கணக்கிலிருந்து கழிக்கப்பட்டது"
                "te-IN" -> "$amountWords రూపాయలు, $cleanName కోసం డెబిట్ చేయబడ్డాయి"
                "gu-IN" -> "$amountWords રૂપિયા, $cleanName માટે ડેબિટ થયા"
                "kn-IN" -> "$amountWords ರೂಪಾಯಿ, $cleanName ಗಾಗಿ ಡೆಬಿಟ್ ಆಗಿದೆ"
                "pa-IN" -> "$amountWords ਰੁਪਏ, $cleanName ਲਈ ਡੈਬਿਟ ਹੋਏ"
                "ml-IN" -> "$amountWords രൂപ, $cleanName നായി ഡെബിറ്റ് ചെയ്തു"
                else -> "Rupees $amountWords debited for $cleanName"
            }
            else -> when (language) {
                "hi-IN" -> "आपके खाते से $amountWords रुपये डेबिट हुए"
                "bn-IN" -> "আপনার অ্যাকাউন্ট থেকে $amountWords টাকা কাটা হয়েছে"
                "mr-IN" -> "तुमच्या खात्यातून $amountWords रुपये डेबिट झाले"
                "ta-IN" -> "உங்கள் கணக்கிலிருந்து $amountWords ரூபாய் கழிக்கப்பட்டது"
                "te-IN" -> "మీ ఖాతా నుండి $amountWords రూపాయలు డెబిట్ చేయబడ్డాయి"
                "gu-IN" -> "તમારા ખાતામાંથી $amountWords રૂપિયા ડેબિટ થયા"
                "kn-IN" -> "ನಿಮ್ಮ ಖಾತೆಯಿಂದ $amountWords ರೂಪಾಯಿ ಡೆಬಿಟ್ ಆಗಿದೆ"
                "pa-IN" -> "ਤੁਹਾਡੇ ਖਾਤੇ ਵਿੱਚੋਂ $amountWords ਰੁਪਏ ਡੈਬਿਟ ਹੋਏ"
                "ml-IN" -> "നിങ്ങളുടെ അക്കൗണ്ടിൽ നിന്ന് $amountWords രൂപ ഡെബിറ്റ് ചെയ്തു"
                else -> "Rupees $amountWords debited from your bank account"
            }
        }
        val englishSuffix = if (bilingualEnabled && language != "en-IN") {
            val engWords = IndianNumberFormatter.format(amount, "en-IN")
            if (cleanName != null) ". $engWords rupees debited for $cleanName"
            else ". $engWords rupees debited"
        } else ""
        return IndianSpeechNormalizer.finalizeUtterance("$core$englishSuffix")
    }

    private fun requestAudioFocus() {
        try {
            audioManager?.let { am ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(speechAudioAttributes)
                        .setAcceptsDelayedFocusGain(true)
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

    /**
     * Serialized, non-skipping announcement pipeline:
     * 1. Waits cleanly behind any currently speaking payment via [speakMutex].
     * 2. Re-verifies target Indian/Tamil language & offline voice (never reads Tamil with an English voice).
     * 3. Adds Bluetooth A2DP wake-up buffer when needed so first syllables are never clipped.
     * 4. For NATURAL_PURE, plays the engine's native neural voice directly with zero processing.
     *    For WARM_HUMAN / CRISP_CLEAR, applies gentle offline vocal warmth mastering to smooth harsh
     *    high frequencies and add natural body, with seamless fallback to direct TTS.speak.
     */
    suspend fun announceSuspend(
        text: String,
        volume: Int,
        rate: Float? = null,
        pitch: Float? = null,
        voiceName: String? = null,
        manageSession: Boolean = true,
        language: String? = null,
        voiceEffectMode: String? = null,
        ttsEnginePackage: String? = null,
        afterChime: Boolean = false,
        preDelayMs: Long = 0L,
        preferInstantSpeech: Boolean = false
    ) {
        val cleanText = IndianSpeechNormalizer.finalizeUtterance(text)
        if (cleanText.isBlank()) return

        speakMutex.withLock {
            val startMs = System.currentTimeMillis()
            if (!ttsEnginePackage.isNullOrBlank() && ttsEnginePackage != desiredEnginePackage) {
                setPreferredEngine(ttsEnginePackage)
            } else {
                ensureInitialized()
            }
            if (!isInitialized) {
                awaitInitialization(4000L)
            }
            if (!isInitialized) {
                Log.e(TAG, "Cannot announce: TTS failed to initialize")
                return@withLock
            }

            val sessionToken = if (manageSession) acquireSessionToken(volume) else null
            try {
                // Guarantee language matches before speaking so Tamil never falls back to English
                val effectiveLang = language ?: cachedLanguageTag ?: "en-IN"
                setLanguage(effectiveLang)
                if (!voiceName.isNullOrBlank()) {
                    setVoiceByName(voiceName, effectiveLang)
                }
                rate?.let { setSpeechRate(it) }
                pitch?.let { setPitch(it) }

                // Bluetooth A2DP wake-up priming buffer so first syllable isn't clipped
                if (!afterChime && BluetoothHelper.isBluetoothAudioConnected(context)) {
                    delay(180L)
                }

                val effectMode = VoiceEffectMode.fromId(voiceEffectMode)
                if (effectMode == VoiceEffectMode.NATURAL_PURE) {
                    val remainingWait = (preDelayMs - (System.currentTimeMillis() - startMs)).coerceAtLeast(0L)
                    if (remainingWait > 0L) delay(remainingWait)
                    // Pure unmodified neural speech with lowest latency
                    speakDirectSuspend(cleanText)
                } else if (preferInstantSpeech) {
                    // Instant SoundBox path: synthesize in parallel with chime tail; if device TTS
                    // takes too long to write WAV, immediately speak directly so there is zero gap.
                    val remainingWait = (preDelayMs - (System.currentTimeMillis() - startMs)).coerceAtLeast(0L)
                    val fastReadyFile = prepareFastDspFileOrNull(
                        text = cleanText,
                        effectMode = effectMode,
                        volumePercent = volume,
                        waitBudgetMs = remainingWait + 220L,
                        minStartAtMs = startMs + preDelayMs
                    )
                    if (fastReadyFile != null) {
                        val (fileToPlay, cleanupFiles) = fastReadyFile
                        try {
                            val played = playWavFileSuspend(fileToPlay, volume)
                            if (!played) {
                                speakDirectSuspend(cleanText)
                            }
                        } finally {
                            cleanupFiles.forEach { runCatching { if (it.exists()) it.delete() } }
                        }
                    } else {
                        val tailWait = (startMs + preDelayMs - System.currentTimeMillis()).coerceAtLeast(0L)
                        if (tailWait > 0L) delay(tailWait)
                        speakDirectSuspend(cleanText, flushQueue = true)
                    }
                } else {
                    val remainingWait = (preDelayMs - (System.currentTimeMillis() - startMs)).coerceAtLeast(0L)
                    if (remainingWait > 0L) delay(remainingWait)
                    val dspSuccess = trySynthesizeAndPlayWithDsp(
                        text = cleanText,
                        effectMode = effectMode,
                        volumePercent = volume
                    )
                    if (!dspSuccess) {
                        // Seamless fallback: direct TTS speak using QUEUE_ADD so nothing gets truncated
                        speakDirectSuspend(cleanText)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Exception during announceSuspend: ${e.message}", e)
            } finally {
                if (sessionToken != null) {
                    releaseSessionToken(sessionToken)
                }
            }
        }
    }

    /**
     * Starts synthesizeToFile immediately and waits only up to [waitBudgetMs] (overlapping the chime).
     * Returns the processed WAV file ready to play if finished quickly, or null so caller can fall back
     * immediately to direct TTS.speak with zero audible delay after the beep.
     */
    private suspend fun prepareFastDspFileOrNull(
        text: String,
        effectMode: VoiceEffectMode,
        volumePercent: Int,
        waitBudgetMs: Long,
        minStartAtMs: Long
    ): Pair<File, List<File>>? {
        val currentTts = tts ?: return null
        val synthDir = File(context.cacheDir, "tts_synth")
        if (!synthDir.exists()) synthDir.mkdirs()

        val id = UUID.randomUUID().toString()
        val rawFile = File(synthDir, "raw_$id.wav")
        val fxFile = File(synthDir, "fx_$id.wav")
        val synthDone = CompletableDeferred<Boolean>()
        pendingUtterances[id] = synthDone
        activeCompletionRef.set(synthDone)

        var handedOff = false
        return try {
            val synthParams = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (volumePercent.coerceIn(10, 100) / 100f))
            }
            val res = currentTts.synthesizeToFile(text, synthParams, rawFile, id)
            if (res == TextToSpeech.ERROR) {
                return null
            }

            val synthesizedOk = withTimeoutOrNull(waitBudgetMs.coerceAtLeast(150L)) { synthDone.await() } == true
            if (!synthesizedOk || !rawFile.exists() || rawFile.length() < 44) {
                Log.d(TAG, "Instant speech fallback: WAV synth exceeded ${waitBudgetMs}ms budget; speaking directly")
                return null
            }

            val fileToPlay = withContext(Dispatchers.IO) {
                val processed = HumanVoiceProcessor.processWavFile(rawFile, fxFile, effectMode)
                if (processed && fxFile.exists() && fxFile.length() > 44) fxFile else rawFile
            }

            val tailWait = (minStartAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
            if (tailWait > 0L) delay(tailWait)

            handedOff = true
            fileToPlay to listOf(rawFile, fxFile)
        } catch (e: Exception) {
            Log.w(TAG, "Fast DSP prep fallback to direct TTS: ${e.message}")
            null
        } finally {
            pendingUtterances.remove(id)
            activeCompletionRef.compareAndSet(synthDone, null)
            if (!handedOff) {
                runCatching { if (rawFile.exists()) rawFile.delete() }
                runCatching { if (fxFile.exists()) fxFile.delete() }
            }
        }
    }

    private suspend fun trySynthesizeAndPlayWithDsp(
        text: String,
        effectMode: VoiceEffectMode,
        volumePercent: Int
    ): Boolean {
        val currentTts = tts ?: return false
        val synthDir = File(context.cacheDir, "tts_synth")
        if (!synthDir.exists()) synthDir.mkdirs()

        val id = UUID.randomUUID().toString()
        val rawFile = File(synthDir, "raw_$id.wav")
        val fxFile = File(synthDir, "fx_$id.wav")
        val synthDone = CompletableDeferred<Boolean>()
        pendingUtterances[id] = synthDone
        activeCompletionRef.set(synthDone)

        return try {
            val synthParams = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, (volumePercent.coerceIn(10, 100) / 100f))
            }
            val res = currentTts.synthesizeToFile(text, synthParams, rawFile, id)
            if (res == TextToSpeech.ERROR) {
                pendingUtterances.remove(id)
                return false
            }

            val synthTimeoutMs = (text.length * 160L).coerceIn(5000L, 14000L)
            val synthesizedOk = withTimeoutOrNull(synthTimeoutMs) { synthDone.await() } == true
            if (!synthesizedOk || !rawFile.exists() || rawFile.length() < 44) {
                return false
            }

            val fileToPlay = withContext(Dispatchers.IO) {
                val processed = HumanVoiceProcessor.processWavFile(rawFile, fxFile, effectMode)
                if (processed && fxFile.exists() && fxFile.length() > 44) fxFile else rawFile
            }

            playWavFileSuspend(fileToPlay, volumePercent)
        } catch (e: Exception) {
            Log.w(TAG, "DSP synthesis pipeline fallback to direct TTS: ${e.message}")
            false
        } finally {
            pendingUtterances.remove(id)
            activeCompletionRef.compareAndSet(synthDone, null)
            runCatching { if (rawFile.exists()) rawFile.delete() }
            runCatching { if (fxFile.exists()) fxFile.delete() }
        }
    }

    private suspend fun playWavFileSuspend(wavFile: File, volumePercent: Int): Boolean {
        val playbackDone = CompletableDeferred<Boolean>()
        activeCompletionRef.set(playbackDone)
        var player: MediaPlayer? = null

        return try {
            val vol = (volumePercent.coerceIn(10, 100) / 100f).coerceIn(0.1f, 1.0f)
            player = MediaPlayer().apply {
                setAudioAttributes(speechAudioAttributes)
                setDataSource(wavFile.absolutePath)
                setVolume(vol, vol)
                setOnCompletionListener {
                    playbackDone.complete(true)
                }
                setOnErrorListener { _, what, extra ->
                    Log.w(TAG, "MediaPlayer playback error what=$what extra=$extra")
                    playbackDone.complete(false)
                    true
                }
                prepare()
            }
            activeMediaPlayerRef.set(player)
            val durationMs = player.duration.toLong().coerceIn(500L, 25000L)
            player.start()
            withTimeoutOrNull(durationMs + 2500L) { playbackDone.await() } == true
        } catch (e: Exception) {
            Log.w(TAG, "Failed playing processed WAV: ${e.message}")
            false
        } finally {
            activeCompletionRef.compareAndSet(playbackDone, null)
            activeMediaPlayerRef.compareAndSet(player, null)
            runCatching {
                player?.stop()
            }
            runCatching {
                player?.release()
            }
        }
    }

    private suspend fun speakDirectSuspend(text: String, flushQueue: Boolean = false) {
        val currentTts = tts ?: return
        val utteranceId = UUID.randomUUID().toString()
        val completion = CompletableDeferred<Boolean>()
        pendingUtterances[utteranceId] = completion
        activeCompletionRef.set(completion)

        try {
            val safetyTimeoutMs = (text.length * 170L).coerceIn(6000L, 18000L)
            val params = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            }
            val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val speakResult = currentTts.speak(text, queueMode, params, utteranceId)
            if (speakResult == TextToSpeech.ERROR) {
                Log.e(TAG, "Direct TTS speak returned ERROR, retrying after reinit")
                pendingUtterances.remove(utteranceId)
                reinitialize()
                if (awaitInitialization(3000L)) {
                    val retryTts = tts ?: return
                    val retryId = UUID.randomUUID().toString()
                    val retryCompletion = CompletableDeferred<Boolean>()
                    pendingUtterances[retryId] = retryCompletion
                    activeCompletionRef.set(retryCompletion)
                    val retryRes = retryTts.speak(text, TextToSpeech.QUEUE_ADD, params, retryId)
                    if (retryRes != TextToSpeech.ERROR) {
                        withTimeoutOrNull(safetyTimeoutMs) { retryCompletion.await() }
                    }
                    pendingUtterances.remove(retryId)
                }
            } else {
                withTimeoutOrNull(safetyTimeoutMs) { completion.await() }
            }
        } finally {
            pendingUtterances.remove(utteranceId)
            activeCompletionRef.compareAndSet(completion, null)
        }
    }

    fun announce(
        text: String,
        volume: Int,
        rate: Float? = null,
        pitch: Float? = null,
        voiceName: String? = null,
        language: String? = null
    ) {
        val cleanText = IndianSpeechNormalizer.finalizeUtterance(text)
        if (cleanText.isBlank()) return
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
            val effectiveLang = language ?: cachedLanguageTag ?: "en-IN"
            setLanguage(effectiveLang)
            if (!voiceName.isNullOrBlank()) setVoiceByName(voiceName, effectiveLang)
            rate?.let { setSpeechRate(it) }
            pitch?.let { setPitch(it) }

            val utteranceId = UUID.randomUUID().toString()
            val currentTts = tts ?: run {
                releaseOnce()
                return
            }
            pendingCallbacks[utteranceId] = { releaseOnce() }
            val params = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            }
            val res = currentTts.speak(cleanText, TextToSpeech.QUEUE_ADD, params, utteranceId)
            if (res == TextToSpeech.ERROR) {
                pendingCallbacks.remove(utteranceId)
                releaseOnce()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception in announce: ${e.message}")
            releaseOnce()
        }
    }

    private fun completeAllPending(result: Boolean) {
        pendingUtterances.entries.toList().forEach { (k, def) ->
            pendingUtterances.remove(k)
            def.complete(result)
        }
        pendingCallbacks.entries.toList().forEach { (k, cb) ->
            pendingCallbacks.remove(k)
            cb.invoke()
        }
    }

    fun stop() {
        try {
            activeMediaPlayerRef.getAndSet(null)?.let { mp ->
                runCatching { mp.stop() }
                runCatching { mp.release() }
            }
            tts?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping TTS: ${e.message}")
        } finally {
            synchronized(sessionLock) {
                sessionGeneration.incrementAndGet()
                activeCompletionRef.getAndSet(null)?.complete(false)
                completeAllPending(false)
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
