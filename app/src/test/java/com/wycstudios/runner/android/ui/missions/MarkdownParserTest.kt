package com.wycstudios.runner.android.ui.missions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun parsesHeadingsParagraphsListsBlockquotesAndThematicBreaks() {
        val md = """
            # Search benchmarks

            Cold searches took **61% less time** with *trigram* ~~linear~~ `fast_search_index`.

            - All 48 tests passed.
            - [Run 218](https://github.com/yicheng47/runner/actions/runs/218) has full results.

            1. First step
            2. Second step
               with continuation

            > Keep the old index for one release.

            ---
        """.trimIndent()

        val blocks = MarkdownParser.parse(md)
        assertEquals(6, blocks.size)

        val heading = blocks[0] as MarkdownBlock.Heading
        assertEquals(1, heading.level)
        assertEquals(listOf(MarkdownInline.Text("Search benchmarks")), heading.inlines)

        val para = blocks[1] as MarkdownBlock.Paragraph
        assertTrue(para.inlines.any { it is MarkdownInline.Bold })
        assertTrue(para.inlines.any { it is MarkdownInline.Italic })
        assertTrue(para.inlines.any { it is MarkdownInline.Strikethrough })
        assertTrue(para.inlines.contains(MarkdownInline.Code("fast_search_index")))

        val bullets = blocks[2] as MarkdownBlock.BulletList
        assertEquals(2, bullets.items.size)
        assertEquals(
            MarkdownInline.Link("Run 218", "https://github.com/yicheng47/runner/actions/runs/218"),
            bullets.items[1][0],
        )

        val ordered = blocks[3] as MarkdownBlock.OrderedList
        assertEquals(1, ordered.start)
        assertEquals(2, ordered.items.size)
        assertEquals(listOf(MarkdownInline.Text("Second step with continuation")), ordered.items[1])

        val quote = blocks[4] as MarkdownBlock.BlockQuote
        assertEquals(1, quote.blocks.size)
        assertEquals(
            MarkdownBlock.Paragraph(listOf(MarkdownInline.Text("Keep the old index for one release."))),
            quote.blocks[0],
        )

        assertEquals(MarkdownBlock.ThematicBreak, blocks[5])
    }

    @Test
    fun parsesTablesWithColumnAlignmentsAndEscapedPipes() {
        val md = """
            | Query | Before | After |
            | :--- | :---: | ---: |
            | Cold \| Warm | 420 ms | **164 ms** |
            | Repeat | 95 ms | 38 ms |
        """.trimIndent()

        val blocks = MarkdownParser.parse(md)
        assertEquals(1, blocks.size)
        val table = blocks[0] as MarkdownBlock.Table
        assertEquals(
            listOf(TableAlignment.Left, TableAlignment.Center, TableAlignment.Right),
            table.alignments,
        )
        assertEquals(3, table.headers.size)
        assertEquals(2, table.rows.size)
        assertEquals(listOf(MarkdownInline.Text("Cold | Warm")), table.rows[0][0])
        assertEquals(listOf(MarkdownInline.Bold(listOf(MarkdownInline.Text("164 ms")))), table.rows[0][2])
    }

    @Test
    fun parsesFencedCodeBlocksWithLanguageAndUnclosedFallback() {
        val md = """
            ### Reproduce locally
            ```bash
            cargo nextest run -p runner-core search
            cargo bench -p runner-core search_cold
            ```
            ~~~kotlin
            val x = `not_inline_code`
        """.trimIndent()

        val blocks = MarkdownParser.parse(md)
        assertEquals(3, blocks.size)
        assertEquals(3, (blocks[0] as MarkdownBlock.Heading).level)

        val bash = blocks[1] as MarkdownBlock.CodeBlock
        assertEquals("bash", bash.language)
        assertEquals(
            "cargo nextest run -p runner-core search\ncargo bench -p runner-core search_cold",
            bash.code,
        )

        val unclosed = blocks[2] as MarkdownBlock.CodeBlock
        assertEquals("kotlin", unclosed.language)
        assertEquals("val x = `not_inline_code`", unclosed.code)
    }

    @Test
    fun inlineLinksValidateHttpSchemePreserveSnakeCaseAndIgnoreMarkdownInsideCode() {
        val inlines = MarkdownParser.parseInlines(
            "Check `foo_bar **bold**` and https://example.com/docs. Also [bad](javascript:alert(1)) and snake_case_var.",
        )

        assertTrue(inlines.contains(MarkdownInline.Code("foo_bar **bold**")))
        assertTrue(
            inlines.contains(
                MarkdownInline.Link("https://example.com/docs", "https://example.com/docs"),
            ),
        )
        // Unsafe javascript: scheme degrades to plain text instead of clickable Link.
        assertTrue(inlines.none { it is MarkdownInline.Link && it.url.startsWith("javascript:") })
        // Underscores inside identifiers must not become italics.
        assertTrue(inlines.none { it is MarkdownInline.Italic })
        val fullText = inlines.filterIsInstance<MarkdownInline.Text>().joinToString("") { it.text }
        assertTrue(fullText.contains("bad"))
        assertTrue(fullText.contains("snake_case_var"))
    }

    @Test
    fun preservesHeadingTrailingHashWithoutWhitespaceAndParsesBoldItalic() {
        val blocks = MarkdownParser.parse(
            """
            ### C#
            ## Section title ##
            This is ***bold italic*** text.
            """.trimIndent(),
        )
        assertEquals(3, blocks.size)
        assertEquals(
            MarkdownBlock.Heading(3, listOf(MarkdownInline.Text("C#"))),
            blocks[0],
        )
        assertEquals(
            MarkdownBlock.Heading(2, listOf(MarkdownInline.Text("Section title"))),
            blocks[1],
        )
        val para = blocks[2] as MarkdownBlock.Paragraph
        assertTrue(
            para.inlines.contains(
                MarkdownInline.Bold(listOf(MarkdownInline.Italic(listOf(MarkdownInline.Text("bold italic"))))),
            ),
        )
    }
}
