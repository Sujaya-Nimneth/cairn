package com.cairn.notes.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MarkdownArchiveTest {

    private val document = BackupDocument(
        notes = listOf(
            BackupNote(
                id = "abc12345-note",
                title = "Groceries",
                body = "",
                type = "CHECKLIST",
                tint = 3,
                pinned = true,
                archived = false,
                trashed = false,
                createdAt = 10,
                updatedAt = 20,
                checklist = listOf(
                    BackupChecklistItem("milk", checked = false, order = 0),
                    BackupChecklistItem("bread", checked = true, order = 1),
                ),
                labels = listOf("home"),
            ),
            BackupNote(
                id = "def67890-note",
                title = "Ideas",
                body = "A cairn of notes.",
                type = "TEXT",
                tint = 0,
                pinned = false,
                archived = true,
                trashed = false,
                createdAt = 30,
                updatedAt = 40,
                labels = listOf("writing"),
            ),
        ),
        labels = listOf("home", "writing"),
    )

    @Test
    fun `manifest round trips through the archive`() {
        val bytes = MarkdownArchive.create(document)
        val parsed = MarkdownArchive.parse(bytes)
        assertEquals(2, parsed.notes.size)
        assertEquals("Groceries", parsed.notes.first().title)
        assertEquals(2, parsed.notes.first().checklist.size)
        assertTrue(parsed.notes.first().pinned)
        assertEquals("Ideas", parsed.notes[1].title)
        assertTrue(parsed.notes[1].archived)
        assertEquals(listOf("home", "writing"), parsed.labels)
    }

    @Test
    fun `markdown-only archives are parsed`() {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { output ->
            output.putNextEntry(ZipEntry("notes/1234-one.md"))
            output.write(
                """
                ---
                title: From Markdown
                type: CHECKLIST
                tint: 4
                labels: alpha, beta
                ---
                - [x] first
                - [ ] second
                """.trimIndent().toByteArray(StandardCharsets.UTF_8),
            )
            output.closeEntry()
            output.putNextEntry(ZipEntry("labels.txt"))
            output.write("alpha\nbeta".toByteArray(StandardCharsets.UTF_8))
            output.closeEntry()
        }

        val parsed = MarkdownArchive.parse(zip.toByteArray())
        assertEquals(1, parsed.notes.size)
        val note = parsed.notes.first()
        assertEquals("From Markdown", note.title)
        assertEquals("CHECKLIST", note.type)
        assertEquals(4, note.tint)
        assertEquals(2, note.checklist.size)
        assertTrue(note.checklist[0].checked)
        assertEquals(listOf("alpha", "beta"), note.labels)
    }

    @Test
    fun `archives with too many entries are rejected`() {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { output ->
            repeat(MarkdownArchive.MAX_ENTRIES + 1) { index ->
                output.putNextEntry(ZipEntry("notes/$index.md"))
                output.write("x".toByteArray(StandardCharsets.UTF_8))
                output.closeEntry()
            }
        }
        org.junit.Assert.assertThrows(BackupFormatException::class.java) {
            MarkdownArchive.parse(zip.toByteArray())
        }
    }

    @Test
    fun `path traversal entries are rejected`() {
        listOf(
            "../evil.md",
            "/absolute.md",
            "\\absolute.md",
            "notes/../../evil.md",
        ).forEach { name ->
            val zip = ByteArrayOutputStream()
            ZipOutputStream(zip).use { output ->
                output.putNextEntry(ZipEntry(name))
                output.write("boom".toByteArray(StandardCharsets.UTF_8))
                output.closeEntry()
            }
            val error = org.junit.Assert.assertThrows(BackupFormatException::class.java) {
                MarkdownArchive.parse(zip.toByteArray())
            }
            assertTrue(
                "Expected unsafe path rejection for $name",
                error.message.orEmpty().contains("unsafe"),
            )
        }
    }

    @Test
    fun `empty archives are rejected`() {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { output ->
            output.putNextEntry(ZipEntry("readme.txt"))
            output.write("nothing".toByteArray())
            output.closeEntry()
        }
        org.junit.Assert.assertThrows(BackupFormatException::class.java) {
            MarkdownArchive.parse(zip.toByteArray())
        }
    }
}
