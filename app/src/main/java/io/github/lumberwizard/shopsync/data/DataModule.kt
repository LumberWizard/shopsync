package io.github.lumberwizard.shopsync.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object FirebaseModule {
    @Provides
    @Singleton
    fun auth(): FirebaseAuth = FirebaseAuth.getInstance()

    // Firestore keeps a persistent offline cache by default on Android, which the store lists rely on.
    @Provides
    @Singleton
    fun firestore(): FirebaseFirestore = FirebaseFirestore.getInstance()

    @Provides
    fun clock(): Clock = Clock(System::currentTimeMillis)
}

@Module
@InstallIn(SingletonComponent::class)
interface RepositoryModule {
    @Binds
    fun authRepository(impl: FirebaseAuthRepository): AuthRepository

    @Binds
    fun householdRepository(impl: FirestoreHouseholdRepository): HouseholdRepository

    @Binds
    fun listRepository(impl: FirestoreListRepository): ListRepository
}
