package app.todoloo.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import app.todoloo.domain.TaskList

/**
 * The app's SQLite database, file [FILE_NAME]. Version 1; the schema of every version is
 * exported to `app/schemas` so later versions can write and test migrations.
 *
 * The Inbox row is inserted whenever the database is opened and missing, so it exists from
 * the first query on and can never be lost.
 */
@Database(
    entities = [ListEntity::class, TaskEntity::class, StepEntity::class, SettingEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class TodolooDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun steps(): StepDao
    abstract fun lists(): ListDao
    abstract fun settings(): SettingDao

    companion object {
        const val FILE_NAME = "todoloo.db"

        /**
         * The database on the phone. Building it does not open the file; Room opens it on
         * the first query, off the main thread.
         */
        fun onDisk(context: Context): TodolooDatabase =
            Room.databaseBuilder(context.applicationContext, TodolooDatabase::class.java, FILE_NAME)
                .addCallback(EnsureInbox)
                .build()

        /** A database that lives only in memory, for tests. */
        fun inMemory(context: Context): TodolooDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, TodolooDatabase::class.java)
                .addCallback(EnsureInbox)
                .build()
    }

    /** Inserts the Inbox row when it is missing. */
    private object EnsureInbox : Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) {
            db.execSQL(
                "INSERT OR IGNORE INTO lists (id, name, position, isInbox) VALUES (?, ?, 0, 1)",
                arrayOf<Any>(TaskList.INBOX_ID, TaskList.INBOX_NAME),
            )
        }
    }
}
