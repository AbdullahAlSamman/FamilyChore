package org.aals.family.chore.core.di

import androidx.room.Room
import io.ktor.client.engine.okhttp.OkHttp
import org.aals.family.chore.core.data.remote.HttpClientFactory
import java.util.concurrent.TimeUnit
import org.aals.family.chore.core.data.local.DataStoreFactory
import org.aals.family.chore.core.data.local.DatabaseFactory
import org.aals.family.chore.core.data.local.FamilyDatabase
import org.aals.family.chore.core.data.local.FamilyDatabaseConstructor
import org.aals.family.chore.core.data.local.ChoreImageStorage
import org.aals.family.chore.core.data.local.ProfilePictureStorage
import org.aals.family.chore.core.data.repository.AndroidHardwareAvailabilityRepository
import org.aals.family.chore.core.domain.discovery.AndroidServerDiscovery
import org.aals.family.chore.core.domain.discovery.ServerDiscovery
import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository
import org.koin.android.ext.koin.androidContext
import org.aals.family.chore.core.data.locale.AndroidAppLocaleApplier
import org.aals.family.chore.core.domain.locale.AppLocaleApplier
import org.aals.family.chore.core.domain.config.AppBuildInfo
import android.content.pm.ApplicationInfo
import org.koin.core.module.Module
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module
import java.io.File

actual val platformModule: Module = module {
    single { AppBuildInfo(isDebug = androidContext().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) }
    singleOf(::AndroidAppLocaleApplier) { bind<AppLocaleApplier>() }
    single {
        OkHttp.create {
            // The OkHttp engine ignores the WebSockets plugin's pingInterval; set the heartbeat here.
            config { pingInterval(HttpClientFactory.WEBSOCKET_PING_INTERVAL.inWholeMilliseconds, TimeUnit.MILLISECONDS) }
        }
    }
    singleOf(::AndroidServerDiscovery) { bind<ServerDiscovery>() }
    singleOf(::AndroidHardwareAvailabilityRepository) { bind<HardwareAvailabilityRepository>() }
    single {
        DataStoreFactory.create(
            producePath = {
                File(androidContext().filesDir, "datastore/${DataStoreFactory.DATASTORE_FILENAME}").absolutePath
            }
        )
    }
    single {
        val dbFile = androidContext().getDatabasePath("familychore.db")
        val builder = Room.databaseBuilder<FamilyDatabase>(
            context = androidContext(),
            name = dbFile.absolutePath,
            factory = { FamilyDatabaseConstructor.initialize() }
        )
        DatabaseFactory.create(builder)
    }
    single { get<FamilyDatabase>().userDao() }
    single { get<FamilyDatabase>().choreDao() }
    single { get<FamilyDatabase>().transactionDao() }
    single { get<FamilyDatabase>().familyDao() }
    single { get<FamilyDatabase>().behaviorDao() }
    single { get<FamilyDatabase>().rewardDao() }
    single { ProfilePictureStorage(androidContext().filesDir.absolutePath) }
    single { ChoreImageStorage(androidContext().filesDir.absolutePath) }
}
