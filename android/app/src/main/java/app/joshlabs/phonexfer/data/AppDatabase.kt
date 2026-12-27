package app.joshlabs.phonexfer.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [PhotoRecord::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun photos(): PhotoDao

    companion object {
        /** Hand-picked files joined the queue; the sent/deleted history has to survive. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE photos ADD COLUMN kind TEXT NOT NULL DEFAULT '${ItemKind.PHOTO}'",
                )
                db.execSQL("ALTER TABLE photos ADD COLUMN album TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}
