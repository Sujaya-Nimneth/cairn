package com.cairn.notes.data.repository

import android.database.sqlite.SQLiteConstraintException
import com.cairn.notes.data.local.dao.LabelDao
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.LabelWithCount
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelsRepositoryImplTest {

    @Test
    fun `concurrent duplicate create calls succeed at most once without throwing`() = runTest {
        val dao = FakeAtomicLabelDao()
        val repo = LabelsRepositoryImpl { dao }

        val results = listOf(
            async { repo.create("Travel") },
            async { repo.create("travel") },
            async { repo.create("  TRAVEL ") },
        ).awaitAll()

        assertEquals(1, results.count { it != null })
        assertEquals(2, results.count { it == null })
        assertEquals(1, dao.getAll().size)
    }

    @Test
    fun `rename returns false cleanly on unique constraint violation`() = runTest {
        val dao = FakeAtomicLabelDao()
        val repo = LabelsRepositoryImpl { dao }
        val first = requireNotNull(repo.create("Work"))
        val second = requireNotNull(repo.create("Home"))

        assertFalse(repo.rename(second.id, "work"))

        // Simulate concurrent rename slipping past findByName before hitting DB unique constraint.
        dao.forceConstraintOnNextRename = true
        assertFalse(repo.rename(second.id, "UniqueTemp"))
        assertEquals("Work", dao.findByName("Work")?.name)
        assertNotNull(dao.findByName("Home"))
        assertTrue(repo.rename(first.id, "Office"))
    }

    private class FakeAtomicLabelDao : LabelDao {
        private val labels = linkedMapOf<String, LabelEntity>()
        var forceConstraintOnNextRename = false

        override fun observeLabels(): Flow<List<LabelEntity>> =
            MutableStateFlow(labels.values.toList())

        override fun observeLabelCounts(): Flow<List<LabelWithCount>> =
            MutableStateFlow(emptyList())

        override suspend fun getAll(): List<LabelEntity> =
            synchronized(this) { labels.values.toList() }

        override suspend fun findByName(name: String): LabelEntity? = synchronized(this) {
            labels.values.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }

        override suspend fun insert(label: LabelEntity) = synchronized(this) {
            if (labels.values.any { it.name.equals(label.name, ignoreCase = true) }) {
                throw SQLiteConstraintException("unique constraint")
            }
            labels[label.id] = label
        }

        override suspend fun insertIgnore(label: LabelEntity): Long = synchronized(this) {
            if (labels.values.any { it.name.equals(label.name, ignoreCase = true) }) return@synchronized -1L
            labels[label.id] = label
            1L
        }

        override suspend fun rename(id: String, name: String) = synchronized(this) {
            if (forceConstraintOnNextRename) {
                forceConstraintOnNextRename = false
                throw SQLiteConstraintException("concurrent unique constraint")
            }
            val collision = labels.values.firstOrNull {
                it.id != id && it.name.equals(name, ignoreCase = true)
            }
            if (collision != null) throw SQLiteConstraintException("unique constraint")
            val current = labels[id] ?: return@synchronized
            labels[id] = current.copy(name = name)
        }

        override suspend fun delete(id: String) {
            synchronized(this) { labels.remove(id) }
        }
    }
}
