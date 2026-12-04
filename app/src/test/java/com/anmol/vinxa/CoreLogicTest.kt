package com.anmol.vinxa

import com.anmol.vinxa.core.audio.WavWriter
import com.anmol.vinxa.core.audio.bytesToMs
import com.anmol.vinxa.core.audio.pcm16Level
import com.anmol.vinxa.core.intelligence.NotesValidator
import com.anmol.vinxa.core.model.DecisionStatus
import com.anmol.vinxa.core.search.likePattern
import com.anmol.vinxa.core.transcription.BatchTranscriptNormalizer
import com.anmol.vinxa.core.transcription.GnaniRealtimeParser
import com.anmol.vinxa.core.transcription.LiveEvent
import com.anmol.vinxa.core.transcription.LiveTranscriptAssembler
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GnaniRealtimeParserTest {
    @Test fun parsesTranscript() {
        val e = GnaniRealtimeParser.parse(
            """{"type":"transcript","text":" Testing Friday tak ho jayegi. ","audio_duration_ms":2340,"segment_id":"r-seg-3",
               "segment_index":3,"latency":320,"utterance_id":"u7","detected_language_code":"hi-IN","is_final":true}""",
        ) as LiveEvent.Final
        assertEquals("Testing Friday tak ho jayegi.", e.text)
        assertEquals(2340L, e.audioDurationMs)
        assertEquals("r-seg-3", e.segmentId)
        assertEquals("hi-IN", e.languageCode)
    }

    @Test fun parsesControlMessagesAndIgnoresUnknown() {
        assertTrue(GnaniRealtimeParser.parse("""{"type":"connected","config":{"sample_rate":16000}}""") is LiveEvent.Connected)
        assertTrue(GnaniRealtimeParser.parse("""{"type":"speech_start","utterance_id":"u1"}""") is LiveEvent.SpeechStarted)
        assertTrue(GnaniRealtimeParser.parse("""{"type":"processing"}""") === LiveEvent.Processing)
        assertTrue(GnaniRealtimeParser.parse("""{"type":"error","message":"x"}""") is LiveEvent.ProviderError)
        assertNull(GnaniRealtimeParser.parse("""{"type":"settings_updated"}"""))
        assertNull(GnaniRealtimeParser.parse("not json"))
        assertNull(GnaniRealtimeParser.parse("""{"type":"transcript","text":"no id"}"""))
    }
}

class LiveTranscriptAssemblerTest {
    private val rate = 16_000
    private fun bytes(ms: Long) = ms * rate * 2 / 1000
    private fun final(id: String, idx: Int, text: String, dur: Long = 1000, utt: String? = null) =
        LiveEvent.Final(id, idx, utt, text, dur, 100, "en-IN")

    @Test fun placesUtteranceAtSpeechStartOnSessionTimeline() {
        val a = LiveTranscriptAssembler(rate)
        a.onEvent(LiveEvent.SpeechStarted("u1"), streamBaseMs = 60_000, sentBytes = bytes(2_000))
        val seg = a.onEvent(final("s-1", 1, "hello", 1500, "u1"), 60_000, bytes(4_000))!!
        assertEquals(62_000L, seg.startMs)
        assertEquals(63_500L, seg.endMs)
    }

    @Test fun dropsDuplicateAndOutOfOrderSegments() {
        val a = LiveTranscriptAssembler(rate)
        assertNotNull(a.onEvent(final("s-1", 1, "one"), 0, bytes(2000)))
        assertNull(a.onEvent(final("s-1", 1, "one"), 0, bytes(2100)))   // repeated id
        assertNotNull(a.onEvent(final("s-3", 3, "three"), 0, bytes(5000)))
        assertNull(a.onEvent(final("s-2", 2, "two"), 0, bytes(5100)))   // older index
        assertEquals(2, a.droppedDuplicates)
    }

    @Test fun ignoresBlankTranscriptAndTracksActivity() {
        val a = LiveTranscriptAssembler(rate)
        a.onEvent(LiveEvent.SpeechStarted(null), 0, 0)
        assertEquals(com.anmol.vinxa.core.transcription.LiveActivity.LISTENING, a.activity)
        a.onEvent(LiveEvent.Processing, 0, 0)
        assertEquals(com.anmol.vinxa.core.transcription.LiveActivity.TRANSCRIBING, a.activity)
        assertNull(a.onEvent(final("s-1", 1, "   "), 0, bytes(1000)))
        assertEquals(com.anmol.vinxa.core.transcription.LiveActivity.IDLE, a.activity)
    }

    @Test fun newStreamResetsIndexButKeepsIdDedup() {
        val a = LiveTranscriptAssembler(rate)
        a.onEvent(final("a-seg-1", 1, "first"), 0, bytes(1000))
        a.newStream()
        assertNotNull(a.onEvent(final("b-seg-1", 1, "second"), 840_000, bytes(1000)))
        assertNull(a.onEvent(final("a-seg-1", 1, "first"), 840_000, bytes(1200)))
    }
}

class BatchNormalizerTest {
    @Test fun mapsSpeakersByFirstAppearanceAndDropsBlank() {
        val arr = Json.parseToJsonElement(
            """[{"start_time":4.2,"end_time":9.43,"text":"हाँ, बताइए","speaker_id":2},
                {"start_time":0,"end_time":4.2,"text":"Namaste","speaker_id":1},
                {"start_time":9.43,"end_time":12.16,"text":"EMI 15 tarikh","speaker_id":1},
                {"start_time":12.2,"end_time":13,"text":"","speaker_id":-1},
                {"start_time":13,"end_time":14,"text":"noise","speaker_id":-1}]""",
        ).jsonArray
        val out = BatchTranscriptNormalizer.normalize(arr)
        assertEquals(4, out.size)
        assertEquals(listOf(0L, 4200L, 9430L, 13000L), out.map { it.startMs })
        // speaker 2 appeared first in the document → index 0; speaker 1 → index 1; -1 → null
        assertEquals(listOf(1, 0, 1, null), out.map { it.speaker })
    }
}

class NotesValidatorTest {
    private val ids = setOf("s1", "s2")

    @Test fun acceptsValidNotesAndFiltersUnknownIds() {
        val n = NotesValidator.validate(
            """{"summary":"Budget agreed at 60k.","decisions":[{"statement":"Budget is 60k","status":"confirmed","sourceSegmentIds":["s2","s9"]}],
               "actionItems":[{"task":"Finish testing","owner":null,"deadlineRaw":"Friday","dueDate":"Friday","dueTime":"25:00","sourceSegmentIds":["s1"]}]}""",
            ids, "m",
        )!!
        assertEquals(DecisionStatus.CONFIRMED, n.decisions.single().status)
        assertEquals(listOf("s2"), n.decisions.single().sourceSegmentIds)
        val a = n.actions.single()
        assertNull(a.owner)
        assertEquals("Friday", a.deadlineRaw)
        assertNull(a.dueDate)   // not ISO
        assertNull(a.dueTime)   // invalid time
    }

    @Test fun rejectsMalformedOutput() {
        assertNull(NotesValidator.validate("not json", ids, "m"))
        assertNull(NotesValidator.validate("""{"summary":"x","decisions":[]}""", ids, "m"))
        assertNull(NotesValidator.validate("""{"summary":"","decisions":[],"actionItems":[]}""", ids, "m"))
        assertNull(NotesValidator.validate("""{"summary":"x","decisions":[{"statement":"a","status":"maybe","sourceSegmentIds":[]}],"actionItems":[]}""", ids, "m"))
    }

    @Test fun emptyListsAreValid() {
        val n = NotesValidator.validate("""{"summary":"Short chat.","decisions":[],"actionItems":[]}""", ids, "m")!!
        assertTrue(n.decisions.isEmpty() && n.actions.isEmpty())
    }
}

class SearchAndAudioTest {
    @Test fun likePatternEscapesWildcards() {
        assertEquals("%50\\%\\_off\\\\%", likePattern("50%_off\\"))
        assertEquals("%बजट%", likePattern("बजट"))
    }

    @Test fun wavHeaderIsPatchedAndRepaired() {
        val f = File.createTempFile("vinxa", ".wav")
        WavWriter(f, 16_000).use { w -> w.write(ByteArray(3200), 3200) }
        val h = ByteBuffer.wrap(f.readBytes(), 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(3200, h.getInt(40))
        assertEquals(36 + 3200, h.getInt(4))
        // Simulate process death: append data without fixing the header, then repair.
        f.appendBytes(ByteArray(32_000))
        assertEquals(1100L, WavWriter.repairHeader(f, 16_000))
        f.delete()
    }

    @Test fun levelIsZeroForSilenceAndHighForLoudSignal() {
        assertEquals(0f, pcm16Level(ByteArray(1024), 1024))
        val loud = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN).apply { repeat(512) { putShort(if (it % 2 == 0) 20000 else -20000) } }.array()
        assertTrue(pcm16Level(loud, 1024) > 0.9f)
        assertEquals(32L, bytesToMs(1024, 16_000))
    }
}
