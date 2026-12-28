package app.todoloo.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.todoloo.domain.TaskList

/**
 * Version 1 had an Inbox (list 1) and every task was in a list. Version 2 has no Inbox:
 * Home is list 1 and the default list, and a task may be in no list. It also adds the
 * colour of a list, the hand-set position and repeat limit of a task, and steps under
 * steps.
 *
 * The Inbox becomes Home. When there already was a list called Home, in any capitals, its
 * tasks and its name move onto list 1, so the two are one list. Every task and step keeps
 * its id, since reminders are tied to task ids. JsonBackupService does the same to an
 * older backup.
 *
 * Room runs this in one transaction, with foreign keys off, and checks the result against
 * the version 2 schema: either the whole upgrade happens or none of it.
 */
internal object Migration1To2 : Migration(1, 2) {

    override fun migrate(db: SupportSQLiteDatabase) {
        // The highest id ever given out, so the id of a deleted task is still never reused.
        val lastListId = lastId(db, "lists")
        val lastTaskId = lastId(db, "tasks")

        upgradeLists(db)
        upgradeTasks(db)

        db.execSQL(
            "ALTER TABLE `steps` ADD COLUMN `parentId` INTEGER " +
                "REFERENCES `steps`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_steps_parentId` ON `steps` (`parentId`)")

        setLastId(db, "lists", lastListId)
        setLastId(db, "tasks", lastTaskId)
    }

    /** Merges the Inbox and Home into list 1, and gives every list a colour. */
    private fun upgradeLists(db: SupportSQLiteDatabase) {
        var homeName = TaskList.HOME_NAME
        db.query(
            "SELECT id, name FROM lists WHERE id != 1 AND lower(trim(name)) = 'home' ORDER BY position, id LIMIT 1",
        ).use { row ->
            if (row.moveToFirst()) {
                val oldHome = row.getLong(0)
                homeName = row.getString(1)
                db.execSQL("UPDATE tasks SET listId = 1 WHERE listId = ?", arrayOf<Any>(oldHome))
                db.execSQL("DELETE FROM lists WHERE id = ?", arrayOf<Any>(oldHome))
            }
        }

        db.execSQL(
            "CREATE TABLE `lists_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `colour` INTEGER NOT NULL)",
        )
        db.execSQL("INSERT INTO lists_new (id, name, position, colour) VALUES (1, ?, 0, 0)", arrayOf<Any>(homeName))
        db.query("SELECT id, name, position FROM lists WHERE id != 1 ORDER BY position, id").use { row ->
            while (row.moveToNext()) {
                val colour = (row.position + 1) % TaskList.COLOUR_COUNT
                db.execSQL(
                    "INSERT INTO lists_new (id, name, position, colour) VALUES (?, ?, ?, ?)",
                    arrayOf<Any>(row.getLong(0), row.getString(1), row.getInt(2), colour),
                )
            }
        }
        db.execSQL("DROP TABLE `lists`")
        db.execSQL("ALTER TABLE `lists_new` RENAME TO `lists`")
    }

    /** SQLite cannot make a column nullable in place, so the table is written anew. */
    private fun upgradeTasks(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE `tasks_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                "`notes` TEXT NOT NULL, `listId` INTEGER, `day` INTEGER, `reminderSecond` INTEGER, " +
                "`repeatRule` TEXT, `repeatFirstDay` INTEGER, `repeatDays` INTEGER, `position` INTEGER, " +
                "`createdAt` INTEGER NOT NULL, `completedAt` INTEGER, " +
                "FOREIGN KEY(`listId`) REFERENCES `lists`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL(
            "INSERT INTO tasks_new (id, title, notes, listId, day, reminderSecond, repeatRule, createdAt, completedAt) " +
                "SELECT id, title, notes, listId, day, reminderSecond, repeatRule, createdAt, completedAt FROM tasks",
        )
        db.execSQL("DROP TABLE `tasks`")
        db.execSQL("ALTER TABLE `tasks_new` RENAME TO `tasks`")
        for (column in listOf("listId", "day", "completedAt")) {
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_$column` ON `tasks` (`$column`)")
        }
    }

    /** The highest id [table] has ever given out, or 0 when it never held a row. */
    private fun lastId(db: SupportSQLiteDatabase, table: String): Long =
        db.query("SELECT seq FROM sqlite_sequence WHERE name = ?", arrayOf<Any>(table)).use { row ->
            if (row.moveToFirst()) row.getLong(0) else 0L
        }

    private fun setLastId(db: SupportSQLiteDatabase, table: String, id: Long) {
        db.execSQL("DELETE FROM sqlite_sequence WHERE name = ?", arrayOf<Any>(table))
        db.execSQL("INSERT INTO sqlite_sequence (name, seq) VALUES (?, ?)", arrayOf<Any>(table, id))
    }
}
