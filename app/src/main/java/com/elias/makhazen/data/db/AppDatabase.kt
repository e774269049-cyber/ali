package com.elias.makhazen.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.elias.makhazen.data.db.dao.*
import com.elias.makhazen.data.db.entity.*

@Database(
    entities = [
        SectionEntity::class,
        ItemEntity::class,
        AliasEntity::class,
        ItemBatchEntity::class,
        DocumentEntity::class,
        DocumentLineEntity::class,
        StockMovementEntity::class,
        CustomerEntity::class,
        ImportRecordEntity::class,
        CompanyEntity::class,
        StocktakeEntity::class,
        StocktakeLineEntity::class,
        StocktakeBatchLineEntity::class,
        ScanJobEntity::class,
        AuditLogEntity::class,
        CancelledNumberEntity::class,
        UserNoteEntity::class,
        IncomingEntryEntity::class,
        IncomingLineEntity::class,
        UndoSnapshotEntity::class
    ],
    version = DatabaseMigrations.CURRENT_VERSION,
    exportSchema = false
)
@TypeConverters(DbTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sectionDao(): SectionDao
    abstract fun itemDao(): ItemDao
    abstract fun aliasDao(): AliasDao
    abstract fun batchDao(): BatchDao
    abstract fun documentDao(): DocumentDao
    abstract fun movementDao(): MovementDao
    abstract fun customerDao(): CustomerDao
    abstract fun companyDao(): CompanyDao
    abstract fun importRecordDao(): ImportRecordDao
    abstract fun stocktakeDao(): StocktakeDao
    abstract fun scanJobDao(): ScanJobDao
    abstract fun auditAndNotesDao(): AuditAndNotesDao
    abstract fun incomingDao(): IncomingDao
    abstract fun undoSnapshotDao(): UndoSnapshotDao

    companion object {
        const val DB_NAME = "makhazen_elias.db"

        fun create(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DB_NAME
            )
                .addMigrations(*DatabaseMigrations.buildForwardSafeMigrations())
                .build()
        }
    }
}
