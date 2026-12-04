package com.anmol.vinxa.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.anmol.vinxa.core.model.DecisionStatus
import com.anmol.vinxa.core.model.MeetingSource
import com.anmol.vinxa.core.model.MeetingState
import com.anmol.vinxa.core.model.NotesStatus
import com.anmol.vinxa.core.model.SpeakerLabelStatus
import com.anmol.vinxa.core.model.TranscriptSource
import com.anmol.vinxa.core.model.TranscriptStatus

@Entity(tableName = "meetings", indices = [Index("createdAtUtcMs")])
data class MeetingEntity(
    @PrimaryKey val id: String,
    val title: String,
    val meetingSource: MeetingSource = MeetingSource.IN_PERSON,
    val createdAtUtcMs: Long,
    val timezoneId: String,
    val durationMs: Long,
    val state: MeetingState,
    val transcriptStatus: TranscriptStatus,
    val transcriptSource: TranscriptSource = TranscriptSource.LIVE,
    val speakerLabelStatus: SpeakerLabelStatus = SpeakerLabelStatus.PENDING,
    val speakerLabelError: String? = null,
    /** Gnani Batch job, kept so a delete during processing can cancel it. */
    val batchJobId: String? = null,
    val notesStatus: NotesStatus,
    val notesError: String?,
    val audioRelativePath: String?,
    val audioSampleRate: Int,
    val consentAtUtcMs: Long,
    val consentNoticeVersion: Int,
    /** Reserved for Milestone R1 (Recall.ai online meetings). */
    val recallBotId: String? = null,
    val onlineStatus: String? = null,
    val meetingPlatform: String? = null,
)

@Entity(
    tableName = "transcript_segments",
    foreignKeys = [ForeignKey(MeetingEntity::class, ["id"], ["meetingId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["meetingId", "ordinal"], unique = true), Index(value = ["meetingId", "providerSegmentId"], unique = true)],
)
data class TranscriptSegmentEntity(
    @PrimaryKey val id: String,
    val meetingId: String,
    val ordinal: Int,
    val speaker: Int?,
    val speakerName: String? = null,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val source: TranscriptSource,
    /** Gnani live `segment_id`; unique per meeting so a repeated message can never insert twice. */
    val providerSegmentId: String? = null,
    val languageCode: String? = null,
)

@Entity(
    tableName = "notes",
    foreignKeys = [ForeignKey(MeetingEntity::class, ["id"], ["meetingId"], onDelete = ForeignKey.CASCADE)],
)
data class NotesEntity(
    @PrimaryKey val meetingId: String,
    val summary: String,
    val provider: String,
    val model: String,
    val schemaVersion: Int,
    val generatedAtUtcMs: Long,
    val basedOnIncompleteTranscript: Boolean,
    val speakerLabelsAvailable: Boolean,
)

@Entity(
    tableName = "decisions",
    foreignKeys = [ForeignKey(MeetingEntity::class, ["id"], ["meetingId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("meetingId")],
)
data class DecisionEntity(
    @PrimaryKey val id: String,
    val meetingId: String,
    val ordinal: Int,
    val statement: String,
    val status: DecisionStatus,
    /** Comma-separated transcript segment IDs belonging to the same meeting. */
    val sourceSegmentIds: String,
)

@Entity(
    tableName = "action_items",
    foreignKeys = [ForeignKey(MeetingEntity::class, ["id"], ["meetingId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("meetingId")],
)
data class ActionItemEntity(
    @PrimaryKey val id: String,
    val meetingId: String,
    val ordinal: Int,
    val task: String,
    val owner: String?,
    val deadlineRaw: String?,
    val dueDate: String?,
    val dueTime: String?,
    val sourceSegmentIds: String,
)

@Entity(
    tableName = "transcript_gaps",
    foreignKeys = [ForeignKey(MeetingEntity::class, ["id"], ["meetingId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("meetingId")],
)
data class TranscriptGapEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val meetingId: String,
    val startMs: Long,
    val endMs: Long?,
    val reason: String,
)

/** Row returned by keyword search: one per meeting, with the first matching text for context. */
data class SearchHit(
    val meetingId: String,
    val title: String,
    val createdAtUtcMs: Long,
    val durationMs: Long,
    val snippet: String?,
)
