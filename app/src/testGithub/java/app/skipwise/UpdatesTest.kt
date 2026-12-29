package app.skipwise

import android.app.NotificationManager
import android.app.job.JobScheduler
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdatesTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val hash = "a".repeat(64)
    private fun json(tag: String, url: String = "https://github.com/Dszae/SkipWise/releases/download/$tag/SkipWise.apk") =
        """{"tag_name":"$tag","assets":[{"name":"SkipWise.apk","browser_download_url":"$url","size":10,"digest":"sha256:$hash"}]}"""

    @Test fun comparesVersionsAsNumbers() {
        assertTrue(Updates.isNewer("1.10", "1.9"))
        assertTrue(Updates.isNewer("2", "1.9.9"))
        assertTrue(Updates.isNewer("1.4.1", "1.4"))
        assertFalse(Updates.isNewer("1.4", "1.4.0"))
        assertFalse(Updates.isNewer("1.3", "1.4"))
    }

    @Test fun onlyAcceptsReleasesFromOurOwnPage() {
        assertEquals("9.1", Updates.parse(json("v9.1"))!!.version)
        assertNull(Updates.parse(json("v9.1", "https://example.com/SkipWise.apk")))
        assertNull(Updates.parse("""{"tag_name":"v9","assets":[]}"""))
        assertNull(Updates.parse("<html>"))
    }

    @Test fun offersOnlyNewerVersionsAndAnnouncesOnce() {
        context.prefs().edit().putString("release", json("v1.0")).commit()
        assertNull(Updates.pending(context))
        context.prefs().edit().putString("release", json("v99.0")).commit()
        val release = Updates.pending(context)!!
        val manager = context.getSystemService(NotificationManager::class.java)
        Updates.announce(context, release)
        assertEquals("SkipWise 99.0 is ready", manager.activeNotifications.single().notification.extras.getString("android.title"))
        manager.cancelAll()
        Updates.announce(context, release)
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test fun checksInTheBackground() {
        Updates.scheduleChecks(context)
        val job = context.getSystemService(JobScheduler::class.java).allPendingJobs.single()
        assertTrue(job.isPeriodic && job.isPersisted)
    }

    @Test fun damagedDownloadsAreThrownAway() {
        val apk = ByteArray(200_000) { it.toByte() }
        val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val lines = socket.getInputStream().bufferedReader()
                    val found = "/ok" in lines.readLine()
                    while (lines.readLine().isNotEmpty()) Unit
                    val body = if (found) apk else ByteArray(0)
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 ${if (found) "200 OK" else "404 Not Found"}\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                        flush()
                    }
                }
            }
        }
        try {
            val url = "http://127.0.0.1:${server.localPort}"
            val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
            val seen = mutableListOf<Int>()
            assertArrayEquals(apk, Updates.download(context, Release("2", "$url/ok", apk.size.toLong(), sha)) { seen += it }.readBytes())
            assertEquals(100, seen.last())
            assertThrows(IOException::class.java) { Updates.download(context, Release("2", "$url/ok", apk.size.toLong(), hash)) {} }
            assertFalse(File(context.cacheDir, "update.apk").exists())
            assertThrows(IOException::class.java) { Updates.download(context, Release("2", "$url/ok", 1000, sha)) {} }
            assertThrows(IOException::class.java) { Updates.download(context, Release("2", "$url/missing", 1000, sha)) {} }
        } finally {
            server.close()
        }
    }

    /** Reads the real release page. Runs only when LIVE is set. */
    @Test fun readsTheRealReleasePage() {
        assumeTrue(System.getenv("LIVE") != null)
        val latest = Updates.parse(Updates.releaseJson())!!
        assertEquals(latest.version, Updates.latestVersion())
        println("Live release: ${latest.version}, ${latest.size} bytes")
    }
}

/** Starts with an update already found. */
class UpdateFoundApp : OfflineApp() {
    override fun onCreate() {
        super.onCreate()
        prefs().edit().putString("release", """{"tag_name":"v99.0","assets":[{"name":"SkipWise.apk","size":10,
            "browser_download_url":"https://github.com/Dszae/SkipWise/releases/download/v99.0/SkipWise.apk",
            "digest":"sha256:${"a".repeat(64)}"}]}""").commit()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi", application = UpdateFoundApp::class)
class UpdateAlertTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String) =
        ui.waitUntil(20_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun alertComesOnceAndTheBannerStays() {
        waitFor("Import .ics file")
        val vm = ViewModelProvider(ui.activity)[RoutineViewModel::class.java]
        ui.runOnUiThread {
            vm.review(Ics.parse(javaClass.getResource("/routine.ics")!!.readText()), imported = false)
            vm.saveRoutine(vm.drafts!!)
        }
        waitFor("Update now")
        ui.onNodeWithText("Later").performClick()
        ui.onNodeWithText("Update now").assertDoesNotExist()
        ui.onNodeWithText("SkipWise 99.0 is ready").assertExists()
        assertFalse(Updates.shouldAlert(ui.activity, vm.update!!))
    }
}
