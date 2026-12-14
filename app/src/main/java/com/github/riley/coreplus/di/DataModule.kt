package com.github.riley.coreplus.di

import com.github.riley.coreplus.data.local.AndroidKeystoreKeyProvider
import com.github.riley.coreplus.data.local.CredentialKeyProvider
import com.github.riley.coreplus.data.local.CredentialVaultImpl
import com.github.riley.coreplus.data.local.SessionVaultImpl
import com.github.riley.coreplus.data.repository.AuthRepositoryImpl
import com.github.riley.coreplus.data.repository.GradesRepositoryImpl
import com.github.riley.coreplus.data.repository.ScheduleRepositoryImpl
import com.github.riley.coreplus.data.repository.SettingsRepositoryImpl
import com.github.riley.coreplus.data.repository.TimeTableRepositoryImpl
import com.github.riley.coreplus.data.session.SystemSessionClock
import com.github.riley.coreplus.domain.repository.AuthRepository
import com.github.riley.coreplus.domain.repository.CredentialVault
import com.github.riley.coreplus.domain.repository.GradesRepository
import com.github.riley.coreplus.domain.repository.ScheduleRepository
import com.github.riley.coreplus.domain.repository.SessionVault
import com.github.riley.coreplus.domain.repository.SettingsRepository
import com.github.riley.coreplus.domain.repository.TimeTableRepository
import com.github.riley.coreplus.domain.time.SessionClock
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import javax.inject.Singleton

/**
 * 数据层的基础依赖。
 *
 * Repository、缓存数据源、Vault 必须单例：内存镜像与内部 `Mutex` 需全局唯一。
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    /** 应用统一使用的 [Json] 实例，同时用于网络响应解析与本地缓存读写。 */
    @Provides
    @Singleton
    @ApplicationJson
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
        prettyPrint = false
    }

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default
}

/** 领域接口 → 实现的绑定。 */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindScheduleRepository(impl: ScheduleRepositoryImpl): ScheduleRepository

    /** 成绩仓库，必须单例。 */
    @Binds
    @Singleton
    abstract fun bindGradesRepository(impl: GradesRepositoryImpl): GradesRepository

    @Binds
    @Singleton
    abstract fun bindTimeTableRepository(impl: TimeTableRepositoryImpl): TimeTableRepository

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    /** 凭据保险库，必须单例。 */
    @Binds
    @Singleton
    abstract fun bindCredentialVault(impl: CredentialVaultImpl): CredentialVault

    /** 会话存储，必须单例；与 [bindCredentialVault] 共用同一个 [CredentialKeyProvider]（同一个 Keystore 别名）。 */
    @Binds
    @Singleton
    abstract fun bindSessionVault(impl: SessionVaultImpl): SessionVault

    /** 会话与冷却用的时钟。 */
    @Binds
    @Singleton
    abstract fun bindSessionClock(impl: SystemSessionClock): SessionClock

    /** 密钥提供者，必须单例。 */
    @Binds
    @Singleton
    abstract fun bindCredentialKeyProvider(impl: AndroidKeystoreKeyProvider): CredentialKeyProvider
}
