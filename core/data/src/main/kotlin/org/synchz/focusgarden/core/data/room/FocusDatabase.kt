package org.synchz.focusgarden.core.data.room

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The on-device database. Version 3 is the current schema. Its JSON export is committed under
 * `core/data/schemas` next to versions 1 and 2, which the migration tests start from. There is no
 * destructive fallback: a future schema change must ship a migration.
 */
@Database(
    entities = [
        ActiveSessionEntity::class,
        CompletedSessionEntity::class,
        RepositoryMetaEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
internal abstract class FocusDatabase : RoomDatabase() {

    abstract fun focusDao(): FocusDao

    companion object {
        const val FILE_NAME = "focus-garden.db"

        /** The database file the app uses. */
        fun open(context: Context): FocusDatabase = openFile(context, FILE_NAME)

        /** A database file with another name, for tests. */
        fun openFile(context: Context, name: String): FocusDatabase =
            Room.databaseBuilder(context.applicationContext, FocusDatabase::class.java, name)
                .configured()
                .build()

        /** A database that is gone when it is closed, for tests. */
        fun inMemory(context: Context): FocusDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, FocusDatabase::class.java)
                .configured()
                .build()

        /** Migrations and the slot triggers, shared by every way of opening the database. */
        fun RoomDatabase.Builder<FocusDatabase>.configured(): RoomDatabase.Builder<FocusDatabase> =
            addMigrations(MIGRATION_1_2, MIGRATION_2_3).addCallback(object : Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    createSlotTriggers(db)
                }
            })
    }
}
