package org.synchz.focusgarden.core.data.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Maps the version 1 preset names to [StoredCodes]. Any other value becomes 0 (unreadable). */
private const val PRESET_CASE =
    "CASE `preset` WHEN 'MINUTES_1' THEN 1 WHEN 'MINUTES_15' THEN 15 " +
        "WHEN 'MINUTES_25' THEN 25 WHEN 'MINUTES_50' THEN 50 ELSE 0 END"

/**
 * Version 1 to 2. Written as plain SQL, so it does not depend on the current entity classes.
 *
 * - `active_session`: rebuilt. `preset` and `status` change from enum names to the stable codes of
 *   [StoredCodes] (a name this version does not know becomes code 0, which is unreadable and is
 *   handled on load). The wall clock column is dropped, because the wall clock no longer takes part
 *   in timing. `startedAtEpochMillis` is added and is null for a migrated row.
 * - `completed_session`: rebuilt with codes and the history columns. `plannedMillis` is copied from
 *   `focusedMillis`, which was always the planned length. The other history columns are null,
 *   meaning "recorded before history fields existed".
 * - `repository_meta`: two nullable columns for the interruption notice are added.
 * - The slot triggers are created again, because dropping a table drops its triggers.
 */
internal val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `active_session_v2` (" +
                "`slot` INTEGER NOT NULL, `sessionId` INTEGER NOT NULL, " +
                "`preset` INTEGER NOT NULL, `status` INTEGER NOT NULL, " +
                "`accumulatedElapsedMillis` INTEGER NOT NULL, " +
                "`lastResumeElapsedRealtimeMillis` INTEGER NOT NULL, " +
                "`lastResumeBootId` INTEGER, `startedAtEpochMillis` INTEGER, " +
                "PRIMARY KEY(`slot`))",
        )
        db.execSQL(
            "INSERT INTO `active_session_v2` (`slot`, `sessionId`, `preset`, `status`, " +
                "`accumulatedElapsedMillis`, `lastResumeElapsedRealtimeMillis`, " +
                "`lastResumeBootId`, `startedAtEpochMillis`) " +
                "SELECT `slot`, `sessionId`, ${PRESET_CASE}, " +
                "CASE `status` WHEN 'RUNNING' THEN 1 WHEN 'PAUSED' THEN 2 ELSE 0 END, " +
                "`accumulatedElapsedMillis`, `lastResumeElapsedRealtimeMillis`, " +
                "`lastResumeBootId`, NULL FROM `active_session`",
        )
        db.execSQL("DROP TABLE `active_session`")
        db.execSQL("ALTER TABLE `active_session_v2` RENAME TO `active_session`")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `completed_session_v2` (" +
                "`sessionId` INTEGER NOT NULL, `preset` INTEGER NOT NULL, " +
                "`plannedMillis` INTEGER NOT NULL, `focusedMillis` INTEGER NOT NULL, " +
                "`startedAtEpochMillis` INTEGER, `recordedAtEpochMillis` INTEGER, " +
                "`recordedLocalDate` TEXT, `recordedZoneId` TEXT, PRIMARY KEY(`sessionId`))",
        )
        db.execSQL(
            "INSERT INTO `completed_session_v2` (`sessionId`, `preset`, `plannedMillis`, " +
                "`focusedMillis`, `startedAtEpochMillis`, `recordedAtEpochMillis`, " +
                "`recordedLocalDate`, `recordedZoneId`) " +
                "SELECT `sessionId`, ${PRESET_CASE}, `focusedMillis`, `focusedMillis`, " +
                "NULL, NULL, NULL, NULL FROM `completed_session`",
        )
        db.execSQL("DROP TABLE `completed_session`")
        db.execSQL("ALTER TABLE `completed_session_v2` RENAME TO `completed_session`")

        db.execSQL("ALTER TABLE `repository_meta` ADD COLUMN `interruptedSessionId` INTEGER")
        db.execSQL("ALTER TABLE `repository_meta` ADD COLUMN `interruptedPreset` INTEGER")

        createSlotTriggers(db)
    }
}

/**
 * Version 2 to 3: every session gets a tag. Both session tables gain `tag INTEGER NOT NULL DEFAULT 1`,
 * where 1 is [StoredCodes.TAG_GENERAL], so every existing row (active, completed and legacy rows
 * without history fields) reads as General. No row is rewritten or dropped. `ALTER TABLE` keeps the
 * tables, so their slot triggers stay; they are created again with `IF NOT EXISTS` only as a guard.
 *
 * The default is written unquoted to match the `@ColumnInfo(defaultValue = "1")` that Room
 * validates against.
 */
internal val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `active_session` ADD COLUMN `tag` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE `completed_session` ADD COLUMN `tag` INTEGER NOT NULL DEFAULT 1")
        createSlotTriggers(db)
    }
}

/**
 * Makes the two single-row tables refuse any slot other than 1, for both a fresh database
 * (created in [FocusDatabase]'s create callback) and a migrated one. Room has no annotation for a
 * CHECK constraint, and a trigger leaves the table definition, and so the exported schema, as Room
 * generates it.
 */
internal fun createSlotTriggers(db: SupportSQLiteDatabase) {
    for (table in listOf("active_session", "repository_meta")) {
        for (event in listOf("INSERT", "UPDATE")) {
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS `${table}_slot_$event` BEFORE $event ON `$table` " +
                    "WHEN NEW.`slot` <> 1 " +
                    "BEGIN SELECT RAISE(ABORT, '$table accepts slot 1 only'); END",
            )
        }
    }
}
