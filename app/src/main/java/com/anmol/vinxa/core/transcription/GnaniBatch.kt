package com.anmol.vinxa.core.transcription

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToLong

/** One diarized segment from a Gnani Batch transcript document. Times in ms from the start of the file. */
data class DiarizedSegment(val startMs: Long, val endMs: Long, val text: String, val speaker: Int?, val languageCode: String?)

sealed interface BatchResult {
    data class Success(val segments: List<DiarizedSegment>) : BatchResult
    data class Failure(val kind: BatchFailure, val message: String) : BatchResult
}

enum class BatchFailure { AUTH, CREDIT, SCOPE, RATE_LIMIT, CONFIG, NETWORK, TIMEOUT, NO_SPEECH, PROVIDER, CANCELLED }

interface RecordedTranscriptionProvider {
    /** Transcribes [file] with diarization. [onJobCreated] receives the job ID as soon as it exists (for cancel). */
    suspend fun transcribe(file: File, apiKey: String, onJobCreated: suspend (String) -> Unit = {}): BatchResult
    suspend fun cancel(jobId: String, apiKey: String)
}

/**
 * Gnani Batch transcription with speaker diarization (API_CONTRACT §2.4).
 */
class GnaniBatchProvider(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://api.vachana.ai",
    private val pollIntervalMs: Long = 10_000,
    private val maxWaitMs: Long = 180_000,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) : RecordedTranscriptionProvider {

    private val json = Json { ignoreUnknownKeys = true }

    fun config(): JsonObject = buildJsonObject {
        put("model", "prisma-v3.0")
        put("language_code", "hi-IN,en-IN")
        put("format", "transcribe")
        put("with_diarization", true)
        put("num_speakers", 4)
    }

    override suspend fun transcribe(file: File, apiKey: String, onJobCreated: suspend (String) -> Unit): BatchResult =
        withContext(Dispatchers.IO) {
            try {
                val jobId = if (file.length() <= MULTIPART_LIMIT_BYTES) createMultipart(file, apiKey) else createPresigned(file, apiKey)
                onJobCreated(jobId)
                call(Request.Builder().url("$baseUrl/stt/v3/batch/jobs/$jobId/start").post(ByteArray(0).toRequestBody()), apiKey)
                val status = poll(jobId, apiKey) ?: return@withContext BatchResult.Failure(BatchFailure.TIMEOUT, "Speaker labelling is taking too long.")
                if (status != "COMPLETED" && status != "PARTIAL_FAILURE") {
                    return@withContext BatchResult.Failure(
                        if (status == "CANCELLED") BatchFailure.CANCELLED else BatchFailure.PROVIDER,
                        "Speaker labelling failed ($status).",
                    )
                }
                val filesBody = call(
                    Request.Builder().url("$baseUrl/stt/v3/batch/jobs/$jobId/files?status=COMPLETED").get(), apiKey,
                )
                val url = parseTranscriptUrl(filesBody)
                    ?: return@withContext BatchResult.Failure(BatchFailure.NO_SPEECH, "No speech was detected in the recording.")
                // Presigned URL: no API key on this request.
                val doc = client.newCall(Request.Builder().url(url).get().build()).execute().use { r ->
                    if (!r.isSuccessful) throw HttpStatus(r.code)
                    r.body?.string().orEmpty()
                }
                BatchResult.Success(parseTranscriptDocument(doc))
            } catch (e: HttpStatus) {
                failureFor(e.code)
            } catch (e: IOException) {
                BatchResult.Failure(BatchFailure.NETWORK, "Could not reach the speech service.")
            }
        }

    override suspend fun cancel(jobId: String, apiKey: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                call(
                    Request.Builder().url("$baseUrl/stt/v3/batch/jobs/$jobId/cancel")
                        .post("""{"reason":"Deleted by user"}""".toRequestBody(JSON)),
                    apiKey,
                )
            }
        }
    }

    private fun createMultipart(file: File, apiKey: String): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("config", null, config().toString().toRequestBody(JSON))
            .addFormDataPart("files", file.name, file.asRequestBody(audioType(file)))
            .build()
        val response = call(Request.Builder().url("$baseUrl/stt/v3/batch/jobs").post(body), apiKey)
        return jobIdOf(response)
    }

    private fun createPresigned(file: File, apiKey: String): String {
        val payload = buildJsonObject {
            put("config", config())
            putJsonObject("source") {
                put("type", "direct_upload_url")
                putJsonArray("files") { add(buildJsonObject { put("filename", file.name) }) }
            }
        }
        val response = call(Request.Builder().url("$baseUrl/stt/v3/batch/v2/jobs").post(payload.toString().toRequestBody(JSON)), apiKey)
        val root = json.parseToJsonElement(response).jsonObject
        val uploadUrl = root["uploads"]?.jsonArray?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            ?: throw HttpStatus(500)
        client.newCall(Request.Builder().url(uploadUrl).put(file.asRequestBody(audioType(file))).build()).execute().use {
            if (!it.isSuccessful) throw HttpStatus(it.code)
        }
        return jobIdOf(response)
    }

    private suspend fun poll(jobId: String, apiKey: String): String? {
        var waited = 0L
        while (waited <= maxWaitMs) {
            sleep(pollIntervalMs)
            waited += pollIntervalMs
            val body = try {
                call(Request.Builder().url("$baseUrl/stt/v3/batch/jobs/$jobId").get(), apiKey)
            } catch (e: HttpStatus) {
                if (e.code == 429 || e.code >= 500) continue else throw e
            }
            val status = runCatching { json.parseToJsonElement(body).jsonObject["status"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            if (status in TERMINAL) return status
        }
        return null
    }

    private fun call(builder: Request.Builder, apiKey: String): String {
        val request = builder.header("X-API-Key-ID", apiKey).header("X-API-Request-ID", UUID.randomUUID().toString()).build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw HttpStatus(r.code)
            return r.body?.string().orEmpty()
        }
    }

    private fun jobIdOf(body: String): String =
        json.parseToJsonElement(body).jsonObject["job_id"]?.jsonPrimitive?.contentOrNull ?: throw HttpStatus(500)

    fun parseTranscriptUrl(filesBody: String): String? = runCatching {
        json.parseToJsonElement(filesBody).jsonObject["data"]!!.jsonArray
            .firstNotNullOfOrNull { it.jsonObject["transcript_url"]?.jsonPrimitive?.contentOrNull }
    }.getOrNull()

    fun parseTranscriptDocument(doc: String): List<DiarizedSegment> =
        BatchTranscriptNormalizer.normalize(json.parseToJsonElement(doc).jsonObject["segments"] as? JsonArray ?: JsonArray(emptyList()))

    private fun failureFor(code: Int) = when (code) {
        401 -> BatchResult.Failure(BatchFailure.AUTH, "Gnani rejected the API key.")
        402 -> BatchResult.Failure(BatchFailure.CREDIT, "Speech credits are exhausted.")
        403 -> BatchResult.Failure(BatchFailure.SCOPE, "This Gnani key does not have Speech-to-Text access.")
        429 -> BatchResult.Failure(BatchFailure.RATE_LIMIT, "Gnani rate limit reached. Try again shortly.")
        in 400..499 -> BatchResult.Failure(BatchFailure.CONFIG, "The speech service rejected the request (HTTP $code).")
        else -> BatchResult.Failure(BatchFailure.PROVIDER, "The speech service failed (HTTP $code).")
    }

    private fun audioType(file: File) = (if (file.extension.equals("mp3", true)) "audio/mpeg" else "audio/wav").toMediaType()

    private class HttpStatus(val code: Int) : IOException("HTTP $code")

    companion object {
        /** Direct uploads are capped at 10 MB by Gnani; leave headroom for multipart overhead. */
        const val MULTIPART_LIMIT_BYTES = 9_500_000L
        private val JSON = "application/json".toMediaType()
        private val TERMINAL = setOf("COMPLETED", "PARTIAL_FAILURE", "FAILED", "START_FAILED", "CANCELLED")
    }
}

object BatchTranscriptNormalizer {
    /**
     * Maps provider speaker IDs (0- or 1-based, -1 for none) to 0-based indices in order of first appearance,
     * drops blank segments and converts seconds to milliseconds.
     */
    fun normalize(segments: JsonArray): List<DiarizedSegment> {
        val mapping = LinkedHashMap<Int, Int>()
        return segments.mapNotNull { el: JsonElement ->
            val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val text = o["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null
            val start = o["start_time"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val end = o["end_time"]?.jsonPrimitive?.doubleOrNull ?: start
            val raw = o["speaker_id"]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
            val speaker = if (raw == null || raw < 0) null else mapping.getOrPut(raw) { mapping.size }
            DiarizedSegment(
                startMs = (start * 1000).roundToLong(),
                endMs = (end * 1000).roundToLong().coerceAtLeast((start * 1000).roundToLong()),
                text = text,
                speaker = speaker,
                languageCode = o["language_detected"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() },
            )
        }.sortedBy { it.startMs }
    }
}
