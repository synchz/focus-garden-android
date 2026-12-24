package org.synchz.focusgarden

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focus Garden is offline only and its session data never leaves the device. This reads the
 * manifest sources of every module (the test runs with the :app module directory as working
 * directory) and the backup rules, so a change that adds network access or lets the database into
 * a backup or a device transfer fails here.
 */
class OfflinePolicyTest {

    private val manifests: List<File> = listOf(File("src/main/AndroidManifest.xml")) +
        listOf("../feature", "../core")
            .flatMap { root -> File(root).listFiles().orEmpty().toList() }
            .map { File(it, "src/main/AndroidManifest.xml") }
            .filter { it.isFile }

    private val appManifest = File("src/main/AndroidManifest.xml").readText()

    @Test
    fun manifestsOfEveryModuleAreRead() {
        assertTrue(manifests.any { it.path.contains("feature/focus") })
        assertTrue(manifests.any { it.path.contains("feature/garden") })
        assertTrue(manifests.any { it.path.contains("feature/history") })
    }

    @Test
    fun noModuleRequestsNetworkAccess() {
        manifests.forEach { file ->
            val text = file.readText()
            assertFalse("$file requests INTERNET", text.contains("android.permission.INTERNET"))
            assertFalse(
                "$file requests ACCESS_NETWORK_STATE",
                text.contains("android.permission.ACCESS_NETWORK_STATE"),
            )
        }
    }

    @Test
    fun theOnlyPermissionAnyModuleAsksForIsTheNotificationOne() {
        val permissions = manifests.flatMap { file ->
            Regex("""<uses-permission\s+android:name="([^"]+)"""").findAll(file.readText()).map { it.groupValues[1] }.toList()
        }
        assertEquals(listOf("android.permission.POST_NOTIFICATIONS"), permissions)
    }

    @Test
    fun everyReceiverAndServiceIsNotExported() {
        val components = Regex("""<(receiver|service)\b[^>]*>""", RegexOption.DOT_MATCHES_ALL).findAll(appManifest).toList()
        assertTrue("the completion alarm receiver is declared", components.any { it.value.contains("CompletionAlarmReceiver") })
        components.forEach { assertTrue("${it.value} is exported", it.value.contains("""android:exported="false"""")) }
    }

    @Test
    fun backupIsOffAndBothRuleFilesAreReferenced() {
        assertTrue(appManifest.contains("""android:allowBackup="false""""))
        assertTrue(appManifest.contains("""android:dataExtractionRules="@xml/data_extraction_rules""""))
        assertTrue(appManifest.contains("""android:fullBackupContent="@xml/backup_rules""""))
    }

    private val legacyRules = File("src/main/res/xml/backup_rules.xml").readText()
    private val extractionRules = File("src/main/res/xml/data_extraction_rules.xml").readText()

    @Test
    fun legacyBackupRulesExcludeEveryDomainAndIncludeNothing() {
        assertEquals(emptyList<String>(), legacyBackupProblems(legacyRules))
    }

    @Test
    fun cloudBackupAndDeviceTransferExcludeEveryDomainAndIncludeNothing() {
        assertEquals(emptyList<String>(), dataExtractionProblems(extractionRules))
    }

    @Test
    fun removingAnyLegacyExclusionIsReported() {
        REQUIRED_DOMAINS.forEach { domain ->
            val mutated = legacyRules.replace(excludeLine(domain), "")
            assertTrue("mutation did not apply for $domain", mutated != legacyRules)
            assertEquals(
                listOf("backup_rules does not exclude $domain"),
                legacyBackupProblems(mutated),
            )
        }
    }

    @Test
    fun removingAnyExclusionFromEitherSectionIsReported() {
        EXTRACTION_SECTIONS.forEach { section ->
            REQUIRED_DOMAINS.forEach { domain ->
                val mutated = mutateSection(extractionRules, section) {
                    it.replace(excludeLine(domain), "")
                }
                assertEquals(
                    listOf("<$section> does not exclude $domain"),
                    dataExtractionProblems(mutated),
                )
            }
        }
    }

    @Test
    fun anIncludeOrACommentedOutExclusionIsReported() {
        val include = """<include domain="database" path="." />"""
        assertEquals(
            listOf("backup_rules has an <include>"),
            legacyBackupProblems(
                legacyRules.replace("</full-backup-content>", "$include</full-backup-content>"),
            ),
        )
        EXTRACTION_SECTIONS.forEach { section ->
            assertEquals(
                listOf("<$section> has an <include>"),
                dataExtractionProblems(mutateSection(extractionRules, section) { it + include }),
            )
        }
        val commented = legacyRules.replace(excludeLine("database"), "<!-- ${excludeLine("database")} -->")
        assertEquals(listOf("backup_rules does not exclude database"), legacyBackupProblems(commented))
    }

    private companion object {
        val REQUIRED_DOMAINS = listOf("root", "file", "database", "sharedpref", "external")
        val EXTRACTION_SECTIONS = listOf("cloud-backup", "device-transfer")

        fun excludeLine(domain: String) = """<exclude domain="$domain" path="." />"""

        fun stripComments(xml: String) = xml.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")

        fun sectionRegex(section: String) = Regex("<$section>(.*?)</$section>", RegexOption.DOT_MATCHES_ALL)

        /** Problems in one rules body: an `<include>`, or a required domain without `path="."` exclusion. */
        fun exclusionProblems(body: String, where: String): List<String> {
            val problems = mutableListOf<String>()
            if (body.contains("<include")) problems += "$where has an <include>"
            REQUIRED_DOMAINS.forEach { domain ->
                val exclude = Regex("""<exclude\s+domain="$domain"\s+path="\."\s*/>""")
                if (!exclude.containsMatchIn(body)) problems += "$where does not exclude $domain"
            }
            return problems
        }

        fun legacyBackupProblems(xml: String): List<String> =
            exclusionProblems(stripComments(xml), "backup_rules")

        fun dataExtractionProblems(xml: String): List<String> {
            val text = stripComments(xml)
            return EXTRACTION_SECTIONS.flatMap { section ->
                val body = sectionRegex(section).find(text)?.groupValues?.get(1)
                if (body == null) listOf("missing <$section>") else exclusionProblems(body, "<$section>")
            }
        }

        /** Applies [change] to the body of [section] only and checks the mutation took effect. */
        fun mutateSection(xml: String, section: String, change: (String) -> String): String {
            val match = sectionRegex(section).find(xml) ?: error("missing <$section>")
            val body = match.groupValues[1]
            val changed = change(body)
            check(changed != body) { "mutation did not apply to <$section>" }
            return xml.replaceRange(match.range, "<$section>$changed</$section>")
        }
    }
}
