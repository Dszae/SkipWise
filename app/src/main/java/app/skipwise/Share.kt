package app.skipwise

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/** Text inside a SkipWise QR code. Attendance is only included when the user shares it with friends. */
object ShareCode {
    private const val PREFIX = "SKIPWISE1:"
    private const val MAX_BYTES = 50_000

    fun write(student: Student, withAttendance: Boolean): String {
        fun row(vararg cells: Any) = cells.joinToString("\t") { it.toString().replace(Regex("[\t\n\r]"), " ") }
        val rows = buildList {
            add(row(if (withAttendance) student.name else "", student.min, student.asOf.toEpochDay()))
            for (s in student.slots) add(row("S", s.subject, if (s.practical) 1 else 0,
                if (withAttendance) "" else s.teacher, s.room.takeUnless { withAttendance }.orEmpty(),
                s.day, s.start, s.end, s.firstDay, s.weeks))
            if (withAttendance) for ((course, t) in student.tallies) add(row("A", course, t.attended, t.held))
        }
        val zipped = ByteArrayOutputStream()
        DeflaterOutputStream(zipped).use { it.write(rows.joinToString("\n").toByteArray()) }
        return PREFIX + base45(zipped.toByteArray())
    }

    /** Null for anything that isn't a sound SkipWise code. Codes come from strangers, so nothing is trusted. */
    fun read(text: String): Student? = runCatching {
        require(text.startsWith(PREFIX))
        val bytes = InflaterInputStream(unbase45(text.removePrefix(PREFIX)).inputStream())
            .use { input -> ByteArray(MAX_BYTES + 1).let { it.copyOf(input.readFully(it)) } }
        require(bytes.size <= MAX_BYTES)
        val rows = bytes.decodeToString().split("\n").map { it.split("\t") }
        val slots = rows.filter { it[0] == "S" && it.size == 10 }.map { r ->
            Slot(subject = r[1].take(120), practical = r[2] == "1", teacher = r[3].take(120), room = r[4].take(120),
                day = r[5].toInt(), start = r[6].toInt(), end = r[7].toInt(), firstDay = r[8].toLong(), weeks = r[9].toInt())
        }
        require(slots.size in 1..100 && slots.all {
            it.subject.isNotBlank() && it.day in 1..7 && it.start in 0 until it.end && it.end <= 1440 &&
                it.firstDay in 0..100_000 && it.weeks in 0..60
        })
        val tallies = rows.drop(1).filter { it[0] == "A" }.associate { it[1] to Tally(it[2].toInt(), it[3].toInt()) }
        require(tallies.values.all { it.held <= 3000 && it.attended in 0..it.held })
        val (name, min, asOf) = rows[0]
        require(min.toInt() in 50..95 && asOf.toLong() in 0..100_000)
        Student(name.trim().take(30), slots, tallies, min.toInt(), LocalDate.ofEpochDay(asOf.toLong()))
    }.getOrNull()

    // Base45 (RFC 9285) uses only the characters QR codes pack tightest, so the squares stay big enough to scan
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    private fun base45(bytes: ByteArray) = buildString {
        for (pair in bytes.map { it.toInt() and 255 }.chunked(2)) {
            var n = pair.fold(0) { sum, byte -> sum * 256 + byte }
            repeat(pair.size + 1) { append(ALPHABET[n % 45]); n /= 45 }
        }
    }

    private fun unbase45(text: String): ByteArray = text.chunked(3).flatMap { part ->
        require(part.length > 1)
        val n = part.foldRight(0) { char, sum -> sum * 45 + ALPHABET.indexOf(char).also { require(it >= 0) } }
        require(n < if (part.length == 3) 65536 else 256)
        if (part.length == 3) listOf((n / 256).toByte(), n.toByte()) else listOf(n.toByte())
    }.toByteArray()

    private fun java.io.InputStream.readFully(into: ByteArray): Int {
        var size = 0
        while (size < into.size) { val n = read(into, size, into.size - size); if (n < 0) break; size += n }
        return size
    }
}

/** Null when there's too much to fit in one code. */
fun qrBitmap(text: String): Bitmap? = runCatching {
    val size = 900
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { if (matrix[it % size, it / size]) Color.BLACK else Color.WHITE }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}.getOrNull()

/** The weekly report as a picture in story shape. */
fun reportCard(report: WeekReport): Bitmap {
    val bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(0xFF1F4D3A.toInt())
    val cream = 0xFFF6F1E4.toInt()
    val gold = 0xFFF2B441.toInt()
    var y = 200f
    fun text(value: String, size: Float, color: Int, gap: Float, bold: Boolean = false) {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, 900).build()
        canvas.save()
        canvas.translate(90f, y)
        layout.draw(canvas)
        canvas.restore()
        y += layout.height + gap
    }
    val day = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    text("Damage report", 92f, cream, 8f, bold = true)
    text("${report.from.format(day)} to ${report.to.format(day)}", 46f, cream, 90f)
    text(report.percent?.let { "$it%" } ?: "?", 300f, gold, 0f, bold = true)
    text("total attendance", 46f, cream, 90f)
    text("Went to ${report.went}", 64f, cream, 14f)
    text("Skipped ${report.skipped}", 64f, cream, 14f)
    text("Cancelled ${report.cancelled}", 64f, cream, 14f)
    text("Freedom gained: ${report.freeMinutes / 60} h ${report.freeMinutes % 60} min", 64f, cream, 90f)
    text(report.comment, 72f, gold, 0f, bold = true)
    y = 1760f
    text("SkipWise", 46f, cream, 0f, bold = true)
    return bitmap
}

fun shareReport(context: Context, card: Bitmap) {
    val file = File(context.cacheDir, "report/skipwise-week.png").apply { parentFile!!.mkdirs() }
    file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null))
}
