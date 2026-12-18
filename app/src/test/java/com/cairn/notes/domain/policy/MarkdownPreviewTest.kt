package com.cairn.notes.domain.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownPreviewTest {

    @Test
    fun `strips headings, emphasis, code, and links`() {
        val preview = MarkdownPreview.render(
            """
            # Trip plan
            Pack **light** and bring `passport`.
            See [the route](https://example.invalid/route) and ~~cancel~~ nothing.
            """.trimIndent(),
        )
        assertEquals("Trip plan Pack light and bring passport. See the route and cancel nothing.", preview)
    }

    @Test
    fun `keeps list semantics as bullets`() {
        val preview = MarkdownPreview.render("- milk\n- bread\n1. eggs")
        assertEquals("• milk • bread eggs", preview)
    }

    @Test
    fun `preserves underscores inside words`() {
        val preview = MarkdownPreview.render("Set my_variable to 10 and _emphasize_ this.")
        assertEquals("Set my_variable to 10 and emphasize this.", preview)
    }

    @Test
    fun `caps very long previews`() {
        val preview = MarkdownPreview.render("x".repeat(1_000), maxChars = 100)
        assertEquals(100, preview.length)
        assertTrue(preview.isNotEmpty())
    }

    @Test
    fun `bounds work on massive markdown bodies`() {
        val hugeBody = "# Title\n" + "**word** ".repeat(60_000)
        val startNanos = System.nanoTime()
        val preview = MarkdownPreview.render(hugeBody, maxChars = 600)
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000
        assertEquals(600, preview.length)
        assertTrue("Expected bounded preview, took ${elapsedMs}ms", elapsedMs < 1_000)
    }
}
