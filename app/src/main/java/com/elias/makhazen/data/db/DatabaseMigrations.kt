package com.elias.makhazen.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseMigrations {

    const val CURRENT_VERSION = 3

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE items ADD COLUMN barcode TEXT")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_items_barcode ON items(barcode)")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS undo_snapshots (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    label TEXT NOT NULL,
                    payloadJson TEXT NOT NULL,
                    createdAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE documents ADD COLUMN tempNoticeNumber TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE stocktakes ADD COLUMN hideZeroBalance INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS stocktake_batch_lines (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    stocktakeId INTEGER NOT NULL,
                    itemId INTEGER NOT NULL,
                    batchId INTEGER NOT NULL,
                    expiryDate TEXT NOT NULL,
                    systemQtyAtCount INTEGER NOT NULL,
                    countedQty INTEGER,
                    isCounted INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_stocktake_batch_lines_stocktakeId ON stocktake_batch_lines(stocktakeId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_stocktake_batch_lines_itemId ON stocktake_batch_lines(itemId)")
        }
    }

    /**
     * Safe forward-compatibility downgrade path: allows opening a database written by a newer
     * app version (up to v25) at CURRENT_VERSION without crashing or wiping data.
     */
    fun buildForwardSafeMigrations(maxSupportedFutureVersion: Int = 25): Array<Migration> {
        val list = mutableListOf<Migration>(MIGRATION_1_2, MIGRATION_2_3)
        for (future in (CURRENT_VERSION + 1)..maxSupportedFutureVersion) {
            list += object : Migration(future, CURRENT_VERSION) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    // Keep existing compatible tables intact; ensure required core tables exist
                    db.execSQL("CREATE TABLE IF NOT EXISTS undo_snapshots (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, label TEXT NOT NULL, payloadJson TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                }
            }
        }
        return list.toTypedArray()
    }
}
