package com.cairn.notes.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.cairn.notes.core.crypto.BiometricVaultKey
import com.cairn.notes.core.crypto.VaultKeyStore
import com.cairn.notes.data.preferences.cairnDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.cairnDataStore

    @Provides
    @Singleton
    fun provideVaultKeyStore(): VaultKeyStore = VaultKeyStore()

    @Provides
    @Singleton
    fun provideBiometricVaultKey(): BiometricVaultKey = BiometricVaultKey()
}
