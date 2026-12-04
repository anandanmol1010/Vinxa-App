package com.anmol.vinxa.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.anmol.vinxa.core.model.DecisionStatus
import com.anmol.vinxa.core.model.MeetingSource
import com.anmol.vinxa.core.model.MeetingState
import com.anmol.vinxa.core.model.NotesStatus
import com.anmol.vinxa.core.model.SpeakerLabelStatus
import com.anmol.vinxa.core.model.TranscriptSource
import com.anmol.vinxa.core.model.TranscriptStatus

@Database(
    entities = [
        MeetingEntity::class,
        TranscriptSegmentEntity::class,
        NotesEntity::class,
        DecisionEntity::class,
        ActionItemEntity::class,
        TranscriptGapEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(EnumConverters::class)
abstract class VinxaDatabase : RoomDatabase() {
    abstract fun meetingDao(): MeetingDao

    companion object {
        const val NAME = "vinxa.db"
    }
}

/** Enums are stored by name so reordering constants never corrupts saved meetings. */
class EnumConverters {
    @TypeConverter fun fromMeetingState(v: MeetingState): String = v.name
    @TypeConverter fun toMeetingState(v: String): MeetingState = MeetingState.valueOf(v)
    @TypeConverter fun fromTranscriptStatus(v: TranscriptStatus): String = v.name
    @TypeConverter fun toTranscriptStatus(v: String): TranscriptStatus = TranscriptStatus.valueOf(v)
    @TypeConverter fun fromNotesStatus(v: NotesStatus): String = v.name
    @TypeConverter fun toNotesStatus(v: String): NotesStatus = NotesStatus.valueOf(v)
    @TypeConverter fun fromMeetingSource(v: MeetingSource): String = v.name
    @TypeConverter fun toMeetingSource(v: String): MeetingSource = MeetingSource.valueOf(v)
    @TypeConverter fun fromTranscriptSource(v: TranscriptSource): String = v.name
    @TypeConverter fun toTranscriptSource(v: String): TranscriptSource = TranscriptSource.valueOf(v)
    @TypeConverter fun fromSpeakerLabelStatus(v: SpeakerLabelStatus): String = v.name
    @TypeConverter fun toSpeakerLabelStatus(v: String): SpeakerLabelStatus = SpeakerLabelStatus.valueOf(v)
    @TypeConverter fun fromDecisionStatus(v: DecisionStatus): String = v.name
    @TypeConverter fun toDecisionStatus(v: String): DecisionStatus = DecisionStatus.valueOf(v)
}
