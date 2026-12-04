package com.anmol.vinxa.di

import android.content.Context
import androidx.room.Room
import com.anmol.vinxa.core.audio.AudioSourceFactory
import com.anmol.vinxa.core.audio.MicrophoneAudioSource
import com.anmol.vinxa.core.database.MeetingDao
import com.anmol.vinxa.core.database.VinxaDatabase
import com.anmol.vinxa.core.intelligence.GeminiNotesProvider
import com.anmol.vinxa.core.intelligence.NotesProvider
import com.anmol.vinxa.core.security.CredentialStore
import com.anmol.vinxa.core.transcription.GnaniBatchProvider
import com.anmol.vinxa.core.transcription.GnaniRealtimeProvider
import com.anmol.vinxa.core.transcription.LiveTranscriptionProvider
import com.anmol.vinxa.core.transcription.RecordedTranscriptionProvider
import com.anmol.vinxa.core.security.KeystoreCredentialStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): VinxaDatabase =
        Room.databaseBuilder(context, VinxaDatabase::class.java, VinxaDatabase.NAME).build()

    @Provides
    fun meetingDao(db: VinxaDatabase): MeetingDao = db.meetingDao()

    @Provides
    @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Provides
    fun audioSourceFactory(): AudioSourceFactory = AudioSourceFactory { MicrophoneAudioSource() }

    @Provides
    fun clock(): Clock = Clock.systemUTC()

    @Provides
    @Singleton
    fun liveProvider(client: OkHttpClient): LiveTranscriptionProvider = GnaniRealtimeProvider(client)

    @Provides
    @Singleton
    fun recordedProvider(client: OkHttpClient): RecordedTranscriptionProvider = GnaniBatchProvider(client)

    @Provides
    @Singleton
    fun notesProvider(client: OkHttpClient): NotesProvider = GeminiNotesProvider(client)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds
    abstract fun credentialStore(impl: KeystoreCredentialStore): CredentialStore
}
