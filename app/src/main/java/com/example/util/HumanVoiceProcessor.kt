package com.example.util

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.tanh

enum class VoiceEffectMode(val id: String, val label: String, val description: String) {
    WARM_HUMAN(
        id = "WARM_HUMAN",
        label = "Warm Human",
        description = "Soft, natural human warmth with smooth highs and zero metallic edge"
    ),
    NATURAL_PURE(
        id = "NATURAL_PURE",
        label = "Pure Voice",
        description = "Unmodified neural speech directly from your phone's voice engine"
    ),
    CRISP_CLEAR(
        id = "CRISP_CLEAR",
        label = "Crisp Clear",
        description = "Balanced natural clarity for noisy counters while staying human"
    );

    companion object {
        fun fromId(id: String?): VoiceEffectMode {
            return when (id?.trim()?.uppercase()) {
                "NATURAL_PURE", "NATURAL_INDIAN" -> NATURAL_PURE
                "CRISP_CLEAR", "CRISP_SHOP" -> CRISP_CLEAR
                // Seamlessly migrate any legacy robotic mode preferences to Warm Human
                "ROBOT_SOUNDBOX", "CYBER_BOT", "WARM_HUMAN", null, "" -> WARM_HUMAN
                else -> WARM_HUMAN
            }
        }
    }
}

data class WavData(
    val sampleRate: Int,
    val numChannels: Int,
    val samples: ShortArray
)

/**
 * Pure-Kotlin lightweight vocal warmth mastering processor (works offline on any Android phone).
 *
 * Unlike harsh soundbox effects, this applies gentle studio-style EQ and leveling:
 * - Removes sub-bass speaker rumble
 * - Adds subtle low-mid chest warmth (~260 Hz) for a fuller, more human-sounding voice
 * - Softens harsh metallic high frequencies (~6.5 kHz) common in basic TTS engines
 * - Smooths peaks with soft-knee leveling so speech sounds calm, clear, and natural
 */
object HumanVoiceProcessor {

    /**
     * Reads a 16-bit PCM WAV file, applies natural human vocal mastering for [mode],
     * and writes the processed WAV back to [outputFile].
     * Returns true on success, false if the input format isn't supported 16-bit PCM.
     */
    fun processWavFile(inputFile: File, outputFile: File, mode: VoiceEffectMode): Boolean {
        if (!inputFile.exists() || inputFile.length() < 44) return false
        val wav = readPcm16Wav(inputFile) ?: return false
        if (wav.samples.isEmpty()) return false

        val processed = when (mode) {
            VoiceEffectMode.NATURAL_PURE -> wav.samples
            VoiceEffectMode.WARM_HUMAN -> applyWarmHumanMastering(
                samples = wav.samples,
                sampleRate = wav.sampleRate,
                highPassHz = 75.0f,
                lowPassHz = 6200.0f,
                warmthShelfHz = 260.0f,
                warmthMix = 0.28f,
                targetHeadroom = 0.88f,
                softDrive = 1.15f
            )
            VoiceEffectMode.CRISP_CLEAR -> applyWarmHumanMastering(
                samples = wav.samples,
                sampleRate = wav.sampleRate,
                highPassHz = 95.0f,
                lowPassHz = 8200.0f,
                warmthShelfHz = 300.0f,
                warmthMix = 0.14f,
                targetHeadroom = 0.90f,
                softDrive = 1.25f
            )
        }

        writePcm16Wav(outputFile, processed, wav.sampleRate, wav.numChannels)
        return true
    }

    internal fun applyWarmHumanMastering(
        samples: ShortArray,
        sampleRate: Int,
        highPassHz: Float,
        lowPassHz: Float,
        warmthShelfHz: Float,
        warmthMix: Float,
        targetHeadroom: Float,
        softDrive: Float
    ): ShortArray {
        val sr = sampleRate.coerceAtLeast(8000).toFloat()
        val out = ShortArray(samples.size)
        val temp = FloatArray(samples.size)

        // 1. Sub-bass high-pass filter to keep phone speakers clean without thinning the voice
        val hpAlpha = 1.0f / (1.0f + (2.0f * PI.toFloat() * highPassHz / sr))
        var hpPrevIn = 0f
        var hpPrevOut = 0f

        // 2. Gentle low-pass filter to soften metallic / robotic sibilance
        val lpAlpha = (2.0f * PI.toFloat() * lowPassHz / sr) /
            (1.0f + (2.0f * PI.toFloat() * lowPassHz / sr))
        var lpState = 0f

        // 3. Low-mid warmth extractor (~260 Hz) to add natural human vocal body
        val warmthAlpha = (2.0f * PI.toFloat() * warmthShelfHz / sr) /
            (1.0f + (2.0f * PI.toFloat() * warmthShelfHz / sr))
        var warmthState = 0f

        // 4. Gentle envelope follower for calm, even loudness across soft names and numbers
        var envelope = 0f
        val attack = 0.02f
        val release = 0.0015f

        var peak = 1e-4f
        for (i in samples.indices) {
            val dry = samples[i].toFloat() / Short.MAX_VALUE.toFloat()

            // Remove sub-bass rumble
            val hp = hpAlpha * (hpPrevOut + dry - hpPrevIn)
            hpPrevIn = dry
            hpPrevOut = hp

            // Add gentle chest/body warmth
            warmthState += warmthAlpha * (hp - warmthState)
            val warmed = hp + (warmthState * warmthMix)

            // Smooth harsh digital highs
            lpState += lpAlpha * (warmed - lpState)

            // Gentle soft-knee leveling so quiet payer names stay clear without shouting
            val absSample = abs(lpState)
            envelope += (if (absSample > envelope) attack else release) * (absSample - envelope)
            val compGain = if (envelope > 0.25f) {
                (0.25f + (envelope - 0.25f) * 0.65f) / envelope
            } else {
                1.0f
            }

            // Very light warm saturation for smooth natural decay
            val mastered = tanh((lpState * compGain * softDrive).toDouble()).toFloat()
            temp[i] = mastered
            val a = abs(mastered)
            if (a > peak) peak = a
        }

        // Normalize cleanly without clipping
        val gain = (targetHeadroom / peak).coerceIn(0.6f, 1.8f)
        for (i in temp.indices) {
            out[i] = (temp[i] * gain * Short.MAX_VALUE.toFloat()).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    /**
     * Parses standard RIFF/WAVE PCM 16-bit files safely even when extra chunks (LIST, FACT, etc.) exist.
     */
    internal fun readPcm16Wav(file: File): WavData? {
        val bytes = try {
            file.readBytes()
        } catch (_: Exception) {
            return null
        }
        if (bytes.size < 44) return null
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var audioFormat = 0
        var numChannels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 0) return null
            val bodyStart = offset + 8
            if (chunkId == "fmt " && bodyStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(bodyStart).toInt() and 0xFFFF
                numChannels = buf.getShort(bodyStart + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(bodyStart + 4)
                bitsPerSample = buf.getShort(bodyStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = bodyStart
                dataSize = chunkSize.coerceAtMost((bytes.size - bodyStart).coerceAtLeast(0))
                break
            }
            val paddedSize = chunkSize + (chunkSize and 1)
            offset = bodyStart + paddedSize
        }

        if (audioFormat != 1 || bitsPerSample != 16 || numChannels <= 0 || sampleRate <= 0 || dataOffset < 0 || dataSize <= 0) {
            return null
        }

        val sampleCount = dataSize / 2
        val samples = ShortArray(sampleCount)
        buf.position(dataOffset)
        for (i in 0 until sampleCount) {
            if (buf.remaining() < 2) break
            samples[i] = buf.short
        }
        return WavData(sampleRate = sampleRate, numChannels = numChannels, samples = samples)
    }

    internal fun writePcm16Wav(file: File, samples: ShortArray, sampleRate: Int, numChannels: Int) {
        val channels = numChannels.coerceAtLeast(1)
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val subchunk2Size = samples.size * 2
        val chunkSize = 36 + subchunk2Size

        FileOutputStream(file).use { fos ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(chunkSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1.toShort())
            header.putShort(channels.toShort())
            header.putInt(sampleRate)
            header.putInt(byteRate)
            header.putShort(blockAlign.toShort())
            header.putShort(bitsPerSample.toShort())
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(subchunk2Size)
            fos.write(header.array())

            val dataBuf = ByteBuffer.allocate(subchunk2Size).order(ByteOrder.LITTLE_ENDIAN)
            for (s in samples) {
                dataBuf.putShort(s)
            }
            fos.write(dataBuf.array())
            fos.flush()
        }
    }
}
