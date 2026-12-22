package com.skydive.mobileuse.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin encoder converting raw 16-bit mono PCM bytes into a standard 44-byte
 * RIFF/WAVE payload (zero Android dependencies, JVM unit-testable).
 */
object PcmWavEncoder {
    const val HEADER_SIZE_BYTES = 44
    const val DEFAULT_SAMPLE_RATE_HZ = 16000
    const val DEFAULT_CHANNELS = 1
    const val DEFAULT_BITS_PER_SAMPLE = 16

    fun encode(
        pcmBytes: ByteArray,
        sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ,
        channels: Int = DEFAULT_CHANNELS,
        bitsPerSample: Int = DEFAULT_BITS_PER_SAMPLE,
    ): ByteArray {
        val bytesPerSample = bitsPerSample / 8
        val blockAlign = channels * bytesPerSample
        val byteRate = sampleRateHz * blockAlign
        val dataSize = pcmBytes.size
        val chunkSize = 36 + dataSize

        val buffer = ByteBuffer
            .allocate(HEADER_SIZE_BYTES + dataSize)
            .order(ByteOrder.LITTLE_ENDIAN)

        // RIFF header
        buffer.put('R'.code.toByte())
        buffer.put('I'.code.toByte())
        buffer.put('F'.code.toByte())
        buffer.put('F'.code.toByte())
        buffer.putInt(chunkSize)
        buffer.put('W'.code.toByte())
        buffer.put('A'.code.toByte())
        buffer.put('V'.code.toByte())
        buffer.put('E'.code.toByte())

        // fmt sub-chunk
        buffer.put('f'.code.toByte())
        buffer.put('m'.code.toByte())
        buffer.put('t'.code.toByte())
        buffer.put(' '.code.toByte())
        buffer.putInt(16) // Subchunk1Size for PCM
        buffer.putShort(1.toShort()) // AudioFormat = 1 (PCM)
        buffer.putShort(channels.toShort())
        buffer.putInt(sampleRateHz)
        buffer.putInt(byteRate)
        buffer.putShort(blockAlign.toShort())
        buffer.putShort(bitsPerSample.toShort())

        // data sub-chunk
        buffer.put('d'.code.toByte())
        buffer.put('a'.code.toByte())
        buffer.put('t'.code.toByte())
        buffer.put('a'.code.toByte())
        buffer.putInt(dataSize)
        buffer.put(pcmBytes)

        return buffer.array()
    }
}
