package com.cairn.notes.data.repository

import android.database.sqlite.SQLiteConstraintException
import com.cairn.notes.data.local.DatabaseProvider
import com.cairn.notes.data.local.dao.LabelDao
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.toDomain
import com.cairn.notes.domain.model.Label
import com.cairn.notes.domain.model.LabelSummary
import com.cairn.notes.domain.repository.LabelsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LabelsRepositoryImpl internal constructor(
    private val daoProvider: () -> LabelDao,
) : LabelsRepository {

    @Inject
    constructor(
        databaseProvider: DatabaseProvider,
    ) : this({ databaseProvider.requireDatabase().labelDao() })

    private val dao get() = daoProvider()

    override fun observeLabels(): Flow<List<LabelSummary>> =
        dao.observeLabelCounts()
            .map { rows ->
                rows.map { LabelSummary(label = it.label.toDomain(), noteCount = it.noteCount) }
            }
            .catch { error ->
                if (error.isDatabaseClosed()) emit(emptyList()) else throw error
            }

    override suspend fun all(): List<Label> = dao.getAll().map { it.toDomain() }

    override suspend fun create(name: String): Label? {
        val clean = name.trim()
        if (clean.isBlank()) return null
        val entity = LabelEntity(
            id = UUID.randomUUID().toString(),
            name = clean,
            createdAt = System.currentTimeMillis(),
        )
        val rowId = dao.insertIgnore(entity)
        return if (rowId == -1L) null else entity.toDomain()
    }

    override suspend fun rename(id: String, name: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank()) return false
        val existing = dao.findByName(clean)
        if (existing != null && existing.id != id) return false
        return try {
            dao.rename(id, clean)
            true
        } catch (_: SQLiteConstraintException) {
            false
        }
    }

    override suspend fun delete(id: String) {
        dao.delete(id)
    }

    override suspend fun getOrCreate(name: String): Label {
        val clean = name.trim()
        dao.findByName(clean)?.let { return it.toDomain() }
        val entity = LabelEntity(
            id = UUID.randomUUID().toString(),
            name = clean,
            createdAt = System.currentTimeMillis(),
        )
        dao.insertIgnore(entity)
        return dao.findByName(clean)?.toDomain() ?: entity.toDomain()
    }
}
