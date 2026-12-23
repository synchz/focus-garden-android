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

    @Test
    fun cloudBackupAndDeviceTransferExcludeTheDatabaseAndRoot() {
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        listOf("cloud-backup", "device-transfer").forEach { section ->
            val body = Regex("<$section>(.*?)</$section>", RegexOption.DOT_MATCHES_ALL)
                .find(rules)?.groupValues?.get(1)
            assertTrue("missing <$section>", body != null)
            assertFalse("<$section> includes something", body!!.contains("<include"))
            listOf("database", "root").forEach { domain ->
                assertTrue(
                    "<$section> does not exclude $domain",
                    body.contains("""<exclude domain="$domain" path="." />"""),
                )
            }
        }
    }

    @Test
    fun legacyBackupRulesExcludeTheDatabaseAndRoot() {
        val rules = File("src/main/res/xml/backup_rules.xml").readText()
        assertFalse(rules.contains("<include"))
        listOf("database", "root").forEach { domain ->
            assertTrue(rules.contains("""<exclude domain="$domain" path="." />"""))
        }
    }
}
