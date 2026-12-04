package com.anmol.vinxa.core.audio

/**
 * A blocking source of 16-bit little-endian mono PCM. Production uses the phone microphone;
 * tests replay WAV files through the same session pipeline.
 */
interface AudioSource {
    val sampleRate: Int

    /** Begins (or resumes) capture. Throws [AudioSourceException] if the device refuses. */
    fun start()

    /**
     * Blocks until up to [buffer].size bytes are available. Returns the byte count, 0 when the
     * source is exhausted (replay only), or throws [AudioSourceException] on a device error.
     */
    fun read(buffer: ByteArray): Int

    /** Pauses capture; [start] may be called again. */
    fun stop()

    /** Releases the underlying device. The source cannot be reused afterwards. */
    fun release()
}

class AudioSourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

fun interface AudioSourceFactory {
    fun create(): AudioSource
}

/** Gnani Realtime is opened with `x-sample-rate: 16000`; the microphone source never mislabels another rate. */
const val CAPTURE_SAMPLE_RATE = 16_000

/** Gnani Realtime requires exactly 1,024-byte frames: 512 samples, 32 ms at 16 kHz. */
const val FRAME_BYTES = 1_024

fun bytesToMs(bytes: Long, sampleRate: Int): Long = bytes * 1000L / (sampleRate * 2L)
