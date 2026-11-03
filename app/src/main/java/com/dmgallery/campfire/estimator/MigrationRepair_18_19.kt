package com.dmgallery.campfire.estimator

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * REPAIR MIGRATION — only needed if the device's database already committed to
 * version 18 with the broken index set.
 *
 * How that happens:
 *   1. App launches. Room runs MIGRATION_17_18. Every CREATE TABLE succeeds, and
 *      `user_version` is bumped to 18.
 *   2. Room then *validates* the schema against the entities. The missing
 *      `index_takeoff_inputs_projectId` fails validation and it throws.
 *   3. Because the version is already 18, Room will never run MIGRATION_17_18
 *      again. Every subsequent launch re-validates, re-fails, and crashes.
 *
 * Fixing the file alone does NOT recover a device in that state — you need a
 * new migration to carry it forward.
 *
 * ⚠️ USE ONLY IF a plain rebuild + relaunch still crashes with
 *    "Migration didn't properly handle: takeoff_inputs".
 *
 * Everything here is idempotent (IF NOT EXISTS), so it is safe to run against a
 * database in any partial state — including one where the tables are all present
 * and only the index is missing.
 *
 * To enable:
 *   1. Bump ChatDatabase  version = 18  →  version = 19
 *   2. Append MIGRATION_18_19 to the .addMigrations(...) list
 *   3. Keep it forever. Deleting a migration later breaks any device still on 18.
 */
val MIGRATION_18_19 = object : Migration(18, 19) {
    override suspend fun migrate(connection: SQLiteConnection) {

        // The actual defect: declared on TakeoffInputEntity, never created.
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_takeoff_inputs_projectId " +
                "ON takeoff_inputs(projectId)"
        )

        // Defensive: recreate anything a partial run may have left out. All of
        // these are no-ops when the object already exists.

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_projects_status ON projects(status)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_projects_updatedAt ON projects(updatedAt)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_estimates_projectId ON estimates(projectId)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_estimates_projectId_kind " +
                "ON estimates(projectId, kind)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_estimate_lines_estimateId " +
                "ON estimate_lines(estimateId)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_estimate_lines_phase ON estimate_lines(phase)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_estimate_fees_estimateId " +
                "ON estimate_fees(estimateId)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_scope_items_projectId ON scope_items(projectId)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_scope_items_projectId_phase " +
                "ON scope_items(projectId, phase)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_receipts_purchaseDate " +
                "ON receipts(purchaseDate)")

        runCatching {
            connection.execSQL("ALTER TABLE receipt_items ADD COLUMN shopCategory TEXT")
        }

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_receipt_items_receiptId " +
                "ON receipt_items(receiptId)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_receipt_items_projectId " +
                "ON receipt_items(projectId)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_receipt_items_costKey " +
                "ON receipt_items(costKey)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_receipt_items_shopCategory " +
                "ON receipt_items(shopCategory)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_project_photos_projectId " +
                "ON project_photos(projectId)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_project_photos_projectId_phase " +
                "ON project_photos(projectId, phase)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_cost_book_trade ON cost_book(trade)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_cost_book_canonicalName " +
                "ON cost_book(canonicalName)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_price_observations_costKey " +
                "ON price_observations(costKey)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_price_observations_observedAt " +
                "ON price_observations(observedAt)")

        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_generation_runs_projectId " +
                "ON generation_runs(projectId)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_generation_runs_estimateId " +
                "ON generation_runs(estimateId)")
    }
}

val MIGRATION_19_20 = object : Migration(19, 20) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS year_archives (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "year INTEGER NOT NULL, " +
                "title TEXT NOT NULL, " +
                "createdAt INTEGER NOT NULL, " +
                "archiveZipPath TEXT NOT NULL, " +
                "summaryJson TEXT NOT NULL, " +
                "totalRevenue REAL NOT NULL, " +
                "totalMaterialActuals REAL NOT NULL, " +
                "totalShopOverhead REAL NOT NULL, " +
                "projectCount INTEGER NOT NULL, " +
                "receiptCount INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_year_archives_year ON year_archives(year)")
    }
}

val MIGRATION_21_22 = object : Migration(21, 22) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE receipt_items ADD COLUMN discount REAL NOT NULL DEFAULT 0.0")
        connection.execSQL("ALTER TABLE receipt_items ADD COLUMN originalUnitPrice REAL")
    }
}

val MIGRATION_22_23 = object : Migration(22, 23) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE projects ADD COLUMN specJson TEXT NOT NULL DEFAULT ''")
    }
}

