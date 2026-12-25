package com.example.domain.parser

import java.util.Locale
import kotlin.math.roundToInt

object IndianNumberFormatter {

    private val onesEn = arrayOf(
        "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen",
        "sixteen", "seventeen", "eighteen", "nineteen"
    )
    private val tensEn = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    // Authentic spoken Tamil (India) number words
    private val onesTa = arrayOf(
        "", "ஒன்று", "இரண்டு", "மூன்று", "நான்கு", "ஐந்து", "ஆறு", "ஏழு", "எட்டு", "ஒன்பது",
        "பத்து", "பதினொன்று", "பன்னிரண்டு", "பதின்மூன்று", "பதினான்கு", "பதினைந்து",
        "பதினாறு", "பதினேழு", "பதினெட்டு", "பத்தொன்பது"
    )
    private val tensTaExact = arrayOf(
        "", "பத்து", "இருபது", "முப்பது", "நாற்பது", "ஐம்பது", "அறுபது", "எழுபது", "எண்பது", "தொண்ணூறு"
    )
    private val tensTaCombine = arrayOf(
        "", "பத்து", "இருபத்தி", "முப்பத்தி", "நாற்பத்தி", "ஐம்பத்தி", "அறுபத்தி", "எழுபத்தி", "எண்பத்தி", "தொண்ணூற்றி"
    )
    private val hundredsTaExact = arrayOf(
        "", "நூறு", "இருநூறு", "முந்நூறு", "நானூறு", "ஐந்நூறு", "அறுநூறு", "எழுநூறு", "எண்ணூறு", "தொள்ளாயிரம்"
    )
    private val hundredsTaCombine = arrayOf(
        "", "நூற்றி", "இருநூற்றி", "முந்நூற்றி", "நானூற்றி", "ஐந்நூற்றி", "அறுநூற்றி", "எழுநூற்றி", "எண்ணூற்றி", "தொள்ளாயிரத்து"
    )

    fun format(amount: Double, language: String = "en-IN"): String {
        val rupees = amount.toLong()
        val paise = ((amount - rupees) * 100).roundToInt()
        val langLower = language.lowercase(Locale.ROOT)

        if (langLower.startsWith("en")) {
            val rupeePart = numberToWordsEn(rupees)
            return if (paise > 0) {
                val paisePart = numberToWordsEn(paise.toLong())
                "$rupeePart rupees and $paisePart paise"
            } else {
                rupeePart
            }
        }

        if (langLower.startsWith("ta")) {
            val rupeePart = numberToWordsTa(rupees)
            return if (paise > 0) {
                val paisePart = numberToWordsTa(paise.toLong())
                "$rupeePart ரூபாய் $paisePart பைசா"
            } else {
                rupeePart
            }
        }

        // For other regional languages, keep numeric form so native TTS engines speak them directly.
        return if (paise > 0) {
            String.format(Locale.US, "%.2f", amount)
        } else {
            rupees.toString()
        }
    }

    internal fun numberToWordsEn(n: Long): String {
        if (n == 0L) return "zero"
        if (n < 0) return "minus ${numberToWordsEn(-n)}"

        return when {
            n < 20 -> onesEn[n.toInt()]
            n < 100 -> "${tensEn[(n / 10).toInt()]}${if (n % 10 > 0) " ${onesEn[(n % 10).toInt()]}" else ""}"
            n < 1000 -> "${onesEn[(n / 100).toInt()]} hundred${if (n % 100 > 0) " ${numberToWordsEn(n % 100)}" else ""}"
            n < 100_000 -> "${numberToWordsEn(n / 1000)} thousand${if (n % 1000 > 0) " ${numberToWordsEn(n % 1000)}" else ""}"
            n < 10_000_000 -> "${numberToWordsEn(n / 100_000)} lakh${if (n % 100_000 > 0) " ${numberToWordsEn(n % 100_000)}" else ""}"
            else -> "${numberToWordsEn(n / 10_000_000)} crore${if (n % 10_000_000 > 0) " ${numberToWordsEn(n % 10_000_000)}" else ""}"
        }
    }

    /**
     * Converts amounts into authentic spoken Tamil (Indian numbering: thousand, lakh, crore)
     * so TTS engines never glitch or read raw digits in English accent.
     */
    internal fun numberToWordsTa(n: Long): String {
        if (n == 0L) return "பூஜ்ஜியம்"
        if (n < 0) return "மைனஸ் ${numberToWordsTa(-n)}"

        return when {
            n < 20 -> onesTa[n.toInt()]
            n < 100 -> {
                val ten = (n / 10).toInt()
                val rem = (n % 10).toInt()
                if (rem == 0) tensTaExact[ten] else "${tensTaCombine[ten]} ${onesTa[rem]}"
            }
            n < 1000 -> {
                val hundred = (n / 100).toInt()
                val rem = n % 100
                if (rem == 0L) hundredsTaExact[hundred] else "${hundredsTaCombine[hundred]} ${numberToWordsTa(rem)}"
            }
            n < 100_000 -> {
                val thousands = n / 1000
                val rem = n % 1000
                val prefix = if (thousands == 1L) {
                    if (rem == 0L) "ஆயிரம்" else "ஆயிரத்து"
                } else {
                    "${numberToWordsTa(thousands)} ${if (rem == 0L) "ஆயிரம்" else "ஆயிரத்து"}"
                }
                if (rem == 0L) prefix else "$prefix ${numberToWordsTa(rem)}"
            }
            n < 10_000_000 -> {
                val lakhs = n / 100_000
                val rem = n % 100_000
                val prefix = if (lakhs == 1L) {
                    if (rem == 0L) "ஒரு லட்சம்" else "ஒரு லட்சத்து"
                } else {
                    "${numberToWordsTa(lakhs)} ${if (rem == 0L) "லட்சம்" else "லட்சத்து"}"
                }
                if (rem == 0L) prefix else "$prefix ${numberToWordsTa(rem)}"
            }
            else -> {
                val crores = n / 10_000_000
                val rem = n % 10_000_000
                val prefix = if (crores == 1L) {
                    if (rem == 0L) "ஒரு கோடி" else "ஒரு கோடியே"
                } else {
                    "${numberToWordsTa(crores)} ${if (rem == 0L) "கோடி" else "கோடியே"}"
                }
                if (rem == 0L) prefix else "$prefix ${numberToWordsTa(rem)}"
            }
        }
    }
}
