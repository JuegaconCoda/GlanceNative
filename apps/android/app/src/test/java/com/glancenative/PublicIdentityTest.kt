package com.glancenative

import com.glancenative.durable.AndroidDurableStore
import com.glancenative.durable.OFFICIAL_APPLICATION_ID
import com.glancenative.durable.isOfficial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Identity of the GlanceNative Android app (Official) and the protocol constants it must keep. */
class PublicIdentityTest {
    private val root = File(checkNotNull(System.getProperty("ei.repoRoot")))
    private val app = root.resolve("apps/android/app")
    private val oldBrand = Regex("(?i)even[ _-]?intelligence")

    @Test fun `only com_glancenative is the Official application id`() {
        assertEquals("com.glancenative", OFFICIAL_APPLICATION_ID)
        assertTrue(isOfficial("com.glancenative"))
        for (other in listOf("com.glancenative.other", "com.glancenative.extra", "com.even.intelligence", " com.glancenative", ""))
            assertFalse("'$other' must not be classified as Official", isOfficial(other))
        val gradle = app.resolve("build.gradle.kts").readText()
        assertTrue(gradle.contains("""applicationId = "com.glancenative""""))
        assertTrue(gradle.contains("""namespace = "com.glancenative""""))
    }

    @Test fun `visible names and links`() {
        val strings = app.resolve("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains(""">GlanceNative</string>"""))
        assertEquals("https://docs.google.com/forms/d/e/1FAIpQLScm2mD9zT83xO_x-bN5mTavqEZsrNEkXUIpwGjGo9g6tmKu7A/viewform?usp=header",
            ExternalLinks.REPORT_PROBLEM)
        assertEquals("https://ko-fi.com/coda31641yt", ExternalLinks.SUPPORT_PROJECT)
    }

    @Test fun `persisted names and the EIO pairing domain separator are protocol constants`() {
        assertEquals("ei-durable-v1.bin", AndroidDurableStore.STATE_FILE)
        assertEquals("com.evenintelligence.durable.v1", AndroidDurableStore.KEY_ALIAS)
        val pair = app.resolve("src/main/java/com/glancenative/durable/DurablePair.kt").readText()
        assertTrue(pair.contains("update(\"com.even.intelligence\\n\".toByteArray(Charsets.US_ASCII))"))
    }

    @Test fun `no user-facing source or resource shows the former brand`() {
        val offenders = listOf("src/main", "src/release").flatMap { dir ->
            app.resolve(dir).walkTopDown().filter { it.isFile && it.extension in setOf("kt", "xml", "json") }.flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    val cleaned = line.replace("\"even_intelligence_ui\"", "").replace(Regex("""com\.even\.?intelligence[\w.\\-]*"""), "")
                    if (oldBrand.containsMatchIn(cleaned)) "${file.relativeTo(app)}:${index + 1}" else null
                }
            }
        }
        assertEquals(emptyList<String>(), offenders)
    }
}
