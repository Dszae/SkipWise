package app.skipwise

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReportsTest {
    /** Answers one request and returns what was posted. */
    private fun post(status: String, reply: String, email: String = ""): JSONObject {
        var posted = ""
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val answering = thread {
            server.accept().use { socket ->
                val input = socket.getInputStream().bufferedReader()
                val length = generateSequence { input.readLine().ifEmpty { null } }.toList()
                    .first { it.startsWith("Content-Length", ignoreCase = true) }.substringAfter(":").trim().toInt()
                while (posted.length < length) posted += input.read().toChar()
                socket.getOutputStream().write(
                    "HTTP/1.1 $status\r\nContent-Length: ${reply.length}\r\nConnection: close\r\n\r\n$reply".toByteArray())
            }
        }
        try {
            sendReport("Tapped \"Went\"\nit closed", email, "1.6", "http://127.0.0.1:${server.localPort}")
        } finally {
            answering.join(5000)
            server.close()
        }
        return JSONObject(posted)
    }

    @Test fun sendsWhatTheFormExpects() {
        val sent = post("200 OK", """{"success":true}""")
        assertTrue(sent.getString("message").startsWith("Tapped \"Went\"\nit closed\n\nSkipWise 1.6, Android 14"))
        assertEquals("no-email-given@example.com", sent.getString("email"))
        assertEquals("a@b.com", post("200 OK", """{"success":true}""", "a@b.com").getString("email"))
    }

    @Test fun neverClaimsSuccessWhenItFailed() {
        assertThrows(TooManyReports::class.java) { post("429 Too Many Requests", "{}") }
        assertThrows(IOException::class.java) { post("500 Error", "{}") }
        assertThrows(IOException::class.java) { post("200 OK", "<html>Sign in to Wi-Fi</html>") }
    }

    /** The real form must be reachable and refuse a bad email, so nothing is delivered. Runs only when LIVE is set. */
    @Test fun realFormAnswers() {
        assumeTrue(System.getenv("LIVE") != null)
        val refused = assertThrows(IOException::class.java) { sendReport("test", "not an address", "1.6") }
        println("Live form: ${refused.message}")
        assertEquals("HTTP 400", refused.message)
    }
}
