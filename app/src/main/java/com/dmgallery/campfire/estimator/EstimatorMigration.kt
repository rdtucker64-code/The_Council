package com.dmgallery.campfire.estimator

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Adds the estimator's 12 tables. Written in the exact style of the existing
 * MIGRATION_n_n+1 objects in ChatDatabase.kt so it reads like the rest of the file.
 *
 * ⚠️  Column names are Room's defaults (property name == column name). If you
 *     rename any property in EstimatorEntities.kt, this SQL must change to match
 *     or Room's schema validation will fail at startup.
 *
 * ⚠️  `key` is quoted because KEY is a SQLite keyword. Do not unquote it.
 */
val MIGRATION_17_18 = object : Migration(17, 18) {
    override suspend fun migrate(connection: SQLiteConnection) {

        // ── projects ────────────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS projects (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "name TEXT NOT NULL, " +
                "clientName TEXT NOT NULL, " +
                "address TEXT NOT NULL, " +
                "brief TEXT NOT NULL, " +
                "status TEXT NOT NULL, " +
                "priceRegion TEXT NOT NULL, " +
                "quotedTotal REAL NOT NULL, " +
                "actualMaterialCost REAL NOT NULL, " +
                "compressed INTEGER NOT NULL, " +
                "createdAt INTEGER NOT NULL, " +
                "updatedAt INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_projects_status ON projects(status)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_projects_updatedAt ON projects(updatedAt)")

        // ── estimates ───────────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS estimates (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "projectId TEXT NOT NULL, " +
                "revision INTEGER NOT NULL, " +
                "kind TEXT NOT NULL, " +
                "status TEXT NOT NULL, " +
                "title TEXT NOT NULL, " +
                "displayMode TEXT NOT NULL, " +
                "hideMarkup INTEGER NOT NULL, " +
                "notes TEXT NOT NULL, " +
                "subtotalMaterials REAL NOT NULL, " +
                "subtotalLabor REAL NOT NULL, " +
                "subtotalFees REAL NOT NULL, " +
                "grandTotal REAL NOT NULL, " +
                "createdAt INTEGER NOT NULL, " +
                "approvedAt INTEGER)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_estimates_projectId ON estimates(projectId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_estimates_projectId_kind ON estimates(projectId, kind)")

        // ── estimate_lines ──────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS estimate_lines (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "estimateId TEXT NOT NULL, " +
                "phase TEXT NOT NULL, " +
                "trade TEXT NOT NULL, " +
                "description TEXT NOT NULL, " +
                "qty REAL NOT NULL, " +
                "unit TEXT NOT NULL, " +
                "materialUnitCost REAL NOT NULL, " +
                "laborUnitCost REAL NOT NULL, " +
                "wastePct REAL NOT NULL, " +
                "materialTotal REAL NOT NULL, " +
                "laborTotal REAL NOT NULL, " +
                "source TEXT NOT NULL, " +
                "confidence REAL NOT NULL, " +
                "sortOrder INTEGER NOT NULL, " +
                "generationRunId TEXT)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_estimate_lines_estimateId ON estimate_lines(estimateId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_estimate_lines_phase ON estimate_lines(phase)")

        // ── estimate_fees ───────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS estimate_fees (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "estimateId TEXT NOT NULL, " +
                "kind TEXT NOT NULL, " +
                "label TEXT NOT NULL, " +
                "ratePct REAL NOT NULL, " +
                "flatAmount REAL NOT NULL, " +
                "appliesTo TEXT NOT NULL, " +
                "computedAmount REAL NOT NULL, " +
                "hiddenFromCustomer INTEGER NOT NULL, " +
                "sortOrder INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_estimate_fees_estimateId ON estimate_fees(estimateId)")

        // ── scope_items ─────────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS scope_items (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "projectId TEXT NOT NULL, " +
                "phase TEXT NOT NULL, " +
                "trade TEXT NOT NULL, " +
                "description TEXT NOT NULL, " +
                "qty REAL NOT NULL, " +
                "unit TEXT NOT NULL, " +
                "done INTEGER NOT NULL, " +
                "doneAt INTEGER, " +
                "notes TEXT NOT NULL, " +
                "sortOrder INTEGER NOT NULL, " +
                "origin TEXT NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_scope_items_projectId ON scope_items(projectId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_scope_items_projectId_phase ON scope_items(projectId, phase)")

        // ── receipts ────────────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS receipts (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "vendor TEXT NOT NULL, " +
                "purchaseDate INTEGER NOT NULL, " +
                "imagePath TEXT NOT NULL, " +
                "subtotal REAL NOT NULL, " +
                "tax REAL NOT NULL, " +
                "total REAL NOT NULL, " +
                "defaultProjectId TEXT, " +
                "rawOcrText TEXT NOT NULL, " +
                "createdAt INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_receipts_purchaseDate ON receipts(purchaseDate)")

        // ── receipt_items ───────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS receipt_items (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "receiptId TEXT NOT NULL, " +
                "projectId TEXT, " +
                "phase TEXT, " +
                "rawText TEXT NOT NULL, " +
                "description TEXT NOT NULL, " +
                "qty REAL NOT NULL, " +
                "unit TEXT NOT NULL, " +
                "unitPrice REAL NOT NULL, " +
                "lineTotal REAL NOT NULL, " +
                "costKey TEXT)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_receipt_items_receiptId ON receipt_items(receiptId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_receipt_items_projectId ON receipt_items(projectId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_receipt_items_costKey ON receipt_items(costKey)")

        // ── project_photos ──────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS project_photos (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "projectId TEXT NOT NULL, " +
                "phase TEXT NOT NULL, " +
                "filePath TEXT NOT NULL, " +
                "caption TEXT NOT NULL, " +
                "takenAt INTEGER NOT NULL, " +
                "compressed INTEGER NOT NULL, " +
                "originalBytes INTEGER NOT NULL, " +
                "currentBytes INTEGER NOT NULL, " +
                "usableForAds INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_project_photos_projectId ON project_photos(projectId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_project_photos_projectId_phase ON project_photos(projectId, phase)")

        // ── cost_book ───────────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS cost_book (" +
                "`key` TEXT NOT NULL PRIMARY KEY, " +
                "canonicalName TEXT NOT NULL, " +
                "unit TEXT NOT NULL, " +
                "trade TEXT NOT NULL, " +
                "lastUnitCost REAL NOT NULL, " +
                "medianUnitCost REAL NOT NULL, " +
                "minUnitCost REAL NOT NULL, " +
                "maxUnitCost REAL NOT NULL, " +
                "sampleCount INTEGER NOT NULL, " +
                "laborUnitCost REAL NOT NULL, " +
                "laborBasis TEXT NOT NULL, " +
                "updatedAt INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_cost_book_trade ON cost_book(trade)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_cost_book_canonicalName ON cost_book(canonicalName)")

        // ── price_observations ──────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS price_observations (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "costKey TEXT NOT NULL, " +
                "unitCost REAL NOT NULL, " +
                "qty REAL NOT NULL, " +
                "vendor TEXT NOT NULL, " +
                "region TEXT NOT NULL, " +
                "observedAt INTEGER NOT NULL, " +
                "receiptItemId TEXT)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_price_observations_costKey ON price_observations(costKey)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_price_observations_observedAt ON price_observations(observedAt)")

        // ── takeoff_inputs ──────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS takeoff_inputs (" +
                "projectId TEXT NOT NULL, " +
                "`key` TEXT NOT NULL, " +
                "value REAL NOT NULL, " +
                "unit TEXT NOT NULL, " +
                "source TEXT NOT NULL, " +
                "confidence REAL NOT NULL, " +
                "updatedAt INTEGER NOT NULL, " +
                "PRIMARY KEY(projectId, `key`))"
        )
        // NOTE: the composite primary key does NOT satisfy the entity's declared
        // Index("projectId") — Room validates the two independently and throws
        // "Migration didn't properly handle: takeoff_inputs" without this line.
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_takeoff_inputs_projectId " +
                "ON takeoff_inputs(projectId)"
        )

        // ── generation_runs ─────────────────────────────────────────────────
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS generation_runs (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "projectId TEXT NOT NULL, " +
                "estimateId TEXT, " +
                "`pass` INTEGER NOT NULL, " +
                "phase TEXT NOT NULL, " +
                "promptTokensEst INTEGER NOT NULL, " +
                "outputChars INTEGER NOT NULL, " +
                "ok INTEGER NOT NULL, " +
                "error TEXT NOT NULL, " +
                "output TEXT NOT NULL, " +
                "startedAt INTEGER NOT NULL, " +
                "durationMs INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_generation_runs_projectId ON generation_runs(projectId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_generation_runs_estimateId ON generation_runs(estimateId)")
    }
}
