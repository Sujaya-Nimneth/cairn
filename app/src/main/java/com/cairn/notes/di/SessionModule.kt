package com.cairn.notes.di

import com.cairn.notes.core.crypto.AndroidBiometricVaultKey
import com.cairn.notes.core.crypto.BiometricVaultKey
import com.cairn.notes.core.session.VaultDatabaseProvider
import com.cairn.notes.core.session.VaultSaveCoordinator
import com.cairn.notes.core.session.VaultSession
import com.cairn.notes.core.session.WipeMarkerStore
import com.cairn.notes.data.local.DatabaseProvider
import com.cairn.notes.data.preferences.FileWipeMarkerStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {

    @Binds
    @Singleton
    abstract fun bindVaultDatabaseProvider(impl: DatabaseProvider): VaultDatabaseProvider

    @Binds
    @Singleton
    abstract fun bindBiometricVaultKey(impl: AndroidBiometricVaultKey): BiometricVaultKey

    @Binds
    @Singleton
    abstract fun bindWipeMarkerStore(impl: FileWipeMarkerStore): WipeMarkerStore

    @Binds
    @Singleton
    abstract fun bindVaultSaveCoordinator(impl: VaultSession): VaultSaveCoordinator
}
