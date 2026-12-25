package com.example.util

import java.text.Normalizer
import java.util.Locale

/**
 * Cleans and normalizes Indian names, Tamil Unicode sequences, currency symbols, and
 * mixed-language phrases so Android TTS engines pronounce them smoothly without pausing or skipping.
 */
object IndianSpeechNormalizer {

    private val INVISIBLE_CHARS = Regex("[\\u200B\\u200C\\u200D\\u200E\\u200F\\uFEFF\\u00AD]")
    private val MULTI_SPACE = Regex("\\s+")
    private val MULTI_PUNCT = Regex("[.।]{2,}")
    private val UPI_HANDLE = Regex("\\b[a-zA-Z0-9._-]+@[a-zA-Z0-9]+\\b")
    private val INITIAL_DOT = Regex("\\b([A-Za-z])\\.(?=\\s|$)")

    private val HONORIFIC_REPLACEMENTS = listOf(
        Regex("(?i)\\bPVT\\.?\\s*LTD\\.?\\b") to "Private Limited",
        Regex("(?i)\\bLTD\\.?\\b") to "Limited",
        Regex("(?i)\\bM/S\\.?\\b") to "",
        Regex("(?i)\\bS/O\\b") to "",
        Regex("(?i)\\bD/O\\b") to "",
        Regex("(?i)\\bW/O\\b") to "",
        Regex("(?i)\\bMR\\.?\\b") to "Mr",
        Regex("(?i)\\bMRS\\.?\\b") to "Mrs",
        Regex("(?i)\\bDR\\.?\\b") to "Doctor",
        Regex("(?i)\\bST\\.?\\b") to "Saint"
    )

    private val DEFAULT_ENGLISH_SUFFIXES = setOf("thank you", "thank you!", "thanks", "thanks!")

    /**
     * Strips invisible control characters that break Tamil/Indic tokenization and normalizes Unicode NFC.
     */
    fun sanitizeForTts(raw: String): String {
        if (raw.isBlank()) return ""
        val nfc = try {
            Normalizer.normalize(raw, Normalizer.Form.NFC)
        } catch (_: Exception) {
            raw
        }
        return nfc
            .replace(INVISIBLE_CHARS, "")
            .replace("₹", " rupees ")
            .replace("Rs.", " rupees ")
            .replace("Rs ", " rupees ")
            .replace("&", " and ")
            .replace("/", " ")
            .replace("_", " ")
            .replace(MULTI_PUNCT, ". ")
            .replace(MULTI_SPACE, " ")
            .trim()
    }

    /**
     * Normalizes Indian payer/receiver names so ALL-CAPS bank names like "SENTHIL KUMAR" or "K. MURUGAN"
     * are spoken naturally instead of spelled out letter-by-letter.
     */
    fun normalizeIndianName(rawName: String?): String? {
        if (rawName.isNullOrBlank()) return null
        var cleaned = try {
            Normalizer.normalize(rawName, Normalizer.Form.NFC)
        } catch (_: Exception) {
            rawName
        }
        cleaned = cleaned
            .replace(INVISIBLE_CHARS, "")
            .replace(UPI_HANDLE, "")
            .replace("_", " ")
            .replace("-", " ")

        for ((pattern, replacement) in HONORIFIC_REPLACEMENTS) {
            cleaned = cleaned.replace(pattern, replacement)
        }

        // Remove dots after single initials ("K. Murugan" -> "K Murugan") so TTS doesn't pause mid-name
        cleaned = cleaned.replace(INITIAL_DOT, "$1")
        cleaned = cleaned.replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s']"), " ")
        cleaned = cleaned.replace(MULTI_SPACE, " ").trim()
        if (cleaned.isBlank()) return null

        // Convert ALL-CAPS Latin words (> 2 chars) into Title Case so TTS doesn't spell acronyms
        val words = cleaned.split(" ").map { token ->
            val isAllUpperLatin = token.length >= 2 &&
                token.all { it in 'A'..'Z' || it == '\'' }
            if (isAllUpperLatin) {
                token.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) }
            } else {
                token
            }
        }
        return words.joinToString(" ").trim().takeIf { it.isNotBlank() }
    }

    /**
     * Maps the default English "Thank you!" suffix into the native script of the selected Indian language
     * so Tamil/Hindi TTS engines stay inside one voice model without awkward mid-sentence pauses.
     */
    fun localizeDefaultSuffix(suffix: String, language: String): String {
        val trimmed = suffix.trim()
        if (!DEFAULT_ENGLISH_SUFFIXES.contains(trimmed.lowercase(Locale.ENGLISH))) {
            return sanitizeForTts(trimmed)
        }
        return when (language) {
            "ta-IN" -> "நன்றி"
            "hi-IN" -> "धन्यवाद"
            "mr-IN" -> "धन्यवाद"
            "bn-IN" -> "ধন্যবাদ"
            "te-IN" -> "ధన్యవాదాలు"
            "gu-IN" -> "આભાર"
            "kn-IN" -> "ಧನ್ಯವಾದಗಳು"
            "pa-IN" -> "ਧੰਨਵਾਦ"
            "ml-IN" -> "നന്ദി"
            else -> "Thank you"
        }
    }

    /**
     * Cleans the final spoken announcement sentence (removes duplicate punctuation, trailing spaces,
     * and invisible characters that can cause TTS engines to stall or skip).
     */
    fun finalizeUtterance(text: String): String {
        val nfc = try {
            Normalizer.normalize(text, Normalizer.Form.NFC)
        } catch (_: Exception) {
            text
        }
        return nfc
            .replace(INVISIBLE_CHARS, "")
            .replace(Regex("\\s+([,.!?।])"), "$1")
            .replace(Regex("([,.!?।]){2,}"), "$1")
            .replace(MULTI_SPACE, " ")
            .trim()
    }
}
