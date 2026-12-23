package org.synchz.focusgarden

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source level release and security invariants (FG-07). The test runs with the :app module
 * directory as working directory. The packaged release APK (merged manifest, R8 output) is checked
 * in CI by `.github/scripts/check-release-apk.sh`; this test catches the same mistakes earlier,
 * in the files a developer edits.
 */
class ReleaseHardeningTest {

    private val repoRoot = File("..").canonicalFile

    private val moduleDirs: List<File> = listOf(File(repoRoot, "app")) +
        listOf("feature", "core").flatMap { File(repoRoot, it).listFiles().orEmpty().toList() }
            .filter { File(it, "build.gradle.kts").isFile }

    /** Every manifest of every source set (main, debug, release, ...) of every module. */
    private val manifests: List<File> = moduleDirs.flatMap { module ->
        File(module, "src").listFiles().orEmpty().map { File(it, "AndroidManifest.xml") }.filter { it.isFile }
    }

    /** The release build type of app/build.gradle.kts, without comments. */
    private val releaseBlock: String = Regex("""\n {8}release\s*\{(.*?)\n {8}}""", RegexOption.DOT_MATCHES_ALL)
        .find(File("build.gradle.kts").readText())?.groupValues?.get(1).orEmpty()
        .lines().joinToString("\n") { it.substringBefore("//") }

    @Test
    fun everyModuleAndManifestIsRead() {
        val names = moduleDirs.map { it.relativeTo(repoRoot).path }.toSet()
        assertEquals(
            setOf("app", "core/data", "core/domain", "feature/focus", "feature/garden", "feature/history"),
            names,
        )
        listOf("app", "feature/focus", "feature/garden", "feature/history").forEach { module ->
            assertTrue("no manifest read for $module", manifests.any { it.path.contains("$module/src/main/") })
        }
    }

    @Test
    fun releaseBuildTypeRunsR8AndShrinksResources() {
        assertTrue("no release build type in app/build.gradle.kts", releaseBlock.isNotBlank())
        assertTrue(releaseBlock.contains("isMinifyEnabled = true"))
        assertTrue(releaseBlock.contains("isShrinkResources = true"))
        assertFalse(releaseBlock.contains("isDebuggable = true"))
        assertTrue(releaseBlock.contains("""getDefaultProguardFile("proguard-android-optimize.txt")"""))
        assertTrue(releaseBlock.contains(""""proguard-rules.pro""""))
    }

    @Test
    fun noSigningMaterialInAnyBuildFile() {
        // FG-07 builds an unsigned release. When signing is added, values must come from CI
        // secrets; relax this test then to forbid only literal values.
        moduleDirs.map { File(it, "build.gradle.kts") }.forEach { file ->
            val text = file.readText()
            listOf("storePassword", "keyPassword", "storeFile", "signingConfigs").forEach {
                assertFalse("$it in $file", text.contains(it))
            }
        }
    }

    @Test
    fun keepRulesInEveryModuleAreNarrow() {
        val ruleFiles = moduleDirs.flatMap { module ->
            module.walkTopDown().onEnter { it.name != "build" }.filter { it.isFile && it.extension in setOf("pro", "txt") }
                .filter { it.name.contains("proguard") || it.name.contains("consumer-rules") || it.extension == "pro" }
                .toList()
        }
        assertTrue("app/proguard-rules.pro not found", ruleFiles.any { it.path.endsWith("app/proguard-rules.pro") })
        ruleFiles.forEach { file ->
            file.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.forEach { rule ->
                assertFalse("broad rule '$rule' in $file", isBroadRule(rule))
            }
        }
    }

    @Test
    fun broadRuleCheckRejectsBlanketRulesOnly() {
        // Guards isBroadRule against a silent change.
        listOf(
            "-keep class ** { *; }",
            "-keep class org.synchz.focusgarden.** { *; }",
            "-keep class org.synchz.focusgarden.*",
            "-keep,allowobfuscation class org.synchz.**",
            "-keepnames class **",
            "-keep enum ** { *; }",
            "-keep @interface **",
            "-keep interface org.synchz.**{*;}",
            "-dontobfuscate",
            "-dontshrink",
            "-dontoptimize",
            "-ignorewarnings",
            "-dontwarn **",
            "-dontwarn *",
            "-include other.pro",
            "-applymapping old-mapping.txt",
            "-basedirectory ..",
        ).forEach { assertTrue("not rejected: $it", isBroadRule(it)) }
        listOf(
            "-keep class org.synchz.focusgarden.MainActivity",
            "-keep class * extends androidx.room.RoomDatabase { void <init>(); }",
            "-keepattributes SourceFile,LineNumberTable",
            "-renamesourcefileattribute SourceFile",
            "-dontwarn com.example.OptionalDependency",
        ).forEach { assertFalse("rejected: $it", isBroadRule(it)) }
    }

    @Test
    fun everyComponentDeclaresExportedAndOnlyTheLauncherIsExported() {
        val component = Regex("""<(activity|activity-alias|service|receiver|provider)\b([^>]*)>""")
        val exported = mutableListOf<String>()
        manifests.forEach { file ->
            component.findAll(file.readText()).forEach { match ->
                val attributes = match.groupValues[2]
                val name = Regex("""android:name="([^"]+)"""").find(attributes)?.groupValues?.get(1)
                assertTrue("$file: $name does not set android:exported", attributes.contains("android:exported="))
                if (!attributes.contains("""android:exported="false"""")) {
                    exported += "${file.relativeTo(repoRoot).path}:$name"
                }
            }
        }
        assertEquals(listOf("app/src/main/AndroidManifest.xml:.MainActivity"), exported)
    }

    @Test
    fun noManifestEnablesDebuggingCleartextOrANetworkConfig() {
        manifests.forEach { file ->
            val text = file.readText()
            assertFalse("$file sets android:debuggable", text.contains("android:debuggable"))
            assertFalse("$file sets android:testOnly", text.contains("android:testOnly"))
            assertFalse("$file sets usesCleartextTraffic", text.contains("android:usesCleartextTraffic"))
            assertFalse("$file sets a network security config", text.contains("android:networkSecurityConfig"))
        }
    }

    private companion object {
        val BROAD_OPTIONS = listOf(
            "-dontobfuscate",
            "-dontshrink",
            "-dontoptimize",
            "-ignorewarnings",
            // Pull in rules or a mapping from elsewhere, out of this check's sight.
            "-include",
            "-applymapping",
            "-basedirectory",
        )

        /** A keep on a whole package tree or on everything: `** { *; }`, `org.synchz.**`, `org.synchz.*`. */
        val BLANKET_KEEP = Regex(
            """^-keep\S*\s+(?:\S+\s+)*(?:class|interface|enum|@interface)\s+(?:\*{1,3}|[\w.$]+\.\*{1,2})\s*(?:\{|$)""",
        )

        val BLANKET_DONTWARN = Regex("""^-dontwarn\s+\*{1,2}\s*$""")

        fun isBroadRule(rule: String): Boolean =
            BROAD_OPTIONS.any { rule == it || rule.startsWith("$it ") } ||
                BLANKET_KEEP.containsMatchIn(rule) ||
                BLANKET_DONTWARN.containsMatchIn(rule)
    }
}
