package org.synchz.focusgarden.feature.garden

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * aapt2 trims leading and trailing whitespace of an unquoted string resource, so a separator such
 * as ", " would ship as ",". Whitespace that matters must sit inside double quotes.
 */
class StringResourceWhitespaceTest {

    private val strings = File("src/main/res").walkTopDown()
        .filter { it.isFile && it.name == "strings.xml" }
        .toList()

    private val value = Regex("""<(string|item)\b[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)

    @Test
    fun stringFilesAreFound() = assertTrue("no strings.xml under src/main/res", strings.isNotEmpty())

    @Test
    fun noUnquotedEdgeWhitespace() {
        val offenders = strings.flatMap { file ->
            value.findAll(file.readText()).map { it.groupValues[2] }
                .filter { text -> !(text.startsWith("\"") && text.endsWith("\"")) }
                .filter { text -> text.isNotEmpty() && (text.first().isWhitespace() || text.last().isWhitespace()) }
                .map { "${file.path}: [$it]" }
                .toList()
        }
        assertEquals("unquoted leading or trailing whitespace", emptyList<String>(), offenders)
    }

    @Test
    fun summarySeparatorKeepsItsSpace() {
        val text = File("src/main/res/values/strings.xml").readText()
        val separator = Regex("""name="garden_summary_separator">(.*?)</string>""").find(text)!!.groupValues[1]
        assertEquals("\", \"", separator)
    }
}
