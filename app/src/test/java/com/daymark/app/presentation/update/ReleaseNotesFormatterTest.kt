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
}
