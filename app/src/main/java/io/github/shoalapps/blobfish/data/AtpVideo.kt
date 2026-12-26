package io.github.shoalapps.blobfish.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.File
import java.util.concurrent.TimeUnit

/** What Bluesky takes, and what to turn a phone's video into so it fits. */
object VideoRules {
    /** Bluesky's own limit. */
    const val LONGEST_MS = 10 * 60_000L
    /** The most to send in one go. */
    const val MOST_BYTES = 100_000_000L
    /** Phones make files several times bigger than they need to be; below this it isn't worth redoing one. */
    private const val SMALL_BYTES = 10_000_000L
    private const val GOOD_BITRATE = 4_000_000L
    /** Sent as they are if they can't be made smaller. */
    private val TYPES = setOf("video/mp4", "video/mpeg", "video/webm", "video/quicktime")

    /** How to redo a video: bits a second, and how many pixels its short side may have. */
    data class Smaller(val bitrate: Int, val shortSide: Int)

    fun sendable(mime: String, bytes: Long) = mime in TYPES && bytes <= MOST_BYTES

    /** Null to send it as it is. */
    fun smaller(mime: String, bytes: Long, ms: Long): Smaller? {
        val seconds = (ms / 1000).coerceAtLeast(1)
        if (mime == "video/mp4" && (bytes <= SMALL_BYTES || bytes <= MOST_BYTES && bytes * 8 / seconds <= GOOD_BITRATE * 5 / 4)) return null
        // Leaves room for the sound, and for encoders that go over what they're asked.
        val fits = MOST_BYTES * 7 / 10 * 8 / seconds
        val bitrate = minOf(GOOD_BITRATE, fits)
        return Smaller(bitrate.toInt(), if (bitrate < 2_500_000) 720 else 1080)
    }
}

/** A video that's been uploaded, for a post to point to. */
data class VideoAttachment(val blob: JsonObject, val alt: String, val width: Int, val height: Int)

/** A file sent bit by bit, saying how far it is (0 to 1), so a big one never has to fit in memory. */
internal class FileBody(private val file: File, private val mime: String, private val onProgress: (Float) -> Unit) : RequestBody() {
    override fun contentType() = mime.toMediaType()
    override fun contentLength() = file.length()
    override fun writeTo(sink: BufferedSink) {
        val total = file.length().coerceAtLeast(1)
        file.source().use { from ->
            var sent = 0L
            while (true) {
                val n = from.read(sink.buffer, 64 * 1024)
                if (n < 0) break
                sink.emitCompleteSegments()
                sent += n
                onProgress(sent.toFloat() / total)
            }
        }
    }
}

/** Bluesky's video service, which gets a video ready to play and puts it with your account's files. */
internal class VideoService(http: OkHttpClient, private val base: String = "https://video.bsky.app", private val pause: Long = 1_500) {
    private val http = http.newBuilder().readTimeout(3, TimeUnit.MINUTES).writeTimeout(1, TimeUnit.MINUTES).build()
    private val json = Json { ignoreUnknownKeys = true }

    private fun ask(request: Request): Pair<Int, JsonObject> = http.newCall(request).execute().use { r ->
        r.code to runCatching { json.parseToJsonElement(r.body!!.string()) as JsonObject }.getOrDefault(JsonObject(emptyMap()))
    }

    /** The finished video's blob. [token] lets the service put it with the account's files. */
    suspend fun upload(did: String, token: String, file: File, mime: String, onUploaded: (Float) -> Unit, onReady: (Float) -> Unit): JsonObject = withContext(Dispatchers.IO) {
        val url = "$base/xrpc/app.bsky.video.uploadVideo".toHttpUrl().newBuilder().addQueryParameter("did", did)
            .addQueryParameter("name", "${java.util.UUID.randomUUID()}.${if (mime == "video/quicktime") "mov" else mime.substringAfter('/')}").build()
        val (code, answer) = ask(Request.Builder().url(url).header("Authorization", "Bearer $token").post(FileBody(file, mime, onUploaded)).build())
        // Sent before: it answers with an error, but also with the job that has the video.
        val job = answer["jobStatus"].obj ?: answer
        val id = job.str("jobId")
        if (code !in 200..299 && (id == null || code != 409)) throw AtpException(code, answer.str("message") ?: "Bluesky couldn't take this video. Try again later.", answer.str("error"))
        waitFor(id, job, onReady)
    }

    private suspend fun waitFor(id: String?, first: JsonObject, onReady: (Float) -> Unit): JsonObject {
        var job = first
        var missed = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            job["blob"].obj?.let { return it }
            if (job.str("state") == "JOB_STATE_FAILED" || id.isNullOrEmpty())
                throw AtpException(500, job.str("message") ?: "Bluesky couldn't get this video ready. Try another one.", job.str("error"))
            onReady(job.int("progress") / 100f)
            delay(pause)
            val now = try {
                val (status, answer) = ask(Request.Builder().url("$base/xrpc/app.bsky.video.getJobStatus".toHttpUrl().newBuilder().addQueryParameter("jobId", id).build()).build())
                answer["jobStatus"].obj?.takeIf { status in 200..299 }
            } catch (_: java.io.IOException) { null }
            if (now != null) { job = now; missed = 0 }
            else if (++missed > 20) throw AtpException(503, "Bluesky isn't answering about this video. Try again later.")
        }
    }
}

/**
 * Uploads a video. Where your server can't vouch for you to Bluesky's video service, the video goes
 * straight to that server; Bluesky then only gets it ready to play after the post is up.
 */
internal suspend fun Atp.uploadVideo(service: VideoService, file: File, mime: String, onUploaded: (Float) -> Unit, onReady: (Float) -> Unit): JsonObject {
    val s = requireSession()
    val token = try {
        call("GET", "com.atproto.server.getServiceAuth", mapOf("aud" to "did:web:" + s.pds.toHttpUrl().host, "lxm" to "com.atproto.repo.uploadBlob",
            "exp" to "${System.currentTimeMillis() / 1000 + 30 * 60}"), sendQueued = true).str("token")
    } catch (e: CancellationException) { throw e } catch (e: AtpException) {
        // Only when the server doesn't know how; a sign-in that ran out is the person's to know about.
        if (e.status != 404 && e.status != 501 && e.error != "MethodNotImplemented") throw e
        null
    }
    return if (token != null) service.upload(s.did, token, file, mime, onUploaded, onReady)
    else uploadBlob(FileBody(file, mime, onUploaded), "Couldn't upload the video")
}
