package app.skipwise

import android.app.job.JobScheduler
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Google Play removes apps that update themselves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayBuildTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun neverUpdatesItself() {
        // Left behind by a GitHub version that was installed before
        context.prefs().edit().putString("release", """{"tag_name":"v99.0","assets":[{"name":"SkipWise.apk","size":10,
            "browser_download_url":"https://github.com/Dszae/SkipWise/releases/download/v99.0/SkipWise.apk",
            "digest":"sha256:${"a".repeat(64)}"}]}""").commit()
        assertNull(Updates.pending(context))
        assertFalse(Updates.checkIsDue(context))
        Updates.scheduleChecks(context)
        assertEquals(0, context.getSystemService(JobScheduler::class.java).allPendingJobs.size)
    }

    @Test fun asksForNoInstallPermission() {
        val info = context.packageManager.getPackageInfo(context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS)
        assertEquals(emptyList<String>(), info.requestedPermissions!!.filter { "INSTALL" in it || "UPDATE_PACKAGES" in it })
        assertFalse(info.services.orEmpty().any { it.name == "app.skipwise.UpdateJob" })
        assertFalse(info.receivers.orEmpty().any { it.name == "app.skipwise.InstallReceiver" })
    }
}
