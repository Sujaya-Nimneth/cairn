package com.cairn.notes.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cairn.notes.domain.model.NoteMode
import com.cairn.notes.domain.model.NoteType
import com.cairn.notes.ui.editor.NoteEditorScreen
import com.cairn.notes.ui.labels.LabelsScreen
import com.cairn.notes.ui.notes.NotesScreen
import com.cairn.notes.ui.settings.SettingsScreen

@Composable
fun CairnNavHost() {
    val navController = rememberNavController()
    val notesStart = Destinations.notes(NoteMode.NOTES)

    NavHost(
        navController = navController,
        startDestination = notesStart,
    ) {
        composable(
            route = Destinations.NOTES_ROUTE,
            arguments = listOf(
                navArgument(Destinations.ARG_MODE) {
                    type = NavType.StringType
                    defaultValue = NoteMode.NOTES.name
                },
            ),
        ) { entry ->
            val mode = runCatching {
                NoteMode.valueOf(
                    entry.arguments?.getString(Destinations.ARG_MODE) ?: NoteMode.NOTES.name,
                )
            }.getOrDefault(NoteMode.NOTES)

            NotesScreen(
                mode = mode,
                onOpenNote = { noteId ->
                    navController.navigate(Destinations.editor(noteId))
                },
                onNewNote = { type ->
                    navController.navigate(Destinations.editorNew(type))
                },
                onOpenLabels = {
                    navController.navigate(Destinations.LABELS_ROUTE)
                },
                onOpenSettings = {
                    navController.navigate(Destinations.SETTINGS_ROUTE)
                },
                onNavigateMode = { newMode ->
                    navController.navigate(Destinations.notes(newMode)) {
                        popUpTo(navController.graph.startDestinationId) { inclusive = false }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(
            route = Destinations.EDITOR_ROUTE,
            arguments = listOf(
                navArgument(Destinations.ARG_NOTE_ID) { type = NavType.StringType },
                navArgument(Destinations.ARG_TYPE) {
                    type = NavType.StringType
                    defaultValue = NoteType.TEXT.name
                },
            ),
        ) {
            NoteEditorScreen(
                onBack = {
                    if (!navController.popBackStack()) {
                        navController.navigate(notesStart) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                },
            )
        }

        composable(Destinations.LABELS_ROUTE) {
            LabelsScreen(onBack = { navController.popBackStack() })
        }

        composable(Destinations.SETTINGS_ROUTE) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
