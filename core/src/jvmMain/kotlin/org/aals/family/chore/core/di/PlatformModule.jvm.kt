package org.aals.family.chore.core.di

import androidx.room.Room
import io.ktor.client.engine.okhttp.OkHttp
import org.aals.family.chore.core.data.local.DataStoreFactory
import org.aals.family.chore.core.data.local.DatabaseFactory
import org.aals.family.chore.core.data.local.FamilyDatabase
import org.aals.family.chore.core.data.local.FamilyDatabaseConstructor
import org.aals.family.chore.core.data.local.ProfilePictureStorage
import org.aals.family.chore.core.data.local.ChoreImageStorage
import org.aals.family.chore.core.data.repository.JvmHardwareAvailabilityRepository
import org.aals.family.chore.core.domain.discovery.JvmServerDiscovery
import org.aals.family.chore.core.domain.discovery.ServerDiscovery
import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository
import org.aals.family.chore.core.data.locale.JvmAppLocaleApplier
import org.aals.family.chore.core.domain.locale.AppLocaleApplier
import org.koin.core.module.Module
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module
import java.io.File

actual val platformModule: Module = module {
    singleOf(::JvmAppLocaleApplier) { bind<AppLocaleApplier>() }
    single { OkHttp.create() }
    singleOf(::JvmServerDiscovery) { bind<ServerDiscovery>() }
    singleOf(::JvmHardwareAvailabilityRepository) { bind<HardwareAvailabilityRepository>() }
    single {
        DataStoreFactory.create(
            producePath = {
                File(System.getProperty("user.home"), ".familychore/${DataStoreFactory.DATASTORE_FILENAME}").absolutePath
            }
        )
    }
    single { ProfilePictureStorage(File(System.getProperty("user.home"), ".familychore").absolutePath) }
    single {
        val dbFile = File(System.getProperty("user.home"), ".familychore/familychore.db")
        if (!dbFile.parentFile.exists()) {
            dbFile.parentFile.mkdirs()
        }
        val builder = Room.databaseBuilder<FamilyDatabase>(
            name = dbFile.absolutePath,
            factory = { FamilyDatabaseConstructor.initialize() }
        )
        DatabaseFactory.create(builder)
    }
    single { get<FamilyDatabase>().userDao() }
    single { get<FamilyDatabase>().choreDao() }
    single { get<FamilyDatabase>().transactionDao() }
    single { get<FamilyDatabase>().familyDao() }
    single { ProfilePictureStorage(File(System.getProperty("user.home"), ".familychore").absolutePath) }
    single { ChoreImageStorage(File(System.getProperty("user.home"), ".familychore").absolutePath) }
}
