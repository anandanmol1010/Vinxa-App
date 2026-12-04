package com.anmol.vinxa.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.anmol.vinxa.core.model.MeetingState
import com.anmol.vinxa.core.model.NotesStatus
import com.anmol.vinxa.core.model.SpeakerLabelStatus
import com.anmol.vinxa.core.model.TranscriptSource
import com.anmol.vinxa.core.model.TranscriptStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MeetingDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMeeting(meeting: MeetingEntity)

    @Query("SELECT * FROM meetings WHERE state != 'DELETE_FAILED' ORDER BY createdAtUtcMs DESC")
    fun observeMeetings(): Flow<List<MeetingEntity>>

    @Query("SELECT * FROM meetings WHERE id = :id")
    fun observeMeeting(id: String): Flow<MeetingEntity?>

    @Query("SELECT * FROM meetings WHERE id = :id")
    suspend fun getMeeting(id: String): MeetingEntity?

    @Query("SELECT * FROM meetings WHERE state = :state")
    suspend fun meetingsInState(state: MeetingState): List<MeetingEntity>

    @Query("UPDATE meetings SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    @Query("UPDATE meetings SET durationMs = :durationMs WHERE id = :id")
    suspend fun updateDuration(id: String, durationMs: Long)

    @Query("UPDATE meetings SET state = :state, durationMs = :durationMs, transcriptStatus = :transcriptStatus WHERE id = :id")
    suspend fun finishCapture(id: String, state: MeetingState, durationMs: Long, transcriptStatus: TranscriptStatus)

    @Query("UPDATE meetings SET state = :state WHERE id = :id")
    suspend fun updateState(id: String, state: MeetingState)

    @Query("UPDATE meetings SET notesStatus = :status, notesError = :error WHERE id = :id")
    suspend fun updateNotesStatus(id: String, status: NotesStatus, error: String?)

    @Query("DELETE FROM meetings WHERE id = :id")
    suspend fun deleteMeeting(id: String): Int

    @Query("UPDATE meetings SET speakerLabelStatus = :status, speakerLabelError = :error WHERE id = :id")
    suspend fun updateSpeakerLabelStatus(id: String, status: SpeakerLabelStatus, error: String?)

    @Query("UPDATE meetings SET batchJobId = :jobId WHERE id = :id")
    suspend fun updateBatchJobId(id: String, jobId: String?)

    // Transcript

    /** Live segments: a repeated provider segment ID is ignored by the unique index. Returns -1 when ignored. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSegmentIgnoringDuplicates(segment: TranscriptSegmentEntity): Long

    @Query("SELECT COALESCE(MAX(ordinal), -1) FROM transcript_segments WHERE meetingId = :meetingId")
    suspend fun maxOrdinal(meetingId: String): Int

    @Query("DELETE FROM transcript_segments WHERE meetingId = :meetingId")
    suspend fun deleteSegments(meetingId: String)

    @Insert
    suspend fun insertSegments(segments: List<TranscriptSegmentEntity>)

    @Query("UPDATE meetings SET transcriptSource = :source, transcriptStatus = :status, speakerLabelStatus = :labels, speakerLabelError = NULL WHERE id = :id")
    suspend fun markTranscriptReplaced(id: String, source: TranscriptSource, status: TranscriptStatus, labels: SpeakerLabelStatus)

    /**
     * Replaces the live transcript with the diarized Batch transcript in one transaction. Existing notes
     * reference live segment IDs, so they are removed and regenerated. Returns false for a deleted meeting.
     */
    @Transaction
    suspend fun replaceTranscript(meetingId: String, segments: List<TranscriptSegmentEntity>): Boolean {
        val meeting = getMeeting(meetingId) ?: return false
        if (meeting.state == MeetingState.DELETE_FAILED) return false
        deleteSegments(meetingId)
        insertSegments(segments)
        deleteDecisions(meetingId)
        deleteActionItems(meetingId)
        deleteNotes(meetingId)
        markTranscriptReplaced(meetingId, TranscriptSource.BATCH, TranscriptStatus.COMPLETE, SpeakerLabelStatus.AVAILABLE)
        return true
    }

    @Query("DELETE FROM notes WHERE meetingId = :meetingId")
    suspend fun deleteNotes(meetingId: String)

    @Query("SELECT * FROM transcript_segments WHERE meetingId = :meetingId ORDER BY ordinal")
    fun observeSegments(meetingId: String): Flow<List<TranscriptSegmentEntity>>

    @Query("SELECT * FROM transcript_segments WHERE meetingId = :meetingId ORDER BY ordinal")
    suspend fun getSegments(meetingId: String): List<TranscriptSegmentEntity>

    @Insert
    suspend fun insertGap(gap: TranscriptGapEntity)

    @Query("SELECT * FROM transcript_gaps WHERE meetingId = :meetingId ORDER BY startMs")
    suspend fun getGaps(meetingId: String): List<TranscriptGapEntity>

    @Query("SELECT * FROM transcript_gaps WHERE meetingId = :meetingId ORDER BY startMs")
    fun observeGaps(meetingId: String): Flow<List<TranscriptGapEntity>>

    // Notes

    @Query("SELECT * FROM notes WHERE meetingId = :meetingId")
    fun observeNotes(meetingId: String): Flow<NotesEntity?>

    @Query("SELECT * FROM notes WHERE meetingId = :meetingId")
    suspend fun getNotes(meetingId: String): NotesEntity?

    @Query("SELECT * FROM decisions WHERE meetingId = :meetingId ORDER BY ordinal")
    fun observeDecisions(meetingId: String): Flow<List<DecisionEntity>>

    @Query("SELECT * FROM decisions WHERE meetingId = :meetingId ORDER BY ordinal")
    suspend fun getDecisions(meetingId: String): List<DecisionEntity>

    @Query("SELECT * FROM action_items WHERE meetingId = :meetingId ORDER BY ordinal")
    fun observeActionItems(meetingId: String): Flow<List<ActionItemEntity>>

    @Query("SELECT * FROM action_items WHERE meetingId = :meetingId ORDER BY ordinal")
    suspend fun getActionItems(meetingId: String): List<ActionItemEntity>

    @Upsert
    suspend fun upsertNotes(notes: NotesEntity)

    @Query("DELETE FROM decisions WHERE meetingId = :meetingId")
    suspend fun deleteDecisions(meetingId: String)

    @Query("DELETE FROM action_items WHERE meetingId = :meetingId")
    suspend fun deleteActionItems(meetingId: String)

    @Insert
    suspend fun insertDecisions(items: List<DecisionEntity>)

    @Insert
    suspend fun insertActionItems(items: List<ActionItemEntity>)

    /**
     * Atomically replaces the notes for a meeting. Returns false (and writes nothing) when the meeting
     * no longer exists, so a late provider response cannot resurrect a deleted meeting.
     */
    @Transaction
    suspend fun replaceNotes(
        notes: NotesEntity,
        decisions: List<DecisionEntity>,
        actions: List<ActionItemEntity>,
    ): Boolean {
        val meeting = getMeeting(notes.meetingId) ?: return false
        if (meeting.state == MeetingState.DELETE_FAILED) return false
        deleteDecisions(notes.meetingId)
        deleteActionItems(notes.meetingId)
        upsertNotes(notes)
        insertDecisions(decisions)
        insertActionItems(actions)
        updateNotesStatus(notes.meetingId, NotesStatus.READY, null)
        return true
    }

    /**
     * Keyword search across title, notes, decisions, action items and finalized transcript.
     * [pattern] must already be a LIKE pattern with `\` as the escape character.
     */
    @Query(
        """
        SELECT * FROM (
            SELECT m.id AS meetingId, m.title AS title, m.createdAtUtcMs AS createdAtUtcMs, m.durationMs AS durationMs,
                COALESCE(
                    (SELECT d.statement FROM decisions d WHERE d.meetingId = m.id AND d.statement LIKE :pattern ESCAPE '\' ORDER BY d.ordinal LIMIT 1),
                    (SELECT a.task FROM action_items a WHERE a.meetingId = m.id AND (a.task LIKE :pattern ESCAPE '\' OR a.owner LIKE :pattern ESCAPE '\') ORDER BY a.ordinal LIMIT 1),
                    (SELECT n.summary FROM notes n WHERE n.meetingId = m.id AND n.summary LIKE :pattern ESCAPE '\'),
                    (SELECT s.text FROM transcript_segments s WHERE s.meetingId = m.id AND s.text LIKE :pattern ESCAPE '\' ORDER BY s.ordinal LIMIT 1)
                ) AS snippet
            FROM meetings m
            WHERE m.state != 'DELETE_FAILED'
        )
        WHERE title LIKE :pattern ESCAPE '\' OR snippet IS NOT NULL
        ORDER BY createdAtUtcMs DESC
        """
    )
    fun search(pattern: String): Flow<List<SearchHit>>
}
