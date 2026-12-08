package com.cairn.notes.domain.model

import com.cairn.notes.domain.policy.MarkdownPreview
import java.util.UUID

enum class NoteType {
    TEXT,
    CHECKLIST,
}

/** The ten Astryx note tints. Index 0 is the untinted card surface. */
enum class NoteTint(val index: Int) {
    DEFAULT(0),
    BLUE(1),
    GREEN(2),
    YELLOW(3),
    ORANGE(4),
    PINK(5),
    PURPLE(6),
    TEAL(7),
    GRAY(8),
    RED(9),
    ;

    companion object {
        fun fromIndex(index: Int): NoteTint = entries.firstOrNull { it.index == index } ?: DEFAULT
    }
}

enum class NoteMode {
    NOTES,
    ARCHIVE,
    TRASH,
}

data class ChecklistItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val isChecked: Boolean = false,
    val sortOrder: Int = 0,
)

data class Label(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

data class LabelSummary(
    val label: Label,
    val noteCount: Int,
)

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val body: String = "",
    val type: NoteType = NoteType.TEXT,
    val tint: NoteTint = NoteTint.DEFAULT,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isTrashed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val trashedAt: Long? = null,
    val checklist: List<ChecklistItem> = emptyList(),
    val labels: List<Label> = emptyList(),
) {
    val hasContent: Boolean
        get() = title.isNotBlank() ||
            body.isNotBlank() ||
            checklist.any { it.text.isNotBlank() }

    val preview: String
        get() = when (type) {
            NoteType.TEXT -> MarkdownPreview.render(body)
            NoteType.CHECKLIST -> checklist
                .filter { it.text.isNotBlank() }
                .joinToString("  ·  ") { it.text.trim() }
        }

    val checkedCount: Int get() = checklist.count { it.isChecked }
    val checklistCount: Int get() = checklist.count { it.text.isNotBlank() }
}

data class NoteFilter(
    val mode: NoteMode = NoteMode.NOTES,
    val query: String = "",
    val tint: NoteTint? = null,
    val labelId: String? = null,
    val type: NoteType? = null,
) {
    val isActive: Boolean
        get() = query.isNotBlank() || tint != null || labelId != null || type != null
}

/** A draft used by the editor before a note has ever been persisted. */
data class NoteDraft(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val body: String = "",
    val type: NoteType = NoteType.TEXT,
    val tint: NoteTint = NoteTint.DEFAULT,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val checklist: List<ChecklistItem> = emptyList(),
    val labelIds: Set<String> = emptySet(),
    val createdAt: Long = System.currentTimeMillis(),
    val existing: Boolean = false,
) {
    val hasContent: Boolean
        get() = title.isNotBlank() ||
            body.isNotBlank() ||
            checklist.any { it.text.isNotBlank() }
}
