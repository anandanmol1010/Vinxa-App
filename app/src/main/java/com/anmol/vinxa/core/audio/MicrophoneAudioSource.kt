package com.anmol.vinxa.core.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * Phone microphone capture with [AudioRecord]. Callers must hold RECORD_AUDIO and have recorded
 * participant consent before calling [start].
 */
class MicrophoneAudioSource : AudioSource {

    override val sampleRate: Int = CAPTURE_SAMPLE_RATE
    private var record: AudioRecord? = null

    @SuppressLint("MissingPermission") // Permission is checked by the consent flow before a session starts.
    private fun ensureRecord(): AudioRecord {
        record?.let { return it }
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) throw AudioSourceException("This device cannot record 16 kHz mono audio (code $minBuffer).")
        val created = try {
            AudioRecord(
                // VOICE_RECOGNITION avoids call-style processing that can distort speech for transcription.
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, FRAME_BYTES * 4),
            )
        } catch (e: SecurityException) {
            throw AudioSourceException("Microphone permission is not granted.", e)
        } catch (e: IllegalArgumentException) {
            throw AudioSourceException("The microphone rejected the audio format.", e)
        }
        if (created.state != AudioRecord.STATE_INITIALIZED) {
            created.release()
            throw AudioSourceException("The microphone could not be opened. Another app may be using it.")
        }
        record = created
        return created
    }

    override fun start() {
        val r = ensureRecord()
        try {
            r.startRecording()
        } catch (e: IllegalStateException) {
            throw AudioSourceException("The microphone could not start.", e)
        }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            throw AudioSourceException("The microphone is in use by another app.")
        }
    }

    override fun read(buffer: ByteArray): Int {
        val r = record ?: throw AudioSourceException("Microphone is not open.")
        var total = 0
        while (total < buffer.size) {
            val n = r.read(buffer, total, buffer.size - total)
            if (n < 0) throw AudioSourceException("Microphone read failed (code $n).")
            if (n == 0) break
            total += n
        }
        return total
    }

    override fun stop() {
        record?.let { if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop() }
    }

    override fun release() {
        record?.let {
            runCatching { if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop() }
            it.release()
        }
        record = null
    }
}
