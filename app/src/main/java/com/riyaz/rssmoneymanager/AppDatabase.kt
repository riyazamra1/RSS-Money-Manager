package com.riyaz.rssmoneymanager

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.concurrent.Executors

@Database(
    entities = [AppStateEntity::class, Transaction::class],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appStateDao(): AppStateDao
    abstract fun transactionDao(): TransactionDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        @Volatile private var INSTANCE_APP_CONTEXT: Context? = null
        private val transactionExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "rss-money-manager-room-tx").apply { isDaemon = true }
        }

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `transactions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `amount` INTEGER NOT NULL, `description` TEXT NOT NULL,
                        `category` TEXT NOT NULL, `date` INTEGER NOT NULL,
                        `type` TEXT NOT NULL, `count` INTEGER NOT NULL,
                        `unitMinor` INTEGER NOT NULL, `wallet` TEXT NOT NULL,
                        `memo` TEXT NOT NULL, `recurring` INTEGER NOT NULL,
                        `itemsJson` TEXT NOT NULL
                    )
                """.trimIndent())
            }
        }
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `walletSplitsJson` TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `photoPath` TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `currencyCode` TEXT NOT NULL DEFAULT 'LKR'")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `lkrAmountMinor` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `exchangeRateToLkrScaled` INTEGER NOT NULL DEFAULT 100000000")
                // Existing transactions used the app's base currency. Preserve their displayed values.
                db.execSQL("UPDATE `transactions` SET `lkrAmountMinor` = `amount` WHERE `lkrAmountMinor` = 0")
            }
        }

        internal fun closeForTests() {
            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null
                INSTANCE_APP_CONTEXT = null
            }
        }

        fun getInstance(context: Context): AppDatabase {
            val appCtx = context.applicationContext
            val current = INSTANCE
            if (current != null && INSTANCE_APP_CONTEXT === appCtx && current.isOpen) return current
            return synchronized(this) {
                val existing = INSTANCE
                if (existing != null && INSTANCE_APP_CONTEXT === appCtx && existing.isOpen) existing
                else {
                    runCatching { existing?.close() }
                    Room.databaseBuilder(appCtx, AppDatabase::class.java, "rss_money_manager.db")
                        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                        .setTransactionExecutor(transactionExecutor)
                        .addCallback(object : RoomDatabase.Callback() {
                            override fun onConfigure(db: SupportSQLiteDatabase) {
                                super.onConfigure(db)
                                // Wait for another Room connection instead of failing immediately with SQLITE_BUSY.
                                db.execSQL("PRAGMA busy_timeout=10000")
                            }
                        })
                        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                        .fallbackToDestructiveMigration(dropAllTables = false)
                        .build()
                        .also { INSTANCE = it; INSTANCE_APP_CONTEXT = appCtx }
                }
            }
        }
    }
}
