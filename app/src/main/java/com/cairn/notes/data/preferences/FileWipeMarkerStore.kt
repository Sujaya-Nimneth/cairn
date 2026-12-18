package com.cairn.notes.data.preferences

import android.content.Context
import com.cairn.notes.core.session.WipeMarkerStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileWipeMarkerStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : WipeMarkerStore {

    private val markerFile: File
        get() = File(context.noBackupFilesDir, MARKER_FILE_NAME)

    override fun isWipePending(): Boolean = markerFile.exists()

    override fun markWipeStarted() {
        val dir = context.noBackupFilesDir
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Failed to create wipe marker directory")
        }
        FileOutputStream(markerFile, false).use { output ->
            output.write("wipe-pending\n".toByteArray(StandardCharsets.UTF_8))
            output.flush()
            output.fd.sync()
        }
    }

    override fun clearWipeMarker(): Boolean {
        val file = markerFile
        if (!file.exists()) return true
        return file.delete() || !file.exists()
    }

    private companion object {
        const val MARKER_FILE_NAME = "cairn_wipe_in_progress.marker"
    }
}
