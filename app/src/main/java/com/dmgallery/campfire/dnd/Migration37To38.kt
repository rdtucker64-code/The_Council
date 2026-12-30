package com.dmgallery.campfire

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Phase B (Consequence Engine): Migration 37 -> 38.
 *
 * Strictly additive schema update (no destructive fallback, preserves all existing rows):
 * 1. Adds structured consequence-ledger columns to `story_event`:
 *    - `actorId` TEXT NOT NULL DEFAULT ''
 *    - `targetId` TEXT NOT NULL DEFAULT ''
 *    - `witnessIdsJson` TEXT NOT NULL DEFAULT '[]'
 *    - `locationId` TEXT NOT NULL DEFAULT ''
 *    - `magnitude` INTEGER NOT NULL DEFAULT 1
 *    - `permanent` INTEGER NOT NULL DEFAULT 0
 *    - `decayed` INTEGER NOT NULL DEFAULT 0
 *    - `appliedDeltasJson` TEXT NOT NULL DEFAULT '{}'
 * 2. Adds `attitude` INTEGER NOT NULL DEFAULT 0 to `settlements`.
 */
object Migration37To38 {

    private fun existingColumns(connection: SQLiteConnection, tableName: String): Set<String> {
        val cols = LinkedHashSet<String>()
        connection.prepare("PRAGMA table_info(`$tableName`)").use { stmt ->
            while (stmt.step()) {
                cols.add(stmt.getText(1))
            }
        }
        return cols
    }

    fun migrateConnection(connection: SQLiteConnection) {
        val eventCols = existingColumns(connection, "story_event")
        if ("actorId" !in eventCols) {
            connection.execSQL("ALTER TABLE `story_event` ADD COLUMN `actorId` TEXT NOT NULL DEFAULT ''")
        }
        if ("targetId" !in eventCols) {
            connection.execSQL("ALTER TABLE `story_event` ADD COLUMN `targetId` TEXT NOT NULL DEFAULT ''")
        }
        if ("witnessIdsJson" !in eventCols) {
            connection.execSQL("ALTER TABLE `story_event` ADD COLUMN `witnessIdsJson` TEXT NOT NULL DEFAULT '[]'")
        }
        if ("locationId" !in eventCols) {
            connection.execSQL("ALTER TABLE `story_event` ADD COLUMN `locationId` TEXT NOT NULL DEFAULT ''")
        }
        if ("magnitude" !in eventCols) {
            connection.execSQL("ALTER TABLE `story_event` ADD COLUMN `magnitude` INTEGER NOT NULL DEFAULT 1")
        }
        if ("permanent" !in eventCols) {
            connection.execSQL("ALTER TABLE `story_event` ADD COLUMN `permanent` INTEGER NOT NULL DEFAULT 0")
        }
        if ("decayed" !in eventCols) {
            connection.execSQL("ALTER TABLE `story_event` ADD COLUMN `decayed` INTEGER NOT NULL DEFAULT 0")
        }
        if ("appliedDeltasJson" !in eventCols) {
            connection.execSQL("ALTER TABLE `story_event` ADD COLUMN `appliedDeltasJson` TEXT NOT NULL DEFAULT '{}'")
        }

        val settlementCols = existingColumns(connection, "settlements")
        if ("attitude" !in settlementCols) {
            connection.execSQL("ALTER TABLE `settlements` ADD COLUMN `attitude` INTEGER NOT NULL DEFAULT 0")
        }
    }
}

val MIGRATION_37_38 = object : Migration(37, 38) {
    override suspend fun migrate(connection: SQLiteConnection) {
        Migration37To38.migrateConnection(connection)
    }
}
