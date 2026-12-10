package com.autoledger.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.autoledger.core.database.converter.AutoLedgerTypeConverters
import com.autoledger.core.database.dao.AccountDao
import com.autoledger.core.database.dao.CategoryDao
import com.autoledger.core.database.dao.SkippedEventDao
import com.autoledger.core.database.dao.TransactionDao
import com.autoledger.core.database.dao.TransactionSourceEventDao
import com.autoledger.core.database.entity.AccountEntity
import com.autoledger.core.database.entity.CategoryEntity
import com.autoledger.core.database.entity.SkippedEventEntity
import com.autoledger.core.database.entity.TransactionEntity
import com.autoledger.core.database.entity.TransactionSourceEventEntity
import com.autoledger.core.database.security.DatabaseKeyManager
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        TransactionEntity::class,
        TransactionSourceEventEntity::class,
        AccountEntity::class,
        CategoryEntity::class,
        SkippedEventEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(AutoLedgerTypeConverters::class)
abstract class AutoLedgerDatabase : RoomDatabase() {

    abstract fun transactionDao(): TransactionDao
    abstract fun transactionSourceEventDao(): TransactionSourceEventDao
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun skippedEventDao(): SkippedEventDao

    companion object {
        const val DATABASE_NAME = "autoledger_encrypted.db"

        fun createEncrypted(
            context: Context,
            keyManager: DatabaseKeyManager = DatabaseKeyManager(context),
        ): AutoLedgerDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = keyManager.getOrCreatePassphrase()
            return try {
                val factory = SupportOpenHelperFactory(passphrase)
                Room.databaseBuilder(
                    context.applicationContext,
                    AutoLedgerDatabase::class.java,
                    DATABASE_NAME,
                )
                    .openHelperFactory(factory)
                    .build()
            } finally {
                // 使用完毕后立即清零内存中的明文密钥
                passphrase.fill(0)
            }
        }
    }
}
