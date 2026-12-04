package com.anmol.vinxa.core.storage

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** App-private locations for meeting audio and temporary exports. Paths derive from UUIDs only. */
@Singleton
class MeetingFiles @Inject constructor(@ApplicationContext private val context: Context) {

    private val root: File get() = File(context.filesDir, "meetings")

    fun meetingDir(meetingId: String): File = File(root, requireUuid(meetingId))

    fun audioFile(meetingId: String): File = File(meetingDir(meetingId), AUDIO_NAME)

    fun relativeAudioPath(meetingId: String): String = "meetings/${requireUuid(meetingId)}/$AUDIO_NAME"

    fun resolve(relativePath: String): File = File(context.filesDir, relativePath)

    fun exportDir(meetingId: String): File = File(File(context.cacheDir, "exports"), requireUuid(meetingId))

    /** Deletes the meeting directory and its export cache. Returns false if anything could not be removed. */
    fun deleteAll(meetingId: String): Boolean {
        val dir = meetingDir(meetingId)
        val exports = exportDir(meetingId)
        val a = !dir.exists() || dir.deleteRecursively()
        val b = !exports.exists() || exports.deleteRecursively()
        return a && b && !dir.exists() && !exports.exists()
    }

    private fun requireUuid(id: String): String {
        require(UUID_REGEX.matches(id)) { "Invalid meeting id" }
        return id
    }

    companion object {
        const val AUDIO_NAME = "audio.wav"
        private val UUID_REGEX = Regex("^[0-9a-fA-F-]{36}$")
    }
}
