package com.skydive.mobileuse

import com.skydive.mobileuse.audio.PcmWavEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmWavEncoderTest {

    @Test
    fun encodesValidRiffWaveHeaderAndPreservesPcmPayload() {
        val pcm = byteArrayOf(0x01, 0x02, 0x7F, 0x00, 0x00, 0x80.toByte(), 0x55, 0xAA.toByte())
        val wav = PcmWavEncoder.encode(
            pcmBytes = pcm,
            sampleRateHz = 16000,
            channels = 1,
            bitsPerSample = 16,
        )

        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))

        val buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + pcm.size, buf.getInt(4)) // ChunkSize
        assertEquals(16, buf.getInt(16)) // Subchunk1Size (PCM)
        assertEquals(1.toShort(), buf.getShort(20)) // AudioFormat (PCM)
        assertEquals(1.toShort(), buf.getShort(22)) // NumChannels (mono)
        assertEquals(16000, buf.getInt(24)) // SampleRate
        assertEquals(32000, buf.getInt(28)) // ByteRate = 16000 * 1 * 2
        assertEquals(2.toShort(), buf.getShort(32)) // BlockAlign = 1 * 2
        assertEquals(16.toShort(), buf.getShort(34)) // BitsPerSample
        assertEquals(pcm.size, buf.getInt(40)) // Subchunk2Size

        val payload = wav.copyOfRange(44, wav.size)
        assertArrayEquals(pcm, payload)
    }
}
