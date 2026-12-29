package app.skipwise

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** One weekly class. Times are minutes after midnight, [day] is 1 (Monday) to 7 (Sunday). */
@Entity(tableName = "slots")
data class Slot(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val subject: String,
    val practical: Boolean = false,
    val teacher: String = "",
    val room: String = "",
    val day: Int,
    val start: Int,
    val end: Int,
    val firstDay: Long = 0, // epoch day the semester starts, 0 = no start
    val weeks: Int = 0, // 0 = no end
) {
    // Theory and practical are counted apart: if both pass the limit, the total passes too.
    val course get() = if (practical) "$subject (Practical)" else subject

    fun isOn(date: LocalDate): Boolean {
        val d = date.toEpochDay()
        return date.dayOfWeek.value == day && d >= firstDay && (weeks == 0 || d < firstDay + weeks * 7L)
    }
}

enum class Status { WENT, SKIPPED, CANCELLED }

/** Keyed by course and time, not slot id, so attendance survives importing the routine again. */
@Entity(tableName = "marks", primaryKeys = ["course", "date", "start"])
data class Mark(val course: String, val date: Long, val start: Int, val status: Status)

/** Classes that happened before the user started marking in the app. */
@Entity(tableName = "baselines")
data class Baseline(@PrimaryKey val course: String, val attended: Int, val held: Int)

/** An exam, or an assignment to hand in. The subject may be empty. */
@Entity(tableName = "deadlines")
data class Deadline(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val subject: String = "",
    val date: Long,
    val exam: Boolean = true,
    val done: Long = 0, // epoch day an assignment was finished, 0 = not yet
)

/** What was covered in one class. Keyed like [Mark], so it belongs to the class even if the routine changes. */
@Entity(tableName = "lessons", primaryKeys = ["course", "date", "start"])
data class Lesson(val course: String, val date: Long, val start: Int, val notes: String = "", val done: Boolean = false)

/** Time spent studying on one day. The subject may be empty. */
@Entity(tableName = "sessions")
data class Session(@PrimaryKey(autoGenerate = true) val id: Int = 0, val date: Long, val kind: Activity, val subject: String, val minutes: Int)

@Dao
interface RoutineDao {
    @Query("SELECT * FROM slots ORDER BY day, start") fun slots(): Flow<List<Slot>>
    @Query("SELECT * FROM slots") suspend fun slotsNow(): List<Slot>
    @Query("SELECT * FROM marks") fun marks(): Flow<List<Mark>>
    @Query("SELECT * FROM marks") suspend fun marksNow(): List<Mark>
    @Query("SELECT * FROM baselines") fun baselines(): Flow<List<Baseline>>
    @Query("SELECT * FROM baselines") suspend fun baselinesNow(): List<Baseline>
    @Upsert suspend fun mark(marks: List<Mark>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun markNew(marks: List<Mark>)
    @Delete suspend fun unmark(marks: List<Mark>)
    @Upsert suspend fun setBaseline(baseline: Baseline)
    @Insert suspend fun insertSlots(slots: List<Slot>)
    @Query("DELETE FROM slots") suspend fun clearSlots()
    @Query("DELETE FROM marks") suspend fun clearMarks()
    @Query("DELETE FROM baselines") suspend fun clearBaselines()
    @Upsert suspend fun setBaselines(baselines: List<Baseline>)
    @Query("SELECT * FROM deadlines") fun deadlines(): Flow<List<Deadline>>
    @Query("SELECT * FROM deadlines") suspend fun deadlinesNow(): List<Deadline>
    @Upsert suspend fun setDeadlines(deadlines: List<Deadline>)
    @Delete suspend fun removeDeadline(deadline: Deadline)
    @Query("DELETE FROM deadlines") suspend fun clearDeadlines()
    @Query("SELECT * FROM lessons") fun lessons(): Flow<List<Lesson>>
    @Query("SELECT * FROM lessons") suspend fun lessonsNow(): List<Lesson>
    @Upsert suspend fun setLessons(lessons: List<Lesson>)
    @Query("DELETE FROM lessons") suspend fun clearLessons()
    @Query("SELECT * FROM sessions") fun sessions(): Flow<List<Session>>
    @Query("SELECT * FROM sessions") suspend fun sessionsNow(): List<Session>
    @Upsert suspend fun setSessions(sessions: List<Session>)
    @Delete suspend fun removeSession(session: Session)
    @Query("DELETE FROM sessions") suspend fun clearSessions()

    @Transaction
    suspend fun replaceSlots(slots: List<Slot>) {
        clearSlots()
        insertSlots(slots.map { it.copy(id = 0) })
    }

    /** All or nothing, so a failure leaves the old attendance in place. */
    @Transaction
    suspend fun restore(backup: Backup) {
        clearMarks()
        clearBaselines()
        replaceSlots(backup.slots)
        mark(backup.marks)
        setBaselines(backup.baselines)
        clearDeadlines()
        setDeadlines(backup.deadlines)
        clearLessons()
        setLessons(backup.lessons)
        clearSessions()
        setSessions(backup.sessions)
    }
}

@Database(entities = [Slot::class, Mark::class, Baseline::class, Deadline::class, Lesson::class, Session::class], version = 3, exportSchema = false)
abstract class RoutineDb : RoomDatabase() {
    abstract fun dao(): RoutineDao

    companion object {
        /** 1.12 added deadlines. What's in the other tables stays as it is. */
        private val addDeadlines = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("CREATE TABLE IF NOT EXISTS `deadlines` " +
                "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subject` TEXT NOT NULL, `date` INTEGER NOT NULL, `exam` INTEGER NOT NULL)")
        }

        private val addLessons = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `deadlines` ADD COLUMN `done` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `lessons` (`course` TEXT NOT NULL, `date` INTEGER NOT NULL, `start` INTEGER NOT NULL, " +
                    "`notes` TEXT NOT NULL, `done` INTEGER NOT NULL, PRIMARY KEY(`course`, `date`, `start`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` INTEGER NOT NULL, " +
                    "`kind` TEXT NOT NULL, `subject` TEXT NOT NULL, `minutes` INTEGER NOT NULL)")
            }
        }

        @Volatile private var instance: RoutineDb? = null
        fun get(context: Context): RoutineDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, RoutineDb::class.java, "routine.db")
                .addMigrations(addDeadlines, addLessons).build().also { instance = it }
        }
    }
}

const val DEFAULT_MIN_PERCENT = 75
fun Context.prefs() = getSharedPreferences("settings", Context.MODE_PRIVATE)
fun Context.minPercent() = prefs().getInt("minPercent", DEFAULT_MIN_PERCENT)
