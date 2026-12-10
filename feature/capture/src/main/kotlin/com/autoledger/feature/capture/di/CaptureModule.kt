package com.autoledger.feature.capture.di

import com.autoledger.core.model.TransactionCaptureSource
import com.autoledger.core.rules.engine.AccountResolver
import com.autoledger.core.rules.engine.DefaultRuleSetProvider
import com.autoledger.core.rules.engine.RuleEngine
import com.autoledger.core.rules.fusion.FusionTransactionStore
import com.autoledger.core.rules.fusion.TransactionFusionEngine
import com.autoledger.feature.capture.notification.NotificationCaptureSource
import com.autoledger.feature.capture.pipeline.RoomFusionTransactionStore
import com.autoledger.feature.capture.sms.SmsCaptureSource
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class CaptureBindingsModule {

    @Binds
    abstract fun bindFusionTransactionStore(impl: RoomFusionTransactionStore): FusionTransactionStore

    @Binds
    abstract fun bindAccountResolver(impl: RoomFusionTransactionStore): AccountResolver

    @Binds
    @IntoSet
    abstract fun bindNotificationSource(impl: NotificationCaptureSource): TransactionCaptureSource

    @Binds
    @IntoSet
    abstract fun bindSmsSource(impl: SmsCaptureSource): TransactionCaptureSource
}

@Module
@InstallIn(SingletonComponent::class)
object CaptureProvidersModule {

    @Provides
    @Singleton
    fun provideRuleEngine(): RuleEngine = RuleEngine(DefaultRuleSetProvider.defaultConfig())

    @Provides
    @Singleton
    fun provideTransactionFusionEngine(
        ruleEngine: RuleEngine,
        store: FusionTransactionStore,
        accountResolver: AccountResolver,
    ): TransactionFusionEngine = TransactionFusionEngine(
        ruleEngine = ruleEngine,
        store = store,
        accountResolver = accountResolver,
    )
}
