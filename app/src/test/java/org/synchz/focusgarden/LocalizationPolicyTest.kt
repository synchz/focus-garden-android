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

    /**
     * The `Path()` scan follows braces, not a fixed number of lines: a cache block opened many
     * lines earlier passes, and a per-frame block nested in it, a `DrawScope` function after a
     * `remember` line, or a `Path()` with no cache block at all is still found.
     */
    @Test
    fun pathScanFollowsBlocksNotLineDistance() {
        val code = """
            |val ring = Modifier.drawWithCache {
            |    val stroke = Stroke(width = 4f)
            |    val radius = size.minDimension / 2f
            |    val center = Offset(size.width / 2f, size.height / 2f)
            |    if (radius > 0f) {
            |        val farCached = Path()
            |    }
            |    onDrawBehind {
            |        drawCircle(Color.Green, radius, center, style = stroke)
            |
            |        drawPath(Path(), Color.Green)
            |    }
            |}
            |val stroke = remember { Stroke(1f) }
            |fun DrawScope.leaf(base: Offset): Unit {
            |    val leafPath = Path()
            |}
            |Canvas(modifier = Modifier.size(48.dp).padding(4.dp)) {
            |    val inCanvas = Path()
            |}
            |val inGenericRemember = remember<Path>(size) {
            |    Path()
            |}
            |// drawPath(Path(), Color.Red) in a comment
            |val text = "Path() in a string { is not code"
            |/* Path()
            |   in a block comment */
            |fun plain() {
            |    val notInACacheBlock = Path()
            |}
            |val one = Modifier.drawWithCache { onDrawWithContent { drawPath(Path(), Color.Red) } }
            |val qualified = remember { androidx.compose.ui.graphics.Path() }
            |val other = MyPath()
        """.trimMargin().lines()
        assertEquals(listOf(11, 16, 19, 29, 31), uncachedPaths(code).map { it.substringBefore(':').toInt() })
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
     * `remember`. The source is scanned with comments and string literals blanked out, and every
     * `{` is classified by the call or declaration that opens it: `drawWithCache`/`remember` open a
     * cache block; `onDrawBehind`, `onDrawWithContent`, `drawBehind`, `drawWithContent`, `Canvas`
     * and the body of a `DrawScope` extension function run on every frame. A `Path()` passes only
     * when the innermost classified block around it is a cache block, however many lines away it
     * opens; a per-frame block nested inside the cache block, or no cache block at all, fails.
     */
    private fun uncachedPaths(lines: List<String>): List<String> {
        val code = blankCommentsAndStrings(lines.joinToString("\n"))
        val lineStarts = buildList {
            add(0)
            code.forEachIndexed { i, c -> if (c == '\n') add(i + 1) }
        }
        fun lineOf(offset: Int): Int = lineStarts.indexOfLast { it <= offset }
        val pathOffsets = PATH_CALL.findAll(code).map { it.range.first }.toSet()
        val stack = ArrayDeque<BlockKind>()
        var headerStart = 0
        val offenders = sortedSetOf<Int>()
        code.forEachIndexed { i, c ->
            if (i in pathOffsets) {
                val innermost = stack.lastOrNull { it != BlockKind.OTHER }
                if (innermost != BlockKind.CACHE) offenders += lineOf(i)
            }
            when (c) {
                '{' -> {
                    stack.addLast(blockKind(code.substring(headerStart, i)))
                    headerStart = i + 1
                }
                '}' -> {
                    stack.removeLastOrNull()
                    headerStart = i + 1
                }
                ';' -> headerStart = i + 1
            }
        }
        return offenders.map { "${it + 1}: ${lines[it].trim()}" }
    }

    private enum class BlockKind { CACHE, PER_FRAME, OTHER }

    /**
     * Kind of the block whose `{` follows [header] (the code since the previous `{`, `}` or `;`).
     * Read backwards without a backtracking regex: an optional return type, the argument list
     * (balanced parentheses), optional type arguments, then the name of the call or function.
     */
    private fun blockKind(header: String): BlockKind {
        var end = header.trimEnd().length
        var hadArguments = false
        RETURN_TYPE.find(header.substring(maxOf(0, end - 120), end))?.let { end -= it.value.length }
        end = header.substring(0, end).trimEnd().length
        if (end > 0 && header[end - 1] == ')') {
            end = matchingOpen(header, end - 1, '(', ')') ?: return BlockKind.OTHER
            end = header.substring(0, end).trimEnd().length
            hadArguments = true
        }
        if (end > 0 && header[end - 1] == '>') {
            end = matchingOpen(header, end - 1, '<', '>') ?: return BlockKind.OTHER
            end = header.substring(0, end).trimEnd().length
        }
        var nameStart = end
        while (nameStart > 0 && (header[nameStart - 1].isLetterOrDigit() || header[nameStart - 1] == '_')) nameStart--
        val name = header.substring(nameStart, end)
        val before = header.substring(maxOf(0, nameStart - 60), nameStart)
        return when {
            hadArguments && DRAW_SCOPE_FUNCTION.containsMatchIn(before) -> BlockKind.PER_FRAME
            name in CACHE_OPENERS -> BlockKind.CACHE
            name in PER_FRAME_OPENERS -> BlockKind.PER_FRAME
            else -> BlockKind.OTHER
        }
    }

    /** Index of the [open] that matches the [close] at [closeIndex] in [text], or null. */
    private fun matchingOpen(text: String, closeIndex: Int, open: Char, close: Char): Int? {
        var depth = 0
        for (k in closeIndex downTo 0) {
            when (text[k]) {
                close -> depth++
                open -> if (--depth == 0) return k
            }
        }
        return null
    }

    /**
     * [source] with every comment and string or char literal replaced by spaces (newlines kept), so
     * offsets and line numbers stay the same and braces or `Path()` in text are ignored.
     */
    private fun blankCommentsAndStrings(source: String): String {
        val out = StringBuilder(source)
        fun blank(from: Int, to: Int) {
            for (k in from until minOf(to, source.length)) if (source[k] != '\n') out.setCharAt(k, ' ')
        }
        var i = 0
        while (i < source.length) {
            when {
                source.startsWith("//", i) -> {
                    val end = source.indexOf('\n', i).let { if (it < 0) source.length else it }
                    blank(i, end); i = end
                }
                source.startsWith("/*", i) -> {
                    val end = source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }
                    blank(i, end); i = end
                }
                source.startsWith("\"\"\"", i) -> {
                    val end = source.indexOf("\"\"\"", i + 3).let { if (it < 0) source.length else it + 3 }
                    blank(i, end); i = end
                }
                source[i] == '"' || source[i] == '\'' -> {
                    val quote = source[i]
                    var j = i + 1
                    while (j < source.length && source[j] != quote && source[j] != '\n') {
                        j += if (source[j] == '\\') 2 else 1
                    }
                    val end = minOf(j + 1, source.length)
                    blank(i, end); i = end
                }
                else -> i++
            }
        }
        return out.toString()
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
        val PATH_CALL = Regex("""(?<!\w)Path\(\s*\)""")
        /** A return type (`: Unit`) between a function's argument list and its body. */
        val RETURN_TYPE = Regex(""":\s*[\w.<>?]+\s*$""")
        val DRAW_SCOPE_FUNCTION = Regex("""\bfun\s+DrawScope\.$""")
        val CACHE_OPENERS = setOf("drawWithCache", "remember")
        val PER_FRAME_OPENERS = setOf("onDrawBehind", "onDrawWithContent", "drawBehind", "drawWithContent", "Canvas")
    }
}
