package com.elias.makhazen

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.elias.makhazen.data.backup.BackupManager
import com.elias.makhazen.data.db.AppDatabase
import com.elias.makhazen.data.db.DatabaseMigrations
import com.elias.makhazen.data.excel.TabularImporter
import com.elias.makhazen.data.excel.XlsxCodec
import com.elias.makhazen.data.prefs.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportAndBackupAndMigrationTest {

    @Test
    fun `xlsx codec writes sharedStrings and reads back identically`() {
        val baos = ByteArrayOutputStream()
        val sheet = XlsxCodec.SheetData(
            name = "الجرد",
            rows = listOf(
                listOf("اسم الصنف", "الكمية"),
                listOf("أموكسيسيلين 500", "25"),
                listOf("باراسيتامول", "10")
            )
        )
        XlsxCodec.writeWorkbook(baos, listOf(sheet))
        val parsed = XlsxCodec.readFirstSheet(ByteArrayInputStream(baos.toByteArray()))
        assertEquals(3, parsed.size)
        assertEquals("أموكسيسيلين 500", parsed[1][0])
        assertEquals("25", parsed[1][1])
    }

    @Test
    fun `tabular importer performs unified fill-down and ignores price column`() {
        val rows = listOf(
            listOf("القسم", "الشركة", "الصنف", "الرصيد", "الانتهاء"),
            listOf("أدوية", "الحياة", "بنادول", "40", "2027-05"),
            listOf("", "", "أوغمنتين", "15", "")
        )
        val unified = TabularImporter.parseUnifiedRows(rows, listOf("أوغمنتين 1000"))
        assertEquals(2, unified.size)
        assertEquals("أدوية", unified[1].sectionName)
        assertEquals("الحياة", unified[1].companyName)
        assertEquals(15, unified[1].balance)

        val invCols = TabularImporter.detectInventoryColumns(
            listOf(
                listOf("الصنف", "السعر", "الرصيد"),
                listOf("دواء أ", "50", "12")
            )
        )
        assertEquals(0, invCols.nameCol)
        assertEquals(2, invCols.qtyCol) // explicitly skipped Price column at index 1!
    }

    @Test
    fun `backup manager rejects newer format and newer db version before replacing data`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val settings = SettingsStore(context)
        val mgr = BackupManager(context, db, settings)

        val badZip = File(context.cacheDir, "future_backup.zip")
        ZipOutputStream(FileOutputStream(badZip)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(
                """{"formatVersion":99,"dbVersion":999,"appVersion":"9.0.0","createdAtMillis":1000,"isAuto":false}"""
                    .toByteArray()
            )
            zos.closeEntry()
        }

        val res = mgr.restoreFromFile(badZip)
        assertTrue(res is BackupManager.RestoreResult.Error)
        db.close()
    }

    @Test
    fun `database migrates sequentially 1 to 3 and safely opens newer version without crashing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test.db")
        dbFile.delete()

        // Create a complete v1 SQLite database matching Room v1 schema
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sections` (`key` TEXT NOT NULL, `displayName` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`key`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sections_sortOrder` ON `sections` (`sortOrder`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sectionKey` TEXT NOT NULL, `name` TEXT NOT NULL, `normalizedName` TEXT NOT NULL, `balance` INTEGER NOT NULL, `displayOrder` INTEGER NOT NULL, `isArchived` INTEGER NOT NULL, `companyName` TEXT, `price` REAL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_items_sectionKey_normalizedName` ON `items` (`sectionKey`, `normalizedName`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_items_companyName` ON `items` (`companyName`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `aliases` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sectionKey` TEXT NOT NULL, `aliasName` TEXT NOT NULL, `normalizedAlias` TEXT NOT NULL, `itemId` INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_aliases_sectionKey_normalizedAlias` ON `aliases` (`sectionKey`, `normalizedAlias`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_aliases_itemId` ON `aliases` (`itemId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `item_batches` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemId` INTEGER NOT NULL, `expiryDate` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `isHidden` INTEGER NOT NULL)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_item_batches_itemId_expiryDate` ON `item_batches` (`itemId`, `expiryDate`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `sectionKey` TEXT NOT NULL, `number` TEXT NOT NULL, `date` TEXT NOT NULL, `customerCode` TEXT NOT NULL, `customerName` TEXT NOT NULL, `receivingBranch` TEXT NOT NULL, `imagePaths` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `paymentType` TEXT NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_documents_sectionKey_type_number_paymentType` ON `documents` (`sectionKey`, `type`, `number`, `paymentType`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_documents_date` ON `documents` (`date`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_documents_customerCode` ON `documents` (`customerCode`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `document_lines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `readName` TEXT NOT NULL, `itemId` INTEGER NOT NULL, `sectionKey` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `bonus` INTEGER NOT NULL, `expiryDate` TEXT, `batchDeductionsJson` TEXT NOT NULL, `unitPrice` REAL)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_lines_documentId` ON `document_lines` (`documentId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_lines_itemId` ON `document_lines` (`itemId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `stock_movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemId` INTEGER NOT NULL, `movementType` TEXT NOT NULL, `delta` INTEGER NOT NULL, `documentId` INTEGER, `note` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL, `unitPriceAtMovement` REAL)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_movements_itemId_timestampMillis` ON `stock_movements` (`itemId`, `timestampMillis`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_movements_documentId` ON `stock_movements` (`documentId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `customers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `code` TEXT NOT NULL, `name` TEXT NOT NULL, `normalizedName` TEXT NOT NULL, `phone` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_customers_code` ON `customers` (`code`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_customers_normalizedName` ON `customers` (`normalizedName`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `import_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fileName` TEXT NOT NULL, `fileHash` TEXT NOT NULL, `importType` TEXT NOT NULL, `itemCount` INTEGER NOT NULL, `importedAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_import_records_fileHash` ON `import_records` (`fileHash`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `companies` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `normalizedName` TEXT NOT NULL, `isArchived` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_companies_normalizedName` ON `companies` (`normalizedName`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `stocktakes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `mode` TEXT NOT NULL, `scope` TEXT NOT NULL, `sectionKey` TEXT, `companyName` TEXT, `includeExpired` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `settledAt` INTEGER, `isSettled` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `stocktake_lines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `stocktakeId` INTEGER NOT NULL, `itemId` INTEGER NOT NULL, `itemName` TEXT NOT NULL, `sectionKey` TEXT NOT NULL, `systemQtyAtCount` INTEGER NOT NULL, `countedQty` INTEGER, `isCounted` INTEGER NOT NULL, `countedAt` INTEGER)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stocktake_lines_stocktakeId` ON `stocktake_lines` (`stocktakeId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stocktake_lines_itemId` ON `stocktake_lines` (`itemId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `scan_jobs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `imagePaths` TEXT NOT NULL, `status` TEXT NOT NULL, `errorMessage` TEXT, `extractedPass1Json` TEXT, `extractedPass2Json` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `audit_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `action` TEXT NOT NULL, `details` TEXT NOT NULL, `entityType` TEXT NOT NULL, `entityId` INTEGER, `timestampMillis` INTEGER NOT NULL)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_log_timestampMillis` ON `audit_log` (`timestampMillis`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `cancelled_numbers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `sectionKey` TEXT NOT NULL, `paymentType` TEXT NOT NULL, `number` INTEGER NOT NULL, `reason` TEXT NOT NULL, `noteId` INTEGER, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_cancelled_numbers_type_sectionKey_paymentType_number` ON `cancelled_numbers` (`type`, `sectionKey`, `paymentType`, `number`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `user_notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, `linkedItemId` INTEGER, `linkedDocumentId` INTEGER, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `incoming_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entryNumber` TEXT NOT NULL, `date` TEXT NOT NULL, `sourceNote` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `incoming_lines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entryId` INTEGER NOT NULL, `itemId` INTEGER NOT NULL, `itemName` TEXT NOT NULL, `sectionKey` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `expiryDate` TEXT)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_incoming_lines_entryId` ON `incoming_lines` (`entryId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_incoming_lines_itemId` ON `incoming_lines` (`itemId`)")
                        db.execSQL("INSERT INTO sections VALUES ('s1', 'أدوية', 0)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        // 1. Open v1 directly with Room so Room validates 1 -> 2 -> 3 schema migration
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.buildForwardSafeMigrations())
            .allowMainThreadQueries()
            .build()
        val v3Db = migratedDb.openHelper.writableDatabase
        assertEquals(DatabaseMigrations.CURRENT_VERSION, v3Db.version)
        val c1 = v3Db.query("SELECT displayName FROM sections WHERE key = 's1'")
        assertTrue(c1.moveToFirst())
        assertEquals("أدوية", c1.getString(0))
        c1.close()
        // Simulate a newer future DB version (v5) written by a newer release
        v3Db.execSQL("PRAGMA user_version = 5")
        migratedDb.close()

        // 2. Re-opening v5 DB with AppDatabase (v3) must succeed safely via forward-safe downgrade migration!
        val futureReopenedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.buildForwardSafeMigrations())
            .allowMainThreadQueries()
            .build()

        val openDb = futureReopenedDb.openHelper.writableDatabase
        assertEquals(DatabaseMigrations.CURRENT_VERSION, openDb.version)
        val cursor = openDb.query("SELECT displayName FROM sections WHERE key = 's1'")
        assertTrue(cursor.moveToFirst())
        assertEquals("أدوية", cursor.getString(0))
        cursor.close()
        futureReopenedDb.close()
        dbFile.delete()
    }
}
