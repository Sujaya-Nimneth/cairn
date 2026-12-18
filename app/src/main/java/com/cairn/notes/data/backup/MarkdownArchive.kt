package com.cairn.notes.data.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Plaintext portability archive: `manifest.json` (authoritative) plus one
 * Markdown file per note and a `labels.txt`. Markdown files use a small YAML
 * frontmatter block and `- [ ]` / `- [x]` checklist lines.
 */
object MarkdownArchive {

    private const val MANIFEST = "manifest.json"
    private const val LABELS = "labels.txt"
    val MAX_ENTRIES: Int = BackupLimits.STANDARD.maxArchiveEntries
    private val CHECKLIST_LINE = Regex("^\\s*[-*] \\[([ xX])]\\s+(.*)$")

    fun create(
        document: BackupDocument,
        limits: BackupLimits = BackupLimits.STANDARD,
    ): ByteArray {
        BackupValidator.validateDocument(document, limits)
        val manifestJson = BackupCodec.encodePlaintext(document, limits)
        val manifestBytes = manifestJson.toByteArray(StandardCharsets.UTF_8)
        if (manifestBytes.size > limits.maxArchiveManifestBytes) {
            throw BackupSizeLimitException("Backup manifest exceeds maximum supported size")
        }

        val labels = (document.labels + document.notes.flatMap { it.labels })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val labelsBytes = labels.joinToString("\n").toByteArray(StandardCharsets.UTF_8)
        if (labelsBytes.size > limits.maxArchiveEntryBytes) {
            throw BackupSizeLimitException("Labels index exceeds maximum archive entry size")
        }

        var entryCount = 0
        var totalDecompressed = 0L

        fun recordEntry(byteLength: Int, isManifest: Boolean = false) {
            entryCount++
            if (entryCount > limits.maxArchiveEntries) {
                throw BackupSizeLimitException("Archive exceeds maximum entry count")
            }
            val entryCap = if (isManifest) limits.maxArchiveManifestBytes else limits.maxArchiveEntryBytes
            if (byteLength > entryCap) {
                throw BackupSizeLimitException("Archive entry exceeds maximum supported size")
            }
            totalDecompressed += byteLength
            if (totalDecompressed > limits.maxArchiveDecompressedBytes) {
                throw BackupSizeLimitException("Archive decompressed size exceeds maximum limit")
            }
        }

        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            recordEntry(manifestBytes.size, isManifest = true)
            zip.writeEntryBytes(MANIFEST, manifestBytes)

            recordEntry(labelsBytes.size)
            zip.writeEntryBytes(LABELS, labelsBytes)

            document.notes.forEachIndexed { index, note ->
                val noteBytes = render(note).toByteArray(StandardCharsets.UTF_8)
                recordEntry(noteBytes.size)
                zip.writeEntryBytes("notes/$index-${fileName(note)}", noteBytes)
            }
        }
        val zipBytes = output.toByteArray()
        if (zipBytes.size > limits.maxEncodedFileBytes) {
            throw BackupSizeLimitException("Compressed archive exceeds maximum supported size")
        }
        return zipBytes
    }

    fun parse(
        bytes: ByteArray,
        limits: BackupLimits = BackupLimits.STANDARD,
    ): BackupDocument {
        if (bytes.size > limits.maxEncodedFileBytes) {
            throw BackupSizeLimitException("Backup file exceeds maximum supported size")
        }

        var manifestContent: String? = null
        var labelsContent: String? = null
        val markdownEntries = linkedMapOf<String, String>()
        var total = 0L
        var entryCount = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > limits.maxArchiveEntries) {
                    throw BackupSizeLimitException("Archive has too many entries")
                }
                val name = entry.name
                if (name.contains("..") ||
                    name.startsWith("/") ||
                    name.startsWith("\\")
                ) {
                    throw BackupFormatException("Archive contains an unsafe entry path")
                }
                if (!entry.isDirectory) {
                    val entryLimit = if (name == MANIFEST) {
                        limits.maxArchiveManifestBytes
                    } else {
                        limits.maxArchiveEntryBytes
                    }
                    val remainingTotal = (limits.maxArchiveDecompressedBytes - total)
                        .coerceAtMost(entryLimit.toLong())
                        .toInt()
                    val retainContent = name == MANIFEST ||
                        (manifestContent == null && (name == LABELS || (name.startsWith("notes/") && name.endsWith(".md", ignoreCase = true))))
                    val content = zip.readLimited(entryLimit, remainingTotal, retainContent)
                    total += content.byteCount
                    if (total > limits.maxArchiveDecompressedBytes) {
                        throw BackupSizeLimitException("Archive is too large")
                    }
                    if (name == MANIFEST) {
                        manifestContent = content.bytes!!.toString(StandardCharsets.UTF_8)
                        markdownEntries.clear()
                        labelsContent = null
                    } else if (manifestContent == null) {
                        if (name == LABELS) {
                            labelsContent = content.bytes!!.toString(StandardCharsets.UTF_8)
                        } else if (name.startsWith("notes/") && name.endsWith(".md", ignoreCase = true)) {
                            markdownEntries[name] = content.bytes!!.toString(StandardCharsets.UTF_8)
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        if (entryCount == 0) {
            throw BackupFormatException("Not a valid Cairn archive")
        }

        manifestContent?.let { manifest ->
            return BackupCodec.decodePlaintext(manifest, limits)
        }

        val notes = markdownEntries.map { (path, content) -> parseMarkdown(path, content) }
        val labels = labelsContent
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.toList()
            ?: emptyList()

        if (notes.isEmpty() && labels.isEmpty()) {
            throw BackupFormatException("Archive contains no Cairn notes")
        }
        return BackupDocument(notes = notes, labels = labels).also {
            BackupValidator.validateDocument(it, limits)
        }
    }

    private fun render(note: BackupNote): String {
        val labels = note.labels.joinToString(", ") { it.replace("\n", " ") }
        val frontmatter = buildString {
            appendLine("---")
            appendLine("title: ${note.title.replace("\n", " ")}")
            appendLine("type: ${note.type}")
            appendLine("tint: ${note.tint}")
            appendLine("pinned: ${note.pinned}")
            appendLine("archived: ${note.archived}")
            appendLine("trashed: ${note.trashed}")
            appendLine("created: ${note.createdAt}")
            appendLine("updated: ${note.updatedAt}")
            if (note.trashedAt != null) appendLine("trashedAt: ${note.trashedAt}")
            if (labels.isNotEmpty()) appendLine("labels: $labels")
            appendLine("---")
        }
        val body = buildString {
            if (note.body.isNotBlank()) {
                appendLine(note.body.trimEnd())
                appendLine()
            }
            note.checklist.sortedBy { it.order }.forEach { item ->
                appendLine("- [${if (item.checked) "x" else " "}] ${item.text}")
            }
        }
        return frontmatter + body
    }

    private fun parseMarkdown(path: String, content: String): BackupNote {
        val normalized = content.replace("\r\n", "\n")
        val meta = mutableMapOf<String, String>()
        var body = normalized
        if (normalized.startsWith("---\n")) {
            val end = normalized.indexOf("\n---", startIndex = 4)
            if (end > 0) {
                normalized.substring(4, end).lineSequence().forEach { line ->
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        meta[line.take(colon).trim()] = line.substring(colon + 1).trim()
                    }
                }
                body = normalized.substring(end + 4).trimStart('\n')
            }
        }

        val declaredType = meta["type"]?.takeIf { it == "TEXT" || it == "CHECKLIST" }
        val checklist = mutableListOf<BackupChecklistItem>()
        val textLines = mutableListOf<String>()
        if (declaredType == "TEXT") {
            // A text note keeps checkbox-looking lines as ordinary body text.
            textLines += body.lines()
        } else {
            body.lineSequence().forEach { line ->
                val match = CHECKLIST_LINE.find(line)
                if (match != null) {
                    checklist += BackupChecklistItem(
                        text = match.groupValues[2],
                        checked = match.groupValues[1].equals("x", ignoreCase = true),
                        order = checklist.size,
                    )
                } else {
                    textLines += line
                }
            }
        }

        val inferredType = if (checklist.isNotEmpty()) "CHECKLIST" else "TEXT"
        val type = declaredType ?: inferredType
        val fallbackTitle = textLines.firstOrNull { it.startsWith("# ") }
            ?.removePrefix("# ")
            ?.trim()
            .orEmpty()
        val id = path.substringAfterLast('/').removeSuffix(".md").ifBlank { "imported" }

        return BackupNote(
            id = id,
            title = meta["title"] ?: fallbackTitle,
            body = textLines.joinToString("\n").trim(),
            type = type,
            tint = meta["tint"]?.toIntOrNull() ?: 0,
            pinned = meta["pinned"]?.toBooleanStrictOrNull() ?: false,
            archived = meta["archived"]?.toBooleanStrictOrNull() ?: false,
            trashed = meta["trashed"]?.toBooleanStrictOrNull() ?: false,
            createdAt = meta["created"]?.toLongOrNull() ?: System.currentTimeMillis(),
            updatedAt = meta["updated"]?.toLongOrNull() ?: System.currentTimeMillis(),
            trashedAt = meta["trashedAt"]?.toLongOrNull(),
            checklist = if (type == "CHECKLIST") checklist else emptyList(),
            labels = meta["labels"]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList(),
        )
    }

    private fun fileName(note: BackupNote): String {
        val slug = note.title
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(48)
            .ifBlank { "note" }
        return "${note.id.take(8)}-$slug.md"
    }

    private fun ZipOutputStream.writeEntryBytes(name: String, content: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(content)
        closeEntry()
    }

    private data class ReadEntryResult(val byteCount: Int, val bytes: ByteArray?)

    private fun InputStream.readLimited(
        maxEntryBytes: Int,
        maxTotalRemaining: Int,
        retain: Boolean,
    ): ReadEntryResult {
        val output = if (retain) ByteArrayOutputStream() else null
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            if (total > maxEntryBytes) {
                throw BackupSizeLimitException("Archive entry is too large")
            }
            if (total > maxTotalRemaining) {
                throw BackupSizeLimitException("Archive is too large")
            }
            output?.write(buffer, 0, read)
        }
        return ReadEntryResult(byteCount = total, bytes = output?.toByteArray())
    }
}
