package com.cairn.notes.di

import com.cairn.notes.data.preferences.SettingsDataStore
import com.cairn.notes.data.repository.BackupRepositoryImpl
import com.cairn.notes.data.repository.LabelsRepositoryImpl
import com.cairn.notes.data.repository.NotesRepositoryImpl
import com.cairn.notes.domain.repository.BackupRepository
import com.cairn.notes.domain.repository.LabelsRepository
import com.cairn.notes.domain.repository.NotesRepository
import com.cairn.notes.domain.repository.SettingsRepository
import com.cairn.notes.domain.repository.VaultMetadataStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    abstract fun bindNotesRepository(impl: NotesRepositoryImpl): NotesRepository

    @Binds
    abstract fun bindLabelsRepository(impl: LabelsRepositoryImpl): LabelsRepository

    @Binds
    abstract fun bindBackupRepository(impl: BackupRepositoryImpl): BackupRepository

    @Binds
    abstract fun bindSettingsRepository(impl: SettingsDataStore): SettingsRepository

    @Binds
    abstract fun bindVaultMetadataStore(impl: SettingsDataStore): VaultMetadataStore
}
