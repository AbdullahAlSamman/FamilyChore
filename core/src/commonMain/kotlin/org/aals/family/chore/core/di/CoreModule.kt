package org.aals.family.chore.core.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.aals.family.chore.core.data.local.ChoreProofFiles
import org.aals.family.chore.core.data.local.DataStorePinAttemptStore
import org.aals.family.chore.core.data.local.PinAttemptStore
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.data.remote.HttpClientFactory
import org.aals.family.chore.core.domain.config.AppBuildInfo
import org.aals.family.chore.core.data.remote.KtorServerHealthDataSource
import org.aals.family.chore.core.data.remote.PairingDataSource
import org.aals.family.chore.core.data.remote.ServerHealthDataSource
import org.aals.family.chore.core.data.remote.TokenStorageBaseUrlProvider
import org.aals.family.chore.core.data.remote.TransactionDataSource
import org.aals.family.chore.core.data.remote.BehaviorDataSource
import org.aals.family.chore.core.data.remote.RewardDataSource
import org.aals.family.chore.core.data.repository.AuthRepositoryImpl
import org.aals.family.chore.core.data.repository.BehaviorRepositoryImpl
import org.aals.family.chore.core.data.repository.RewardRepositoryImpl
import org.aals.family.chore.core.data.repository.ChoreRepositoryImpl
import org.aals.family.chore.core.data.repository.ConnectivityRepositoryImpl
import org.aals.family.chore.core.data.repository.DataStoreTokenStorage
import org.aals.family.chore.core.data.repository.ProfilePictureRepositoryImpl
import org.aals.family.chore.core.data.repository.SavedSignIns
import org.aals.family.chore.core.data.repository.ServerFinder
import org.aals.family.chore.core.data.repository.ChoreImageRepositoryImpl
import org.aals.family.chore.core.data.repository.TransactionRepositoryImpl
import org.aals.family.chore.core.data.util.DefaultTimeProvider
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.BehaviorRepository
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.ProfilePictureRepository
import org.aals.family.chore.core.domain.repository.ChoreImageRepository
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.data.worker.ChoreBackgroundSyncScheduler
import org.aals.family.chore.core.domain.sync.BackgroundSyncScheduler
import org.aals.family.chore.core.data.repository.SessionRepositoryImpl
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.SessionRepository
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.usecase.SyncFamilyUseCase
import org.aals.family.chore.core.domain.util.LoggingInitializer
import org.aals.family.chore.core.domain.util.TimeProvider
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module

val coreModule = module {
    includes(platformModule)
    single { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    singleOf(::DefaultTimeProvider) { bind<TimeProvider>() }
    single { HttpClientFactory.create(get(), get(), get(), get { parametersOf("HttpClient") }, get<AppBuildInfo>().isDebug) }
    factory { params -> LoggingInitializer.createLogger(params.getOrNull<String>() ?: "General") }
    singleOf(::TokenStorageBaseUrlProvider) { bind<BaseUrlProvider>() }
    singleOf(::PairingDataSource)
    singleOf(::TransactionDataSource)
    singleOf(::ChoreDataSource)
    singleOf(::BehaviorDataSource)
    singleOf(::RewardDataSource)
    singleOf(::KtorServerHealthDataSource) { bind<ServerHealthDataSource>() }
    singleOf(::DataStorePinAttemptStore) { bind<PinAttemptStore>() }
    singleOf(::SavedSignIns)
    singleOf(::AuthRepositoryImpl) { bind<AuthRepository>() }
    singleOf(::TransactionRepositoryImpl) { bind<TransactionRepository>() }
    singleOf(::BehaviorRepositoryImpl) { bind<BehaviorRepository>() }
    singleOf(::RewardRepositoryImpl) { bind<RewardRepository>() }
    singleOf(::ChoreProofFiles)
    singleOf(::ChoreRepositoryImpl) { bind<ChoreRepository>() }
    singleOf(::ServerFinder)
    singleOf(::ConnectivityRepositoryImpl) { bind<ConnectivityRepository>() }
    singleOf(::ProfilePictureRepositoryImpl) { bind<ProfilePictureRepository>() }
    singleOf(::ChoreImageRepositoryImpl) { bind<ChoreImageRepository>() }
    singleOf(::DataStoreTokenStorage) { bind<TokenStorage>() }
    singleOf(::AppPreferencesRepositoryImpl) { bind<AppPreferencesRepository>() }
    singleOf(::SessionRepositoryImpl) { bind<SessionRepository>() }
    singleOf(::ChoreBackgroundSyncScheduler) { bind<BackgroundSyncScheduler>() }
    factoryOf(::ObserveConnectivityUseCase)
    factoryOf(::FilterChoresForUserUseCase)
    singleOf(::ChoreGenerationUseCase)
    singleOf(::SyncFamilyUseCase)
}
