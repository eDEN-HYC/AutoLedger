package com.autoledger.core.database.di

import android.content.Context
import com.autoledger.core.database.AutoLedgerDatabase
import com.autoledger.core.database.dao.AccountDao
import com.autoledger.core.database.dao.CategoryDao
import com.autoledger.core.database.dao.SkippedEventDao
import com.autoledger.core.database.dao.TransactionDao
import com.autoledger.core.database.dao.TransactionSourceEventDao
import com.autoledger.core.database.security.DatabaseKeyManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabaseKeyManager(@ApplicationContext context: Context): DatabaseKeyManager =
        DatabaseKeyManager(context)

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        keyManager: DatabaseKeyManager,
    ): AutoLedgerDatabase = AutoLedgerDatabase.createEncrypted(context, keyManager)

    @Provides
    fun provideTransactionDao(db: AutoLedgerDatabase): TransactionDao = db.transactionDao()

    @Provides
    fun provideTransactionSourceEventDao(db: AutoLedgerDatabase): TransactionSourceEventDao =
        db.transactionSourceEventDao()

    @Provides
    fun provideAccountDao(db: AutoLedgerDatabase): AccountDao = db.accountDao()

    @Provides
    fun provideCategoryDao(db: AutoLedgerDatabase): CategoryDao = db.categoryDao()

    @Provides
    fun provideSkippedEventDao(db: AutoLedgerDatabase): SkippedEventDao = db.skippedEventDao()
}
