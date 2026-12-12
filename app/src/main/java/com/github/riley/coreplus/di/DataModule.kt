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
 * 技术设计文档 §7 要求 Repository、缓存数据源、作息表数据源均为**单例**：
 * - 缓存数据源单例：内部的 `Mutex` 才能真正串行化写入，多实例会各自持有不同的锁
 * - Repository 单例：内存镜像（`StateFlow`）必须全局唯一，否则本地编辑无法实时反映到 UI
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    /**
     * 应用统一使用的 [Json] 实例，同时服务于「网络响应解析」与「本地缓存读写」。
     *
     * 各配置项的理由：
     * - `ignoreUnknownKeys`：后端可以自由增加响应字段而不破坏老客户端
     * - `coerceInputValues`：非空字段收到 `null` 时回退到默认值，而不是整份数据解析失败
     * - `isLenient`：学校教务系统的数据经后端转发，可能出现带引号的数字等宽松写法
     * - `explicitNulls = false`：请求体不写值为 null 的字段，减少后端校验负担
     * - `encodeDefaults = true`：缓存文件写全所有字段，便于人工查看与将来加字段时保持兼容
     */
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

    /** 成绩仓库。单例理由同课表：Mutex 与内存镜像必须全局唯一。 */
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

    /**
     * 凭据保险库。**单例是必须的**：它内部的 `Mutex` 要真正串行化读写，
     * 多个实例各自持锁会互相覆盖同一个临时文件。
     */
    @Binds
    @Singleton
    abstract fun bindCredentialVault(impl: CredentialVaultImpl): CredentialVault

    /**
     * 会话存储。同样**必须单例**：它与 [bindCredentialVault] 复用同一个
     * [CredentialKeyProvider]（同一个 Keystore 别名），多实例会在同一个文件上并发写。
     */
    @Binds
    @Singleton
    abstract fun bindSessionVault(impl: SessionVaultImpl): SessionVault

    /**
     * 会话与冷却用的时钟。抽成接口只为可测性，见 [SessionClock] 的文档。
     */
    @Binds
    @Singleton
    abstract fun bindSessionClock(impl: SystemSessionClock): SessionClock

    /**
     * 密钥提供者同样单例，但生产代码只有一个实现；
     * 抽成接口只是为了单元测试能注入软件密钥（Robolectric 不实现 AndroidKeyStore）。
     */
    @Binds
    @Singleton
    abstract fun bindCredentialKeyProvider(impl: AndroidKeystoreKeyProvider): CredentialKeyProvider
}
