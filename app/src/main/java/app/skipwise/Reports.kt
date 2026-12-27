package app.skipwise

import android.os.Build
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val CONTACT_FORM = "https://www.dipeshsapkota7.com.np/api/contact"

class TooManyReports : IOException()

fun phoneDetails(version: String) = "SkipWise $version, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}"

/** Sends a problem report through the contact form on the developer's website. Throws IOException if it didn't arrive. */
fun sendReport(report: String, email: String, version: String, url: String = CONTACT_FORM) {
    val body = JSONObject()
        .put("name", "SkipWise user")
        .put("email", email.ifBlank { "no-email-given@example.com" }) // the form insists on one
        .put("subject", "SkipWise problem")
        .put("message", "$report\n\n${phoneDetails(version)}")
        .toString().toByteArray()
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.requestMethod = "POST"
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("User-Agent", "SkipWise")
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(body.size) // so a dropped connection isn't retried and sent twice
        connection.outputStream.use { it.write(body) }
        if (connection.responseCode == 429) throw TooManyReports()
        if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
        val reply = connection.inputStream.use { it.readBytes().decodeToString() }
        if (!runCatching { JSONObject(reply).getBoolean("success") }.getOrDefault(false)) throw IOException("Not accepted")
    } finally {
        connection.disconnect()
    }
}
