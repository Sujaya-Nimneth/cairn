package com.cairn.notes.ui.navigation

import com.cairn.notes.domain.model.NoteMode
import com.cairn.notes.domain.model.NoteType

object Destinations {
    const val NOTES_ROUTE = "notes/{mode}"
    const val EDITOR_ROUTE = "editor/{noteId}?type={type}"
    const val LABELS_ROUTE = "labels"
    const val SETTINGS_ROUTE = "settings"

    const val ARG_MODE = "mode"
    const val ARG_NOTE_ID = "noteId"
    const val ARG_TYPE = "type"
    const val NEW_NOTE_ID = "new"

    fun notes(mode: NoteMode): String = "notes/${mode.name}"

    fun editorNew(type: NoteType): String =
        "editor/$NEW_NOTE_ID?$ARG_TYPE=${type.name}"

    fun editor(noteId: String): String = "editor/$noteId"
}
