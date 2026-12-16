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
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appStateDao(): AppStateDao
    abstract fun transactionDao(): TransactionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null
        @Volatile
        private var INSTANCE_APP_CONTEXT: Context? = null

        // Serialize writes from startup migration, the legacy preference bridge,
        // imports, and normal transaction editing.
        private val transactionExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "rss-money-manager-room-tx").apply { isDaemon = true }
        }

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `transactions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `amount` INTEGER NOT NULL,
                        `description` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `date` INTEGER NOT NULL,
                        `type` TEXT NOT NULL,
                        `count` INTEGER NOT NULL,
                        `unitMinor` INTEGER NOT NULL,
                        `wallet` TEXT NOT NULL,
                        `memo` TEXT NOT NULL,
                        `recurring` INTEGER NOT NULL,
                        `itemsJson` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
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

        /** Closes the Room singleton between Robolectric tests to prevent stale SQLite handles. */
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
            if (current != null && INSTANCE_APP_CONTEXT === appCtx && current.isOpen) {
                return current
            }
            return synchronized(this) {
                val existing = INSTANCE
                if (existing != null && INSTANCE_APP_CONTEXT === appCtx && existing.isOpen) {
                    existing
                } else {
                    runCatching { existing?.close() }
                    Room.databaseBuilder(
                        appCtx,
                        AppDatabase::class.java,
                        "rss_money_manager.db"
                    )
                        // WAL permits readers during writes; one transaction executor keeps
                        // write operations on this database serialized.
                        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                        .setTransactionExecutor(transactionExecutor)
                        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                        .fallbackToDestructiveMigration(dropAllTables = false)
                        .build()
                        .also {
                            INSTANCE = it
                            INSTANCE_APP_CONTEXT = appCtx
                        }
                }
            }
        }
    }
}
