package org.synchz.focusgarden.core.data.room

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The on-device database. Version 1 is the first schema. Its JSON export is committed under
 * `core/data/schemas`. There is no destructive fallback: a future schema change must ship a
 * migration.
 */
@Database(
    entities = [
        ActiveSessionEntity::class,
        CompletedSessionEntity::class,
        RepositoryMetaEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
internal abstract class FocusDatabase : RoomDatabase() {

    abstract fun focusDao(): FocusDao

    companion object {
        const val FILE_NAME = "focus-garden.db"

        fun open(context: Context): FocusDatabase =
            Room.databaseBuilder(context.applicationContext, FocusDatabase::class.java, FILE_NAME)
                .build()
    }
}
