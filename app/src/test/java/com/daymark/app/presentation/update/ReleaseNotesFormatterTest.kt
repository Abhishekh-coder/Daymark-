package com.daymark.app.presentation.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesFormatterTest {

    @Test
    fun `strips markdown headings bold italic inline code links and bullets cleanly`() {
        val raw = """
            ## What's Fixed in Daymark v2.4.2
            - **Fixed:** Local profile-photo selection in **Settings -> Personal Profile** now uses `PickVisualMedia`.
            - *Improved:* Fallback to initials when restoring `.daymark` backups.
            * See [Release Notes](https://github.com/Abhishekh-coder/Daymark-/releases) for details.
        """.trimIndent()

        val plain = ReleaseNotesFormatter.formatAsPlainText(raw)

        assertFalse("Should not contain ##", plain.contains("##"))
        assertFalse("Should not contain **", plain.contains("**"))
        assertFalse("Should not contain backticks", plain.contains("`"))
        assertFalse("Should not contain raw link syntax", plain.contains("]("))
        assertTrue(plain.contains("What's Fixed in Daymark v2.4.2"))
        assertTrue(plain.contains("• Fixed: Local profile-photo selection in Settings -> Personal Profile now uses PickVisualMedia."))
        assertTrue(plain.contains("• Improved: Fallback to initials when restoring .daymark backups."))
        assertTrue(plain.contains("• See Release Notes for details."))
    }

    @Test
    fun `summary limits output lines and strips markdown markers`() {
        val raw = """
            ## Heading One
            - **Item 1:** First line
            - **Item 2:** Second line
            - **Item 3:** Third line
            - **Item 4:** Fourth line
            - **Item 5:** Fifth line
        """.trimIndent()

        val summary = ReleaseNotesFormatter.formatAsSummary(raw, maxLines = 4).text
        assertFalse(summary.contains("##"))
        assertFalse(summary.contains("**"))
        assertTrue(summary.contains("Item 1: First line"))
        assertFalse(summary.contains("Item 5: Fifth line"))
        assertEquals(4, summary.lines().count { it.isNotBlank() })
    }

    @Test
    fun `blank and plain text notes render safely`() {
        assertEquals("", ReleaseNotesFormatter.formatAsPlainText("   \n  "))
        assertEquals("Bug fixes and stability improvements.", ReleaseNotesFormatter.formatAsPlainText("Bug fixes and stability improvements."))
    }

    @Test
    fun `strips numbered lists blockquotes horizontal rules and stray markers`() {
        val raw = """
            ### Highlights
            ---
            1. **First item** with _italic_ text
            2. Second item with `inline` code
            > Note: Preserves **existing data
        """.trimIndent()

        val formatted = ReleaseNotesFormatter.formatAsPlainText(raw)

        assertFalse("Should not contain ###", formatted.contains("###"))
        assertFalse("Should not contain ---", formatted.contains("---"))
        assertFalse("Should not contain **", formatted.contains("**"))
        assertFalse("Should not contain backticks", formatted.contains("`"))
        assertFalse("Should not contain leading >", formatted.contains("> "))
        assertTrue(formatted.contains("Highlights"))
        assertTrue(formatted.contains("1. First item with italic text"))
        assertTrue(formatted.contains("2. Second item with inline code"))
        assertTrue(formatted.contains("Note: Preserves existing data"))
    }

    @Test
    fun `summary skips horizontal rules and formats long release notes cleanly`() {
        val raw = """
            ## Daymark v2.5.1
            ---
            - **Fix 1:** Notification diagnostics
            - **Fix 2:** Update dialog layout
            - **Fix 3:** Sequential time picker
            - **Fix 4:** Checkbox undo
            - **Fix 5:** Extra line
        """.trimIndent()

        val summary = ReleaseNotesFormatter.formatAsSummary(raw, maxLines = 4).text
        assertFalse(summary.contains("---"))
        assertFalse(summary.contains("##"))
        assertTrue(summary.contains("Daymark v2.5.1"))
        assertTrue(summary.contains("• Fix 3: Sequential time picker"))
        assertFalse(summary.contains("Fix 5"))
    }
}
