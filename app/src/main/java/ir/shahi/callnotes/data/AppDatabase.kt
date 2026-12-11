package ir.shahi.callnotes.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Schema history is exported to app/schemas. Every future schema change must ship a Migration
 * (never a destructive fallback) so updating the app keeps the user's data.
 */
@Database(
    entities = [
        PersonEntity::class, CallEntity::class, NoteEntity::class,
        CallbackEntity::class, DiagnosticEntity::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        // v2: «باید زنگ بزنم» list and troubleshooting log (new tables only).
        AutoMigration(from = 1, to = 2),
        // v3: calls.notified (safety net: each call is notified exactly once).
        AutoMigration(from = 2, to = 3),
        // v4: notes.tmSentHash / notes.tmSentAt (manual Task Manager link; nullable, no data change).
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun persons(): PersonDao
    abstract fun calls(): CallDao
    abstract fun notes(): NoteDao
    abstract fun callbacks(): CallbackDao
    abstract fun diagnostics(): DiagnosticDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "call-notes.db").build()
    }
}
