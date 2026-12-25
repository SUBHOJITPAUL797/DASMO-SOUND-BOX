package com.example

import com.example.domain.parser.IndianNumberFormatter
import com.example.util.ChimePlayer
import com.example.util.HumanVoiceProcessor
import com.example.util.IndianSpeechNormalizer
import com.example.util.VoiceEffectMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class HumanIndianTtsTest {

    @Test
    fun voiceEffectMode_defaultsToWarmHumanAndMigratesLegacyRoboticModes() {
        assertEquals(VoiceEffectMode.WARM_HUMAN, VoiceEffectMode.fromId(null))
        assertEquals(VoiceEffectMode.WARM_HUMAN, VoiceEffectMode.fromId(""))
        assertEquals(VoiceEffectMode.WARM_HUMAN, VoiceEffectMode.fromId("UNKNOWN"))
        assertEquals(VoiceEffectMode.WARM_HUMAN, VoiceEffectMode.fromId("ROBOT_SOUNDBOX"))
        assertEquals(VoiceEffectMode.WARM_HUMAN, VoiceEffectMode.fromId("CYBER_BOT"))
        assertEquals(VoiceEffectMode.NATURAL_PURE, VoiceEffectMode.fromId("NATURAL_INDIAN"))
        assertEquals(VoiceEffectMode.NATURAL_PURE, VoiceEffectMode.fromId("NATURAL_PURE"))
        assertEquals(VoiceEffectMode.CRISP_CLEAR, VoiceEffectMode.fromId("crisp_clear"))
    }

    @Test
    fun indianNumberFormatter_tamilNumbersAreSpokenWords() {
        assertEquals("பூஜ்ஜியம்", IndianNumberFormatter.format(0.0, "ta-IN"))
        assertEquals("ஐந்து", IndianNumberFormatter.format(5.0, "ta-IN"))
        assertEquals("ஐந்நூறு", IndianNumberFormatter.format(500.0, "ta-IN"))
        assertEquals("ஆயிரம்", IndianNumberFormatter.format(1000.0, "ta-IN"))
        assertEquals("ஆயிரத்து ஐந்நூறு", IndianNumberFormatter.format(1500.0, "ta-IN"))
        assertEquals("ஒரு லட்சம்", IndianNumberFormatter.format(100000.0, "ta-IN"))
        assertEquals("ஒரு கோடி", IndianNumberFormatter.format(10000000.0, "ta-IN"))
        assertEquals("இருபத்தி ஐந்து ரூபாய் ஐம்பது பைசா", IndianNumberFormatter.format(25.50, "ta-IN"))
    }

    @Test
    fun indianNumberFormatter_preservesEnglishAndHindiContracts() {
        assertEquals("fifty", IndianNumberFormatter.format(50.0, "en-IN"))
        assertEquals("one thousand five hundred", IndianNumberFormatter.format(1500.0, "en-IN"))
        assertEquals("one lakh", IndianNumberFormatter.format(100000.0, "en-IN"))
        assertEquals("twenty five rupees and fifty paise", IndianNumberFormatter.format(25.50, "en-IN"))
        assertEquals("500", IndianNumberFormatter.format(500.0, "hi-IN"))
        assertEquals("12.75", IndianNumberFormatter.format(12.75, "hi-IN"))
    }

    @Test
    fun indianSpeechNormalizer_cleansNamesAndInvisibleChars() {
        assertEquals("Senthil Kumar", IndianSpeechNormalizer.normalizeIndianName("SENTHIL KUMAR"))
        assertEquals("K Murugan", IndianSpeechNormalizer.normalizeIndianName("K. MURUGAN"))
        assertEquals(
            "Sri Murugan Stores",
            IndianSpeechNormalizer.normalizeIndianName("M/S. SRI\u200B MURUGAN\u200C STORES")
        )
        assertEquals(
            "Karthik Raj",
            IndianSpeechNormalizer.normalizeIndianName("KARTHIK_RAJ karthik@okaxis")
        )
        assertEquals(
            "Meenakshi Private Limited",
            IndianSpeechNormalizer.normalizeIndianName("MEENAKSHI PVT. LTD.")
        )
        assertNull(IndianSpeechNormalizer.normalizeIndianName("   \u200B  "))
    }

    private fun assertNull(value: String?) {
        org.junit.Assert.assertNull(value)
    }

    @Test
    fun indianSpeechNormalizer_localizesDefaultSuffixByLanguage() {
        assertEquals("நன்றி", IndianSpeechNormalizer.localizeDefaultSuffix("Thank you!", "ta-IN"))
        assertEquals("धन्यवाद", IndianSpeechNormalizer.localizeDefaultSuffix("Thank you!", "hi-IN"))
        assertEquals("ধন্যবাদ", IndianSpeechNormalizer.localizeDefaultSuffix("Thanks!", "bn-IN"))
        assertEquals("Thank you", IndianSpeechNormalizer.localizeDefaultSuffix("Thank you!", "en-IN"))
        assertEquals("Visit again", IndianSpeechNormalizer.localizeDefaultSuffix("Visit again", "ta-IN"))
    }

    @Test
    fun indianSpeechNormalizer_sanitizesAndFinalizesUtterance() {
        assertEquals(
            "Received rupees 500 and tips.",
            IndianSpeechNormalizer.sanitizeForTts("Received\uFEFF ₹500 & tips..")
        )
        assertEquals(
            "ஐந்நூறு ரூபாய். நன்றி!",
            IndianSpeechNormalizer.finalizeUtterance("ஐந்நூறு\u200D ரூபாய் ... நன்றி !!")
        )
    }

    @Test
    fun humanVoiceProcessor_addsWarmthAndSoftensHarshHighsWithoutArtifacts() {
        val sampleRate = 24000
        val sampleCount = sampleRate / 4
        // Test signal: warm voice fundamental (220 Hz) + harsh metallic buzz (7500 Hz)
        val inputSamples = ShortArray(sampleCount) { i ->
            val t = i.toDouble() / sampleRate.toDouble()
            val signal = 0.45 * sin(2.0 * PI * 220.0 * t) + 0.30 * sin(2.0 * PI * 7500.0 * t)
            (signal * Short.MAX_VALUE).toInt().toShort()
        }

        val inputFile = File.createTempFile("human_in_", ".wav")
        val warmOut = File.createTempFile("human_warm_", ".wav")
        val crispOut = File.createTempFile("human_crisp_", ".wav")
        val pureOut = File.createTempFile("human_pure_", ".wav")
        val badFile = File.createTempFile("human_bad_", ".wav")

        try {
            HumanVoiceProcessor.writePcm16Wav(inputFile, inputSamples, sampleRate, 1)

            assertTrue(HumanVoiceProcessor.processWavFile(inputFile, warmOut, VoiceEffectMode.WARM_HUMAN))
            assertTrue(HumanVoiceProcessor.processWavFile(inputFile, crispOut, VoiceEffectMode.CRISP_CLEAR))
            assertTrue(HumanVoiceProcessor.processWavFile(inputFile, pureOut, VoiceEffectMode.NATURAL_PURE))

            val warmWav = HumanVoiceProcessor.readPcm16Wav(warmOut)!!
            val crispWav = HumanVoiceProcessor.readPcm16Wav(crispOut)!!
            val pureWav = HumanVoiceProcessor.readPcm16Wav(pureOut)!!

            assertEquals(sampleRate, warmWav.sampleRate)
            assertEquals(sampleCount, warmWav.samples.size)
            assertEquals(sampleCount, crispWav.samples.size)
            assertTrue(inputSamples.contentEquals(pureWav.samples))

            val warmPeak = warmWav.samples.maxOf { abs(it.toInt()) }
            val crispPeak = crispWav.samples.maxOf { abs(it.toInt()) }
            assertTrue("Warm voice must be clearly audible (peak=$warmPeak)", warmPeak > 10_000)
            assertTrue("Crisp voice must be clearly audible (peak=$crispPeak)", crispPeak > 10_000)

            // Confirm high-frequency metallic sine wave is attenuated relative to warm fundamental
            val highOnly = ShortArray(sampleCount) { i ->
                val t = i.toDouble() / sampleRate.toDouble()
                (0.5 * sin(2.0 * PI * 7500.0 * t) * Short.MAX_VALUE).toInt().toShort()
            }
            val lowOnly = ShortArray(sampleCount) { i ->
                val t = i.toDouble() / sampleRate.toDouble()
                (0.5 * sin(2.0 * PI * 260.0 * t) * Short.MAX_VALUE).toInt().toShort()
            }
            val highWarmed = HumanVoiceProcessor.applyWarmHumanMastering(
                highOnly, sampleRate, 75f, 6200f, 260f, 0.28f, 0.88f, 1.15f
            )
            val lowWarmed = HumanVoiceProcessor.applyWarmHumanMastering(
                lowOnly, sampleRate, 75f, 6200f, 260f, 0.28f, 0.88f, 1.15f
            )
            val highRms = rms(highWarmed)
            val lowRms = rms(lowWarmed)
            assertTrue("Low vocal warmth ($lowRms) should be richer than harsh 7.5kHz buzz ($highRms)", lowRms > highRms)

            badFile.writeText("not-a-wav")
            assertFalse(HumanVoiceProcessor.processWavFile(badFile, warmOut, VoiceEffectMode.WARM_HUMAN))
        } finally {
            inputFile.delete()
            warmOut.delete()
            crispOut.delete()
            pureOut.delete()
            badFile.delete()
        }
    }

    private fun rms(samples: ShortArray): Double {
        var sum = 0.0
        for (s in samples) {
            val v = s.toDouble()
            sum += v * v
        }
        return sqrt(sum / samples.size.coerceAtLeast(1))
    }

    @Test
    fun chimePlayer_returnsExpectedDurations() {
        assertEquals(0L, ChimePlayer.getChimeDurationMs("MUTE"))
        assertEquals(0L, ChimePlayer.getChimeDurationMs("mute"))
        assertTrue(ChimePlayer.getChimeDurationMs("PAYTM_DING_DONG") > 0L)
        assertTrue(ChimePlayer.getChimeDurationMs("CASH_BELL") > 0L)
        assertTrue(ChimePlayer.getChimeDurationMs("SYNTH_UPBEAT") > 0L)
        assertTrue(ChimePlayer.getChimeDurationMs("SYSTEM_DEFAULT") > 0L)
    }
}
