package com.cairn.notes.domain.policy

import com.cairn.notes.domain.model.ChecklistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteOrderingTest {

    private fun item(id: String, checked: Boolean = false) =
        ChecklistItem(id = id, text = id, isChecked = checked)

    @Test
    fun `completed items move to the bottom stably`() {
        val items = listOf(
            item("a", checked = true),
            item("b"),
            item("c", checked = true),
            item("d"),
        )
        val ordered = NoteOrdering.completedLast(items)
        assertEquals(listOf("b", "d", "a", "c"), ordered.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), ordered.map { it.sortOrder })
    }

    @Test
    fun `reorder moves an item and renumbers`() {
        val items = listOf(item("a"), item("b"), item("c"))
        val ordered = NoteOrdering.reorder(items, fromIndex = 0, toIndex = 2)
        assertEquals(listOf("b", "c", "a"), ordered.map { it.id })
        assertEquals(listOf(0, 1, 2), ordered.map { it.sortOrder })
    }

    @Test
    fun `reorder ignores out-of-bounds moves`() {
        val items = listOf(item("a"), item("b"))
        assertEquals(items, NoteOrdering.reorder(items, -1, 5))
        assertEquals(items, NoteOrdering.reorder(items, 1, 1))
    }

    @Test
    fun `applyOrder honors ids and appends missing items`() {
        val items = listOf(item("a"), item("b"), item("c"))
        val ordered = NoteOrdering.applyOrder(items, listOf("c", "a"))
        assertEquals(listOf("c", "a", "b"), ordered.map { it.id })
        assertTrue(ordered.all { it.sortOrder in 0..2 })
    }

    @Test
    fun `insertUnchecked places new item ahead of completed items`() {
        val items = listOf(
            item("open-1", checked = false),
            item("done-1", checked = true),
            item("done-2", checked = true),
        )
        val updated = NoteOrdering.insertUnchecked(items, item("open-2", checked = false))
        assertEquals(listOf("open-1", "open-2", "done-1", "done-2"), updated.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), updated.map { it.sortOrder })

        val noCompleted = listOf(item("a"), item("b"))
        val appended = NoteOrdering.insertUnchecked(noCompleted, item("c"))
        assertEquals(listOf("a", "b", "c"), appended.map { it.id })
    }
}
