package ir.shahi.callnotes.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Schema history is exported to app/schemas. Every future schema change must ship a Migration
 * (never a destructive fallback) so updating the app keeps the user's data.
 */
@Database(
    entities = [PersonEntity::class, CallEntity::class, NoteEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun persons(): PersonDao
    abstract fun calls(): CallDao
    abstract fun notes(): NoteDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "call-notes.db").build()
    }
}
