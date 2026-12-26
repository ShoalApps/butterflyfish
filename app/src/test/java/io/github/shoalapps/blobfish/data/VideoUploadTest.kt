package io.github.shoalapps.blobfish.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress

class VideoUploadTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val file = File.createTempFile("video", ".mp4").apply { writeBytes(ByteArray(200_000) { it.toByte() }) }
    private val statuses = ArrayDeque<String>()
    private var asked = ""
    private var got = ByteArray(0)

    @After fun stop() { server.stop(0); file.delete() }

    private fun service(code: Int, answer: String): VideoService {
        server.createContext("/") { x ->
            val upload = x.requestURI.path.endsWith("uploadVideo")
            if (upload) { asked = "${x.requestMethod} ${x.requestURI.query} ${x.requestHeaders.getFirst("Authorization")} ${x.requestHeaders.getFirst("Content-Type")}"; got = x.requestBody.readBytes() }
            val body = (if (upload) answer else statuses.removeFirst()).toByteArray()
            x.sendResponseHeaders(if (upload) code else 200, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        server.start()
        return VideoService(OkHttpClient(), "http://127.0.0.1:${server.address.port}", pause = 1)
    }

    private fun send(service: VideoService, uploaded: MutableList<Float> = mutableListOf(), ready: MutableList<Float> = mutableListOf()) =
        runBlocking { service.upload("did:me", "secret", file, "video/mp4", { uploaded += it }, { ready += it }) }

    @Test fun `sends the file and waits until it is ready`() {
        statuses += listOf("""{"jobStatus":{"jobId":"j","state":"JOB_STATE_ENCODING","progress":40}}""", """{"jobStatus":{"jobId":"j","state":"JOB_STATE_COMPLETED","blob":{"size":7}}}""")
        val uploaded = mutableListOf<Float>(); val ready = mutableListOf<Float>()
        val blob = send(service(200, """{"jobId":"j","state":"JOB_STATE_CREATED"}"""), uploaded, ready)
        assertEquals(7, blob.int("size"))
        assertArrayEquals(file.readBytes(), got)
        assertTrue(asked, asked.startsWith("POST did=did:me&name=") && asked.endsWith(".mp4 Bearer secret video/mp4"))
        assertEquals(1f, uploaded.last()); assertEquals(listOf(0f, .4f), ready)
    }

    @Test fun `a video sent before is found again`() {
        statuses += """{"jobStatus":{"jobId":"j","state":"JOB_STATE_COMPLETED","blob":{"size":7}}}"""
        assertEquals(7, send(service(409, """{"error":"already_exists","jobId":"j"}""")).int("size"))
    }

    @Test fun `says why when it is refused or fails`() {
        val service = service(400, """{"error":"too_long","message":"Too long"}""")
        try { send(service); fail() } catch (e: AtpException) { assertEquals("Too long", e.message) }
    }

    @Test fun `says why when it can't be made ready`() {
        statuses += """{"jobStatus":{"jobId":"j","state":"JOB_STATE_FAILED","message":"No picture in it"}}"""
        try { send(service(200, """{"jobId":"j","state":"JOB_STATE_CREATED"}""")); fail() } catch (e: AtpException) { assertEquals("No picture in it", e.message) }
    }

    @Test fun `only makes smaller what needs it`() {
        assertNull(VideoRules.smaller("video/mp4", 9_000_000, 3_000))
        // A minute from a phone's camera, and one that's already modest.
        assertEquals(VideoRules.Smaller(4_000_000, 1080), VideoRules.smaller("video/mp4", 130_000_000, 60_000))
        assertNull(VideoRules.smaller("video/mp4", 30_000_000, 60_000))
        assertEquals(1080, VideoRules.smaller("video/webm", 1_000, 1_000)!!.shortSide)
        // The longest still has to fit.
        val long = VideoRules.smaller("video/mp4", 1_300_000_000, VideoRules.LONGEST_MS)!!
        assertEquals(720, long.shortSide)
        assertTrue(long.bitrate / 8L * 600 < VideoRules.MOST_BYTES * 8 / 10)
    }

    @Test fun `goes into the post, with a quote too`() {
        val video = VideoAttachment(buildJsonObject { put("size", 7) }, "A fish", 1920, 1080)
        val alone = PostRecords.embed(emptyList(), null, video)!!
        assertEquals("app.bsky.embed.video", alone.str("\$type")); assertEquals("A fish", alone.str("alt"))
        assertEquals(1920, alone["aspectRatio"].obj.int("width"))
        val both = PostRecords.embed(emptyList(), Ref("at://a", "c"), video)!!
        assertEquals("app.bsky.embed.recordWithMedia", both.str("\$type")); assertEquals(alone, both["media"])
    }
}
