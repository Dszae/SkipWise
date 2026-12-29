package app.skipwise

import android.content.Context
import androidx.core.content.edit
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.sin

/** [only] says who gets the day off. Null means the whole country, and those cancel classes. */
data class PublicHoliday(val name: String, val only: String? = null)

/**
 * Nepal's public holidays, worked out for any year. The rules give every dated holiday in the government's lists for 2082 and 2083 BS.
 * shortcut: leaves out Eid, which depends on seeing the moon, and days the government adds or drops. Those need a rule here
 */
object PublicHolidays {
    private class Fixed(val month: Int, val day: Int, val name: String)
    private val nepali = listOf(
        Fixed(1, 1, "Nepali New Year"), Fixed(2, 15, "Republic Day"), Fixed(6, 3, "Constitution Day"), Fixed(9, 15, "Tamu Lhosar"),
        Fixed(9, 27, "Prithvi Jayanti"), Fixed(10, 1, "Maghe Sankranti"), Fixed(10, 16, "Martyrs' Day"), Fixed(11, 7, "Democracy Day"),
    )
    private val english = listOf(Fixed(5, 1, "Labour Day"), Fixed(12, 25, "Christmas"))

    private const val MORNING = .28
    private const val DUSK = .72

    /** A festival on a [tithi] (0 to 29 from the new moon) of a lunar [month], 1 for Baisakh. It's kept on the day that has the tithi at [time]. */
    private class Lunar(val month: Int, val tithi: Int, val name: String, val time: Double = MORNING, val only: String? = null)
    private val lunar = listOf(
        Lunar(0, 8, "Ram Navami"),
        Lunar(1, 14, "Buddha Jayanti"),
        Lunar(4, 14, "Raksha Bandhan"),
        Lunar(4, 15, "Gai Jatra", only = "Kathmandu Valley"),
        Lunar(4, 22, "Krishna Janmashtami", .78),
        Lunar(5, 2, "Teej", only = "women"),
        Lunar(5, 13, "Indra Jatra", only = "Kathmandu Valley"),
        Lunar(6, 0, "Ghatasthapana"),
        Lunar(7, 5, "Chhath"),
        Lunar(8, 14, "Udhauli and Yomari Punhi"),
        Lunar(10, 0, "Sonam Lhosar"),
        Lunar(10, 4, "Basanta Panchami"),
        Lunar(10, 28, "Maha Shivaratri", 1.0),
        Lunar(11, 0, "Gyalpo Lhosar"),
        Lunar(11, 14, "Holi", .8, "hills and mountains"),
        Lunar(11, 29, "Ghode Jatra", only = "Kathmandu Valley"),
    )

    private val years = ConcurrentHashMap<Int, Map<LocalDate, PublicHoliday>>()

    fun on(date: LocalDate): PublicHoliday? {
        // Lunar months run past the end of the Nepali year they started in
        val found = listOf(date.year - 1, date.year).mapNotNull { years.getOrPut(it) { from(it) }[date] }
        return found.find { it.only == null } ?: found.firstOrNull()
    }

    fun countrywide(date: LocalDate) = on(date).let { it != null && it.only == null }

    /** The holidays of the Nepali year that starts in April of [year]. */
    private fun from(year: Int): Map<LocalDate, PublicHoliday> {
        val all = mutableListOf<Pair<LocalDate, PublicHoliday>>()
        for (it in nepali) NepaliDate.toAd(year + 57, it.month, it.day)?.let { date -> all += date to PublicHoliday(it.name) }
        for (it in english) all += LocalDate.of(year, it.month, it.day) to PublicHoliday(it.name)
        for (it in lunar) all += festival(year, it.month, it.tithi, it.time) to PublicHoliday(it.name, it.only)
        all += festival(year, 11, 14, .8).plusDays(1) to PublicHoliday("Holi", "Terai")
        // Fulpati to the day after Tika, and Laxmi Puja to the day after Bhai Tika
        fun span(first: LocalDate, last: LocalDate, name: String) =
            generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.forEach { all += it to PublicHoliday(name) }
        span(festival(year, 6, 6, .4), festival(year, 6, 11, MORNING), "Dashain")
        span(festival(year, 6, 29, DUSK), festival(year, 7, 1, MORNING).plusDays(1), "Tihar")
        return all.groupBy({ it.first }, { it.second }).mapValues { (_, same) ->
            val country = same.filter { it.only == null }
            if (country.isEmpty()) same.first() else PublicHoliday(country.joinToString(", ") { it.name })
        }
    }

    private fun festival(year: Int, month: Int, tithi: Int, time: Double): LocalDate {
        // A lunar month is named after the solar month it starts in. When two start there, the second one has the festivals
        val monthEnd = solve(LocalDate.of(year, 4, 14).toEpochDay() + 30.44 * month, 30.0 * month, 360 / 365.2564, ::sunAmongStars)
        var newMoon = solve(monthEnd - moonAhead(monthEnd) / MOON_SPEED, 0.0, MOON_SPEED, ::moonAhead)
        if (newMoon > monthEnd) newMoon = solve(newMoon - 29.53, 0.0, MOON_SPEED, ::moonAhead)
        fun starts(n: Int) = solve(newMoon + n * .98437, n * 12.0, MOON_SPEED, ::moonAhead) + NEPAL - time
        val day = ceil(starts(tithi))
        // A short tithi can begin and end between two mornings
        return LocalDate.ofEpochDay(day.toLong() - if (starts(tithi + 1) < day) 1 else 0)
    }

    // Times are days since 1970 in UTC. Positions are in degrees, from the main terms in Meeus, Astronomical Algorithms
    private const val NEPAL = 5.75 / 24
    private const val MOON_SPEED = 12.19 // degrees a day, relative to the sun
    private const val J2000 = 10957.5 - 70 / 86400.0
    private fun sine(degrees: Double) = sin(Math.toRadians(degrees))

    private fun solve(guess: Double, target: Double, speed: Double, angle: (Double) -> Double): Double {
        var t = guess
        repeat(12) { t -= ((angle(t) - target + 180).mod(360.0) - 180) / speed }
        return t
    }

    private fun sun(t: Double): Double {
        val c = (t - J2000) / 36525
        val m = 357.5291 + 35999.0503 * c
        return 280.46076 + 36000.76983 * c + (1.914602 - .004817 * c) * sine(m) + .019993 * sine(2 * m) + .000289 * sine(3 * m)
    }

    /** Measured from the stars, as Nepali calendars do (Lahiri ayanamsa). */
    private fun sunAmongStars(t: Double) = sun(t) - 23.853 - (t - J2000) / 365.25 * .013969

    private fun moonAhead(t: Double): Double {
        val c = (t - J2000) / 36525
        val d = 297.8501921 + 445267.1114034 * c // from the sun
        val m = 357.5291092 + 35999.0502909 * c // sun's anomaly
        val a = 134.9633964 + 477198.8675055 * c // moon's anomaly
        val f = 93.272095 + 483202.0175233 * c // from the node
        val moon = 218.3164477 + 481267.88123421 * c + 6.288774 * sine(a) + 1.274027 * sine(2 * d - a) + .658314 * sine(2 * d) +
            .213618 * sine(2 * a) - .185116 * sine(m) - .114332 * sine(2 * f) + .058793 * sine(2 * d - 2 * a) +
            .057066 * sine(2 * d - m - a) + .053322 * sine(2 * d + a) + .045758 * sine(2 * d - m) - .040923 * sine(m - a) -
            .034720 * sine(d) - .030383 * sine(m + a) + .015327 * sine(2 * d - 2 * f)
        return (moon - sun(t)).mod(360.0)
    }

    private const val DONE = "holidaysDone"

    /** Cancels classes on public holidays, once each, so a class the user puts back stays. Reaches as far as reminders do. */
    suspend fun cancelClasses(context: Context, today: LocalDate) {
        if (!usesNepaliDates()) return
        val dao = RoutineDb.get(context).dao()
        val classes = Routine(dao.slotsNow()).classesBetween(today.minusDays(14), today.plusDays(180))
            .filter { countrywide(LocalDate.ofEpochDay(it.date)) }
            .associateBy { "${it.date}|${it.start}|${it.course}" }
        val done = context.prefs().getStringSet(DONE, null).orEmpty()
        dao.markNew(classes.filterKeys { it !in done }.values.toList())
        // Keeps past days too: a changed routine can come back
        if (!done.containsAll(classes.keys)) context.prefs().edit { putStringSet(DONE, done + classes.keys) }
    }

    /** After a restore, whose attendance may not have the holidays yet. */
    fun startOver(context: Context) = context.prefs().edit { remove(DONE) }
}
