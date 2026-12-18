package com.cairn.notes.domain.policy

import com.cairn.notes.domain.model.ChecklistItem

/**
 * Pure ordering rules shared by the repository and unit tests.
 */
object NoteOrdering {

    /** Incomplete items keep their relative order, completed items move last. */
    fun completedLast(items: List<ChecklistItem>): List<ChecklistItem> {
        val open = items.filterNot { it.isChecked }
        val done = items.filter { it.isChecked }
        return (open + done).mapIndexed { index, item -> item.copy(sortOrder = index) }
    }

    fun reorder(items: List<ChecklistItem>, fromIndex: Int, toIndex: Int): List<ChecklistItem> {
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) {
            return items
        }
        val reordered = items.toMutableList().apply {
            val moved = removeAt(fromIndex)
            add(toIndex, moved)
        }
        return reordered.mapIndexed { index, item -> item.copy(sortOrder = index) }
    }

    fun applyOrder(items: List<ChecklistItem>, orderedIds: List<String>): List<ChecklistItem> {
        val byId = items.associateBy { it.id }
        val ordered = orderedIds.mapNotNull { byId[it] } +
            items.filter { it.id !in orderedIds }
        return ordered.mapIndexed { index, item -> item.copy(sortOrder = index) }
    }

    /** Inserts a new unchecked item ahead of completed items and renumbers. */
    fun insertUnchecked(items: List<ChecklistItem>, newItem: ChecklistItem): List<ChecklistItem> {
        val insertAt = items.indexOfFirst { it.isChecked }.let { if (it < 0) items.size else it }
        val updated = items.toMutableList().apply { add(insertAt, newItem) }
        return updated.mapIndexed { index, item -> item.copy(sortOrder = index) }
    }
}
