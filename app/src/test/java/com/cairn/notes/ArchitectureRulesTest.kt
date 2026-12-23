package com.cairn.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Deterministic enforcement of package layering and Astryx UI token rules
 * previously maintained only in prose documentation.
 */
class ArchitectureRulesTest {

    private val mainRoot: File = locateMainSourceRoot()

    @Test
    fun `package layer boundaries are respected across app sources`() {
        val violations = mutableListOf<String>()
        kotlinFilesUnder(mainRoot).forEach { file ->
            val relPath = file.relativeTo(mainRoot).invariantSeparatorsPath
            violations += findLayerViolations(relPath, file.readText())
        }
        assertEquals(
            "Package layer boundary violations found:\n${violations.joinToString("\n")}",
            emptyList<String>(),
            violations,
        )
    }

    @Test
    fun `ui code uses Astryx tokens instead of raw colors, dp, sp, or TextStyle`() {
        val violations = mutableListOf<String>()
        val uiRoot = File(mainRoot, "ui")
        kotlinFilesUnder(uiRoot).forEach { file ->
            val relPath = file.relativeTo(mainRoot).invariantSeparatorsPath
            violations += findUiDesignViolations(relPath, file.readText())
        }
        assertEquals(
            "Astryx design-system violations found:\n${violations.joinToString("\n")}",
            emptyList<String>(),
            violations,
        )
    }

    @Test
    fun `kotlin source files contain no unused explicit imports`() {
        val violations = mutableListOf<String>()
        val sourceRoots = listOfNotNull(
            mainRoot,
            locateSourceRoot("test"),
            locateSourceRoot("androidTest"),
        )
        sourceRoots.forEach { root ->
            kotlinFilesUnder(root).forEach { file ->
                val relPath = file.relativeTo(root).invariantSeparatorsPath
                violations += findUnusedImportViolations(relPath, file.readText())
            }
        }
        assertEquals(
            "Unused imports found:\n${violations.joinToString("\n")}",
            emptyList<String>(),
            violations,
        )
    }

    @Test
    fun `unused import rule rejects unused explicit imports`() {
        assertTrue(
            findUnusedImportViolations(
                "Sample.kt",
                """
                package com.cairn.notes
                import java.io.File
                class Sample
                """.trimIndent(),
            ).isNotEmpty(),
        )
        assertEquals(
            emptyList<String>(),
            findUnusedImportViolations(
                "Sample.kt",
                """
                package com.cairn.notes
                import java.io.File
                class Sample(val f: File)
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun `layer boundary rules reject forbidden cross-layer imports`() {
        assertTrue(
            findLayerViolations(
                "ui/notes/BadScreen.kt",
                "import com.cairn.notes.data.local.NoteDao",
            ).isNotEmpty(),
        )
        assertTrue(
            findLayerViolations(
                "domain/model/BadModel.kt",
                "import com.cairn.notes.core.session.VaultSession",
            ).isNotEmpty(),
        )
        assertTrue(
            findLayerViolations(
                "core/session/BadSession.kt",
                "import com.cairn.notes.data.local.DatabaseProvider",
            ).isNotEmpty(),
        )
        assertTrue(
            findLayerViolations(
                "core/crypto/BadCrypto.kt",
                "import android.content.Context",
            ).isNotEmpty(),
        )
        assertTrue(
            findLayerViolations(
                "data/repository/BadRepo.kt",
                "import com.cairn.notes.ui.notes.NotesScreen",
            ).isNotEmpty(),
        )
    }

    @Test
    fun `ui design rules reject raw colors, dp, sp, and TextStyle outside token definitions`() {
        assertTrue(
            findUiDesignViolations(
                "ui/notes/BadScreen.kt",
                "val c = Color(0xFFFF0000)",
            ).isNotEmpty(),
        )
        assertTrue(
            findUiDesignViolations(
                "ui/notes/BadScreen.kt",
                "val c = Color.Red",
            ).isNotEmpty(),
        )
        assertTrue(
            findUiDesignViolations(
                "ui/notes/BadScreen.kt",
                "Modifier.padding(16.dp)",
            ).isNotEmpty(),
        )
        assertTrue(
            findUiDesignViolations(
                "ui/notes/BadScreen.kt",
                "val s = TextStyle(fontSize = 14.sp)",
            ).isNotEmpty(),
        )
        // Color.Transparent is allowed in components; theme palettes own raw Color(0x...).
        assertEquals(
            emptyList<String>(),
            findUiDesignViolations(
                "ui/design/astryx/component/AstryxButton.kt",
                "val c = Color.Transparent",
            ),
        )
        assertEquals(
            emptyList<String>(),
            findUiDesignViolations(
                "ui/design/astryx/theme/AstryxThemes.kt",
                "val c = Color(0xFF111111)",
            ),
        )
    }

    companion object {
        private val IMPORT_REGEX = Regex("""^\s*import\s+([A-Za-z0-9_.]+)""")
        private val EXPLICIT_IMPORT_REGEX = Regex("""^\s*import\s+([A-Za-z0-9_.]+)(?:\s+as\s+([A-Za-z0-9_]+))?\s*$""")
        private val IMPLICIT_OPERATOR_IMPORTS = setOf(
            "getValue",
            "setValue",
            "provideDelegate",
            "dp",
            "sp",
            "em",
            "plus",
            "minus",
            "times",
            "div",
        )
        private val RAW_COLOR_REGEX = Regex(
            """\bColor\s*\(|\bColor\.(Red|Blue|Green|Black|White|Gray|DarkGray|LightGray|Yellow|Cyan|Magenta|Unspecified)\b""",
        )
        private val RAW_DP_REGEX = Regex("""\b\d+(?:\.\d+)?\.dp\b""")
        private val RAW_TEXT_STYLE_REGEX = Regex("""\bTextStyle\s*\(|\b\d+(?:\.\d+)?\.sp\b""")

        internal fun findLayerViolations(relPath: String, content: String): List<String> {
            val violations = mutableListOf<String>()
            val layer = relPath.substringBefore('/', missingDelimiterValue = "")
            val isPureCrypto = relPath.startsWith("core/crypto/") && !relPath.endsWith("BiometricVaultKey.kt")

            content.lines().forEachIndexed { index, rawLine ->
                val match = IMPORT_REGEX.find(rawLine) ?: return@forEachIndexed
                val imported = match.groupValues[1]
                val lineNo = index + 1

                val forbidden = when (layer) {
                    "ui" -> imported.startsWith("com.cairn.notes.data.") ||
                        imported.startsWith("com.cairn.notes.di.")
                    "domain" -> imported.startsWith("com.cairn.notes.data.") ||
                        imported.startsWith("com.cairn.notes.ui.") ||
                        imported.startsWith("com.cairn.notes.di.") ||
                        imported.startsWith("com.cairn.notes.core.")
                    "data" -> imported.startsWith("com.cairn.notes.ui.") ||
                        imported.startsWith("com.cairn.notes.di.")
                    "core" -> imported.startsWith("com.cairn.notes.data.") ||
                        imported.startsWith("com.cairn.notes.ui.") ||
                        imported.startsWith("com.cairn.notes.di.") ||
                        (isPureCrypto && (imported.startsWith("android.") || imported.startsWith("androidx.")))
                    else -> false
                }
                if (forbidden) {
                    violations += "$relPath:$lineNo forbidden import '$imported'"
                }
            }
            return violations
        }

        internal fun findUiDesignViolations(relPath: String, content: String): List<String> {
            val violations = mutableListOf<String>()
            val cleaned = stripBlockComments(content)
            val allowRawColors = relPath.startsWith("ui/design/astryx/theme/")
            val allowRawDp = relPath.startsWith("ui/design/astryx/")
            val allowRawTextStyle = relPath == "ui/design/astryx/token/AstryxTypography.kt"

            cleaned.lines().forEachIndexed { index, rawLine ->
                val line = rawLine.substringBefore("//")
                val lineNo = index + 1
                if (!allowRawColors && RAW_COLOR_REGEX.containsMatchIn(line)) {
                    violations += "$relPath:$lineNo raw Color outside ui/design/astryx/theme/: ${line.trim()}"
                }
                if (!allowRawDp && RAW_DP_REGEX.containsMatchIn(line)) {
                    violations += "$relPath:$lineNo raw .dp outside ui/design/astryx/: ${line.trim()}"
                }
                if (!allowRawTextStyle && RAW_TEXT_STYLE_REGEX.containsMatchIn(line)) {
                    violations += "$relPath:$lineNo raw TextStyle/.sp outside AstryxTypography.kt: ${line.trim()}"
                }
            }
            return violations
        }

        internal fun findUnusedImportViolations(relPath: String, content: String): List<String> {
            val violations = mutableListOf<String>()
            val lines = content.lines()
            val bodyWithoutHeaders = lines
                .filterNot { it.trimStart().startsWith("import ") || it.trimStart().startsWith("package ") }
                .joinToString("\n")
            val cleanedBody = stripBlockComments(bodyWithoutHeaders)
                .lines()
                .joinToString("\n") { it.substringBefore("//") }

            lines.forEachIndexed { index, rawLine ->
                val match = EXPLICIT_IMPORT_REGEX.find(rawLine) ?: return@forEachIndexed
                val fqn = match.groupValues[1]
                if (fqn.endsWith(".*")) return@forEachIndexed
                val symbol = match.groupValues[2].ifEmpty { fqn.substringAfterLast('.') }
                if (symbol in IMPLICIT_OPERATOR_IMPORTS) return@forEachIndexed
                val wordRegex = Regex("""\b${Regex.escape(symbol)}\b""")
                if (!wordRegex.containsMatchIn(cleanedBody)) {
                    violations += "$relPath:${index + 1} unused import '$fqn'"
                }
            }
            return violations
        }

        private fun stripBlockComments(text: String): String =
            text.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)) { match ->
                match.value.map { if (it == '\n') '\n' else ' ' }.joinToString("")
            }

        private fun kotlinFilesUnder(dir: File): List<File> =
            dir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .sortedBy { it.invariantSeparatorsPath }
                .toList()

        private fun locateMainSourceRoot(): File =
            locateSourceRoot("main")
                ?: error("Could not locate app/src/main/java/com/cairn/notes from ${File(".").absolutePath}")

        private fun locateSourceRoot(sourceSet: String): File? {
            val candidates = listOf(
                File("src/$sourceSet/java/com/cairn/notes"),
                File("app/src/$sourceSet/java/com/cairn/notes"),
            )
            return candidates.firstOrNull { it.isDirectory }
        }
    }
}
