package org.synchz.focusgarden

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Source and resource rules for user-visible text, checked over `:app` and every feature module
 * (the test runs with the `:app` module directory as working directory, like [OfflinePolicyTest]):
 *
 * - No hardcoded UI text in Kotlin: no string literal as `Text(...)`, `text =`,
 *   `contentDescription =` or `stateDescription =`. (Animation `label`s are debug names, not UI.)
 * - No fixed locale for display: no `Locale.US`-style constant, `Locale(...)` or
 *   `Locale.forLanguageTag(...)`. The locale comes from the configuration.
 * - No number turned into display text with `toString()`, which ignores the locale's digits.
 * - Every plural has an `other` item, and every string with more than one placeholder numbers
 *   them (`%1$s`, `%2$d`), so translators can reorder them.
 * - Drawing code does not allocate a `Path` per frame: every `Path()` is created in the cache
 *   block of `drawWithCache` (or in a `remember`) and rewound, never in `Canvas { }`,
 *   `drawBehind { }`, `onDrawBehind { }` or a `DrawScope` function that runs on every draw.
 *
 * These are checks on text, not on behavior: a screen reader walkthrough and a pseudolocale run
 * are still manual (see docs/verification/FG-12-a11y-l10n-perf-hardening.md).
 */
class LocalizationPolicyTest {

    private val moduleDirs: List<File> = listOf(File(".")) +
        listOf("focus", "garden", "history").map { File("../feature/$it") }

    private val kotlinSources: List<File> = moduleDirs.flatMap { module ->
        File(module, "src/main").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private val stringFiles: List<File> = moduleDirs.map { File(it, "src/main/res/values/strings.xml") }

    @Test
    fun everyModuleHasSourcesAndAStringsFile() {
        moduleDirs.forEach { module ->
            assertTrue("$module has no Kotlin sources", kotlinSources.any { it.path.startsWith(module.path) })
        }
        stringFiles.forEach { assertTrue("$it is missing", it.isFile) }
    }

    @Test
    fun noHardcodedUserVisibleTextInKotlin() {
        assertNoMatches(LITERAL_TEXT, "hardcoded UI text; use stringResource")
    }

    @Test
    fun noFixedLocaleForDisplay() {
        assertNoMatches(FIXED_LOCALE, "fixed locale; use the configuration locale")
    }

    @Test
    fun numbersAreNotTurnedIntoDisplayTextWithToString() {
        assertNoMatches(DISPLAY_TO_STRING, "toString() for display ignores the locale; use NumberFormat or a string resource")
    }

    @Test
    fun drawingCodeDoesNotAllocateAPathPerFrame() {
        val offenders = kotlinSources.flatMap { file -> uncachedPaths(file.readLines()).map { "${file.path}:$it" } }
        assertEquals("Path() allocated in draw code; cache it with drawWithCache", emptyList<String>(), offenders)
    }

    @Test
    fun everyPluralHasAnOtherItem() {
        val offenders = stringFiles.flatMap { file ->
            elements(file, "plurals").filter { plural ->
                val items = plural.getElementsByTagName("item")
                (0 until items.length).none { (items.item(it) as Element).getAttribute("quantity") == "other" }
            }.map { "${file.path}: ${it.getAttribute("name")}" }
        }
        assertEquals("plurals without an 'other' item", emptyList<String>(), offenders)
    }

    @Test
    fun stringsWithSeveralPlaceholdersNumberThem() {
        val unnumbered = Regex("""%(?!\d+\$)[-#+ 0,(]*\d*(\.\d+)?[sdfxcb]""")
        val numbered = Regex("""%\d+\$""")
        val offenders = stringFiles.flatMap { file ->
            val texts = elements(file, "string").map { it.getAttribute("name") to it.textContent } +
                elements(file, "plurals").flatMap { plural ->
                    val items = plural.getElementsByTagName("item")
                    (0 until items.length).map { plural.getAttribute("name") to items.item(it).textContent }
                }
            texts.filter { (_, text) ->
                val count = unnumbered.findAll(text).count() + numbered.findAll(text).count()
                count > 1 && unnumbered.containsMatchIn(text)
            }.map { (name, _) -> "${file.path}: $name" }
        }
        assertEquals("strings with several unnumbered placeholders", emptyList<String>(), offenders)
    }

    /** Each detector finds a planted violation, so a passing check is not a detector that matches nothing. */
    @Test
    fun detectorsFindPlantedViolations() {
        assertTrue(violates(LITERAL_TEXT, """    Text("Start")"""))
        assertTrue(violates(LITERAL_TEXT, """        contentDescription = "Plant","""))
        assertTrue(violates(FIXED_LOCALE, """    val f = DateTimeFormatter.ofPattern("d MMM", Locale.US)"""))
        assertTrue(violates(FIXED_LOCALE, """    val f = NumberFormat.getInstance(Locale.FRANCE)"""))
        assertTrue(violates(FIXED_LOCALE, """    val l = Locale("en")"""))
        assertTrue(violates(FIXED_LOCALE, """    val l = Locale.forLanguageTag("en-US")"""))
        assertTrue(!violates(FIXED_LOCALE, """    val l = LocalConfiguration.current.locales[0]"""))
        assertTrue(!violates(FIXED_LOCALE, """    val l = Locale.getDefault()"""))
        assertTrue(violates(DISPLAY_TO_STRING, """        value = state.count.toString(),"""))
        assertTrue(violates(DISPLAY_TO_STRING, """    Text(state.count.toString())"""))
        assertTrue(!violates(LITERAL_TEXT, """    // Text("in a comment")"""))
        assertTrue(!violates(LITERAL_TEXT, """        label = "sway-angle","""))
        val draw = """
            |private fun DrawScope.drawLeaf(
            |    base: Offset,
            |) {
            |    val path = Path().apply { moveTo(base.x, base.y) }
            |}
            |Canvas(modifier) {
            |    drawPath(Path(), Color.Green)
            |}
            |Spacer(
            |    modifier = modifier.drawWithCache {
            |        val cached = Path()
            |        onDrawBehind { drawPath(cached, Color.Green) }
            |    },
            |)
            |val remembered = remember { Path() }
        """.trimMargin().lines()
        assertEquals(listOf(4, 7), uncachedPaths(draw).map { it.substringBefore(':').toInt() })
    }

    private fun violates(pattern: Regex, line: String): Boolean {
        val code = line.substringBefore("//").trimStart()
        if (code.startsWith("*") || code.startsWith("/*")) return false
        return pattern.containsMatchIn(code)
    }

    private fun assertNoMatches(pattern: Regex, message: String) {
        val offenders = kotlinSources.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                if (violates(pattern, line)) "${file.path}:${index + 1}: ${line.trim()}" else null
            }
        }
        assertEquals(message, emptyList<String>(), offenders)
    }

    /**
     * `line: code` of each `Path()` that is not created in a `drawWithCache` cache block or a
     * `remember`: the same line or one of the two lines before it must open that block, before any
     * `onDrawBehind`/`onDrawWithContent` (which runs on every frame).
     */
    private fun uncachedPaths(lines: List<String>): List<String> = lines.mapIndexedNotNull { index, line ->
        if (!line.substringBefore("//").contains("Path()")) return@mapIndexedNotNull null
        val context = lines.subList(maxOf(0, index - 2), index + 1).joinToString("\n")
        val cached = CACHE_BLOCK.findAll(context).lastOrNull()
        val perFrame = PER_FRAME_BLOCK.findAll(context).lastOrNull()
        val ok = cached != null && (perFrame == null || perFrame.range.first < cached.range.first)
        if (ok) null else "${index + 1}: ${line.trim()}"
    }

    private fun elements(file: File, tag: String): List<Element> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private companion object {
        val LITERAL_TEXT = Regex("""(\bText\(\s*"|\b(text|contentDescription|stateDescription)\s*=\s*")""")
        /** A `Locale` constant (`Locale.US`, `Locale.FRANCE`), constructor or language tag. */
        val FIXED_LOCALE = Regex("""\bLocale(\.[A-Z][A-Z_]*\b|\(|\.forLanguageTag\()""")
        val DISPLAY_TO_STRING = Regex("""(\b(text|value)\s*=\s*[^\n]*|\bText\(\s*[^\n]*)\.toString\(\)""")
        val CACHE_BLOCK = Regex("""\b(drawWithCache|remember)\s*(\([^)]*\))?\s*\{""")
        val PER_FRAME_BLOCK = Regex("""\b(onDrawBehind|onDrawWithContent|drawBehind|drawWithContent|Canvas)\b""")
    }
}
