package app.skipwise

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Release(val version: String, val apk: String, val size: Long, val sha256: String)

/** Finds new versions on GitHub and installs them. Does nothing in the Play build. Android itself refuses any APK not signed by the same key. */
object Updates {
    private const val PAGE = "https://github.com/Dszae/SkipWise/releases/latest"
    private const val LATEST = "https://api.github.com/repos/Dszae/SkipWise/releases/latest"
    private const val DOWNLOADS = "https://github.com/Dszae/SkipWise/releases/download/"
    private const val JOB_EVERY = 6 * 60 * 60 * 1000L
    private const val JOB = 1

    fun installed(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    fun isNewer(version: String, than: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
        val (a, b) = parts(version) to parts(than)
        return (0 until maxOf(a.size, b.size)).map { (a.getOrElse(it) { 0 }).compareTo(b.getOrElse(it) { 0 }) }
            .firstOrNull { it != 0 } == 1
    }

    /** Null when the release has no APK that can be checked. */
    fun parse(json: String): Release? = runCatching {
        val release = JSONObject(json)
        val assets = release.getJSONArray("assets")
        (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") }?.let {
            Release(release.getString("tag_name").removePrefix("v"), it.getString("browser_download_url"),
                it.getLong("size"), it.getString("digest").removePrefix("sha256:"))
        }?.takeIf { it.apk.startsWith(DOWNLOADS) && it.sha256.length == 64 && it.size in 1..300_000_000 }
    }.getOrNull()

    /** The update found by the last check, if it still hasn't been installed. */
    fun pending(context: Context): Release? =
        if (!BuildConfig.SELF_UPDATE) null
        else context.prefs().getString("release", null)?.let(::parse)?.takeIf { isNewer(it.version, installed(context)) }

    /** Asks GitHub. Throws IOException when offline. */
    fun check(context: Context): Release? {
        val latest = latestVersion()
        if (isNewer(latest, installed(context)) && pending(context)?.version != latest) {
            val json = releaseJson()
            if (parse(json) == null) throw IOException("Unreadable release")
            context.prefs().edit { putString("release", json) }
        }
        context.prefs().edit { putLong("checked", System.currentTimeMillis()) }
        return pending(context)
    }

    /** Read from where the releases page redirects. GitHub's API allows only 60 requests an hour per network, too few for a college. */
    fun latestVersion(): String = open(PAGE, expect = 302).run {
        try { getHeaderField("Location").orEmpty().substringAfter("/tag/v", "") } finally { disconnect() }
    }.ifEmpty { throw IOException("No release") }

    fun releaseJson(): String =
        open(LATEST).run { try { inputStream.use { it.readBytes().decodeToString() } } finally { disconnect() } }

    /** Every time the app opens, but not again when it only rotates or comes back from the camera. */
    fun checkIsDue(context: Context) = BuildConfig.SELF_UPDATE && System.currentTimeMillis() - context.prefs().getLong("checked", 0) !in 0..60_000L

    /** True until the user has answered the alert for this version. */
    fun shouldAlert(context: Context, release: Release) = context.prefs().getString("alerted", null) != release.version

    /** The notification isn't needed any more either. */
    fun alerted(context: Context, release: Release) =
        context.prefs().edit { putString("alerted", release.version); putString("announced", release.version) }

    fun scheduleChecks(context: Context) {
        if (!BuildConfig.SELF_UPDATE) return
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(JOB)?.intervalMillis != JOB_EVERY) jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(context, UpdateJob::class.java))
                .setPeriodic(JOB_EVERY).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    }

    /** One notification per version. */
    fun announce(context: Context, release: Release) {
        if (context.prefs().getString("announced", null) == release.version) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(JOB, NotificationCompat.Builder(context, "updates")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("SkipWise ${release.version} is ready")
            .setContentText("Open the app and tap Update")
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build())
        context.prefs().edit { putString("announced", release.version) }
    }

    fun download(context: Context, release: Release, onProgress: (Int) -> Unit): File {
        val file = File(context.cacheDir, "update.apk")
        val hash = MessageDigest.getInstance("SHA-256")
        val connection = open(release.apk)
        try {
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        done += n
                        if (done > release.size) throw IOException("Too long")
                        hash.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        onProgress((done * 100 / release.size).toInt())
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (hash.digest().joinToString("") { "%02x".format(it) } != release.sha256) {
            file.delete()
            throw IOException("Download is damaged")
        }
        return file
    }

    /** Android asks the user to confirm. From version 12 it may skip that once the app has updated itself before. */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // Mutable, because Android adds the result to it
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender)
        }
        apk.delete()
    }

    private fun open(url: String, expect: Int = 200) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "SkipWise") // GitHub rejects requests without one
        instanceFollowRedirects = expect == 200
        if (responseCode != expect) { disconnect(); throw IOException("HTTP $responseCode") }
    }
}

class UpdateJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch {
            runCatching { Updates.check(this@UpdateJob)?.let { Updates.announce(this@UpdateJob, it) } }
            jobFinished(params, false) // when offline, the next check is soon enough
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> Toast.makeText(context, "The update couldn't be installed. Try again.", Toast.LENGTH_LONG).show()
        }
    }
}
