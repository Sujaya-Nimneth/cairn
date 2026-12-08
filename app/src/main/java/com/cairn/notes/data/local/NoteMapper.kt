package com.cairn.notes.data.local

import com.cairn.notes.data.local.entity.ChecklistItemEntity
import com.cairn.notes.data.local.entity.LabelEntity
import com.cairn.notes.data.local.entity.NoteEntity
import com.cairn.notes.data.local.entity.NoteWithDetails
import com.cairn.notes.domain.model.ChecklistItem
import com.cairn.notes.domain.model.Label
import com.cairn.notes.domain.model.Note
import com.cairn.notes.domain.model.NoteDraft
import com.cairn.notes.domain.model.NoteTint
import com.cairn.notes.domain.model.NoteType

fun NoteWithDetails.toDomain(): Note = Note(
    id = note.id,
    title = note.title,
    body = note.body,
    type = runCatching { NoteType.valueOf(note.type) }.getOrDefault(NoteType.TEXT),
    tint = NoteTint.fromIndex(note.colorIndex),
    isPinned = note.isPinned,
    isArchived = note.isArchived,
    isTrashed = note.isTrashed,
    createdAt = note.createdAt,
    updatedAt = note.updatedAt,
    trashedAt = note.trashedAt,
    checklist = checklist
        .sortedBy { it.sortOrder }
        .map { it.toDomain() },
    labels = labels
        .sortedBy { it.name.lowercase() }
        .map { it.toDomain() },
)

fun ChecklistItemEntity.toDomain(): ChecklistItem = ChecklistItem(
    id = id,
    text = text,
    isChecked = isChecked,
    sortOrder = sortOrder,
)

fun LabelEntity.toDomain(): Label = Label(
    id = id,
    name = name,
    createdAt = createdAt,
)

fun ChecklistItem.toEntity(noteId: String, order: Int = sortOrder): ChecklistItemEntity =
    ChecklistItemEntity(
        id = id,
        noteId = noteId,
        text = text,
        isChecked = isChecked,
        sortOrder = order,
    )

fun Label.toEntity(): LabelEntity = LabelEntity(
    id = id,
    name = name,
    createdAt = createdAt,
)

fun NoteDraft.toEntity(
    createdAt: Long,
    updatedAt: Long,
    isTrashed: Boolean = false,
    trashedAt: Long? = null,
): NoteEntity = NoteEntity(
    id = id,
    title = title.trim(),
    body = body,
    type = type.name,
    colorIndex = tint.index,
    isPinned = isPinned,
    isArchived = isArchived,
    isTrashed = isTrashed,
    createdAt = createdAt,
    updatedAt = updatedAt,
    trashedAt = trashedAt,
)
