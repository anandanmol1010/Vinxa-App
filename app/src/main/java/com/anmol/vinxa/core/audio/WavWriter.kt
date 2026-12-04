package com.anmol.vinxa.core.audio

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Streams PCM16 mono audio to a WAV file. The header is written up front with placeholder sizes and
 * patched on [close]; [repairHeader] fixes files left open by process death.
 */
class WavWriter(private val file: File, private val sampleRate: Int) : AutoCloseable {

    private val raf = RandomAccessFile(file, "rw").apply {
        setLength(0)
        write(header(0, sampleRate))
    }
    var dataBytes: Long = 0
        private set

    fun write(buffer: ByteArray, length: Int) {
        raf.write(buffer, 0, length)
        dataBytes += length
    }

    override fun close() {
        raf.seek(0)
        raf.write(header(dataBytes, sampleRate))
        raf.fd.sync()
        raf.close()
    }

    companion object {
        const val HEADER_BYTES = 44

        fun header(dataBytes: Long, sampleRate: Int): ByteArray {
            val channels = 1
            val bitsPerSample = 16
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val b = ByteArray(HEADER_BYTES)
            fun str(offset: Int, s: String) = s.forEachIndexed { i, c -> b[offset + i] = c.code.toByte() }
            fun int(offset: Int, v: Long) { for (i in 0 until 4) b[offset + i] = (v shr (8 * i) and 0xFF).toByte() }
            fun short(offset: Int, v: Int) { b[offset] = (v and 0xFF).toByte(); b[offset + 1] = (v shr 8 and 0xFF).toByte() }
            str(0, "RIFF"); int(4, 36 + dataBytes); str(8, "WAVE")
            str(12, "fmt "); int(16, 16); short(20, 1); short(22, channels)
            int(24, sampleRate.toLong()); int(28, byteRate.toLong()); short(32, channels * bitsPerSample / 8); short(34, bitsPerSample)
            str(36, "data"); int(40, dataBytes)
            return b
        }

        /** Rewrites the header from the actual file length. Returns the recovered audio duration in ms. */
        fun repairHeader(file: File, sampleRate: Int): Long {
            if (!file.exists() || file.length() < HEADER_BYTES) return 0
            RandomAccessFile(file, "rw").use { raf ->
                var data = raf.length() - HEADER_BYTES
                if (data % 2 != 0L) { data -= 1; raf.setLength(HEADER_BYTES + data) }
                raf.seek(0)
                raf.write(header(data, sampleRate))
                return bytesToMs(data, sampleRate)
            }
        }
    }
}

/** Normalized 0..1 loudness of a PCM16 frame on a -60..0 dBFS scale, for the live level display. */
fun pcm16Level(buffer: ByteArray, length: Int): Float {
    val samples = length / 2
    if (samples == 0) return 0f
    var sum = 0.0
    var i = 0
    while (i + 1 < length) {
        val s = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort().toDouble()
        sum += s * s
        i += 2
    }
    val rms = sqrt(sum / samples) / Short.MAX_VALUE
    if (rms <= 0.0) return 0f
    val db = 20 * log10(rms)
    return ((db + 60) / 60).coerceIn(0.0, 1.0).toFloat()
}
