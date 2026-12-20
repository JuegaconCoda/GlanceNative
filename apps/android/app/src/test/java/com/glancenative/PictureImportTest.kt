// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** GN-001 (19D.0.2): decisions of the shared picture importer. Decoding needs a device and is tested there. */
class PictureImportTest {
    private val limits = PictureLimits()
    private val mega = 1024L * 1024
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun ascii(text: String) = text.map { it.code }.toIntArray()
    private fun plan(bytes: Long, width: Int, height: Int, animated: Boolean = false) = PictureImport.plan(bytes, width, height, animated, limits)

    @Test fun formatIsDetectedByContentNotByName() {
        assertEquals(PictureFormat.PNG, PictureImport.format(bytes(0x89, 'P'.code, 'N'.code, 'G'.code, 13, 10)))
        assertEquals(PictureFormat.JPEG, PictureImport.format(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals(PictureFormat.GIF, PictureImport.format(bytes(*ascii("GIF89a"))))
        assertEquals(PictureFormat.GIF, PictureImport.format(bytes(*ascii("GIF87a"))))
        assertEquals(PictureFormat.WEBP, PictureImport.format(bytes(*ascii("RIFF"), 0, 0, 0, 0, *ascii("WEBP"))))
        for (other in listOf(ascii("<svg"), ascii("%PDF-1.7"), ascii("RIFF\u0000\u0000\u0000\u0000WAVE"), intArrayOf()))
            assertNull(PictureImport.format(bytes(*other)))
    }

    @Test fun picturesWithinTheStoredLimitsAreKeptAsTheyAre() {
        assertEquals(PicturePlan.Keep, plan(1, 1, 1))
        assertEquals(PicturePlan.Keep, plan(4 * mega, 2048, 2048))
        assertEquals(PicturePlan.Keep, plan(4 * mega, 2048, 2048, animated = true))
    }

    @Test fun largeStillPicturesAreReducedInsteadOfRejected() {
        // GN-001: the first three are the files that 0.2.4 rejected on the emulator.
        assertEquals(PicturePlan.Reduce, plan(28_923, 2400, 1600))
        assertEquals(PicturePlan.Reduce, plan(6_299_253, 1254, 1254))
        assertEquals(PicturePlan.Reduce, plan(20_945_711, 4000, 3000))
        assertEquals(PicturePlan.Reduce, plan(32 * mega, 2049, 1))
    }

    @Test fun hardLimitsAndInvalidSizesAreRejectedWithTheirOwnReason() {
        assertEquals(PicturePlan.Reject(PictureError.TOO_MANY_BYTES), plan(32 * mega + 1, 10, 10))
        assertEquals(PicturePlan.Reject(PictureError.TOO_MANY_PIXELS), plan(1000, 20_000, 20_000))
        assertEquals("no integer overflow", PicturePlan.Reject(PictureError.TOO_MANY_PIXELS), plan(1000, Int.MAX_VALUE, Int.MAX_VALUE))
        assertEquals(PicturePlan.Reject(PictureError.DAMAGED), plan(1000, -1, -1))
        assertEquals(PicturePlan.Reject(PictureError.DAMAGED), plan(1000, 10, 0))
        assertEquals(PicturePlan.Reject(PictureError.ANIMATION), plan(1000, 2049, 10, animated = true))
        assertEquals(PicturePlan.Reject(PictureError.ANIMATION), plan(4 * mega + 1, 10, 10, animated = true))
    }

    @Test fun limitsCanChangeWithoutTouchingThePipeline() {
        val strict = PictureLimits(sourceBytes = 100, sourcePixels = 100, storedBytes = 50, storedSide = 5)
        assertEquals(PicturePlan.Keep, PictureImport.plan(50, 5, 5, false, strict))
        assertEquals(PicturePlan.Reduce, PictureImport.plan(51, 5, 5, false, strict))
        assertEquals(PicturePlan.Reject(PictureError.TOO_MANY_PIXELS), PictureImport.plan(50, 11, 10, false, strict))
    }

    @Test fun reductionKeepsTheAspectAndNeverReachesZeroOrEnlarges() {
        assertEquals(1280 to 960, PictureImport.fit(4000, 3000, 1280))
        assertEquals(960 to 1280, PictureImport.fit(3000, 4000, 1280))
        assertEquals(64 to 32, PictureImport.fit(64, 32, 1280))
        assertEquals(1280 to 1, PictureImport.fit(30_000, 2, 1280))
    }

    @Test fun animationsAreRecognised() {
        fun webp(kind: String, flags: Int) = bytes(*ascii("RIFF"), 0, 0, 0, 0, *ascii("WEBP"), *ascii(kind), 10, 0, 0, 0, flags, 0, 0, 0)
        assertTrue(PictureImport.animated(PictureFormat.GIF, ByteArray(0)))
        assertTrue(PictureImport.animated(PictureFormat.WEBP, webp("VP8X", 0x12)))
        assertFalse(PictureImport.animated(PictureFormat.WEBP, webp("VP8X", 0x10)))
        assertFalse(PictureImport.animated(PictureFormat.WEBP, webp("VP8L", 0x02)))
        assertFalse(PictureImport.animated(PictureFormat.WEBP, ByteArray(3)))
        assertFalse(PictureImport.animated(PictureFormat.PNG, ByteArray(32)))
    }

    @Test fun copyIsBoundedAndStopsWhenCancelled() {
        val data = ByteArray(200_000) { it.toByte() }
        val whole = ByteArrayOutputStream()
        assertTrue(PictureImport.copy(ByteArrayInputStream(data), whole, data.size))
        assertTrue(whole.toByteArray().contentEquals(data))
        val bounded = ByteArrayOutputStream()
        assertFalse(PictureImport.copy(ByteArrayInputStream(data), bounded, data.size - 1))
        assertTrue(bounded.size() < data.size)
        var calls = 0
        val endless = object : InputStream() { override fun read() = 0; override fun read(b: ByteArray) = b.size }
        assertFalse(PictureImport.copy(endless, ByteArrayOutputStream(), Int.MAX_VALUE) { ++calls > 3 })
        assertEquals(4, calls)
    }

    @Test fun cutFilesLackTheirEnding() {
        fun ending(format: PictureFormat, data: ByteArray) = File.createTempFile("ending", null).let { file ->
            try { file.writeBytes(data); PictureImport.hasEnding(format, file) } finally { file.delete() }
        }
        val start = bytes(0x89, *ascii("PNG"), 13, 10, 26, 10)
        // The content of a chunk may contain the name of the last one: only real chunks count.
        val data = bytes(0, 0, 0, 4, *ascii("IDAT"), *ascii("IEND"), 1, 2, 3, 4)
        val end = bytes(0, 0, 0, 0, *ascii("IEND"), 1, 2, 3, 4)
        assertTrue(ending(PictureFormat.PNG, start + data + end))
        assertTrue("trailing bytes are accepted", ending(PictureFormat.PNG, start + data + end + ByteArray(5000)))
        assertFalse(ending(PictureFormat.PNG, start + data))
        assertFalse(ending(PictureFormat.PNG, (start + data + end).let { it.copyOf(it.size - 1) }))
        assertFalse(ending(PictureFormat.PNG, start + bytes(0xFF, 0xFF, 0xFF, 0xFF) + ByteArray(30)))
        assertFalse(ending(PictureFormat.PNG, start))
        val webp = bytes(*ascii("RIFF"), 4, 0, 0, 0, *ascii("WEBP"))
        assertTrue(ending(PictureFormat.WEBP, webp))
        assertTrue(ending(PictureFormat.WEBP, webp + ByteArray(5)))
        assertFalse(ending(PictureFormat.WEBP, bytes(*ascii("RIFF"), 5, 0, 0, 0, *ascii("WEBP"))))
        assertFalse(ending(PictureFormat.WEBP, ByteArray(4)))
    }

    @Test fun readAndWriteFailuresAreToldApart() {
        val broken = object : InputStream() { override fun read(): Int = throw IOException("read") }
        assertEquals("read", runCatching { PictureImport.copy(broken, ByteArrayOutputStream(), 10) }.exceptionOrNull()?.message)
        val full = object : OutputStream() { override fun write(b: Int): Unit = throw IOException("full") }
        assertTrue(runCatching { PictureImport.copy(ByteArrayInputStream(ByteArray(5)), full, 10) }.exceptionOrNull() is PictureImport.StorageFailure)
    }

    @Test fun everyErrorHasItsOwnTextAndTheNumbersMatchTheLimits() {
        // 19E.2: the texts are resources; both languages must state the real limits.
        for (text in listOf(TestStrings::es, TestStrings::en)) {
            val all = PictureError.entries.map { text(it.text, emptyArray()) }
            assertEquals(PictureError.entries.size, all.toSet().size)
            assertTrue(all.all { it.length > 30 && it.endsWith(".") })
            assertTrue("${limits.sourceBytes / mega} MB" in text(PictureError.TOO_MANY_BYTES.text, emptyArray()))
            assertTrue("${limits.sourcePixels / 1_000_000} meg" in text(PictureError.TOO_MANY_PIXELS.text, emptyArray()))
            assertTrue("${limits.storedBytes / mega} MB" in text(PictureError.ANIMATION.text, emptyArray()))
            assertTrue("${limits.storedSide} × ${limits.storedSide}" in text(PictureError.ANIMATION.text, emptyArray()))
        }
    }

    /** Case M: the pictures belong to the phone. Only their own files and the two screens know them; the channel does not. */
    @Test fun picturesNeverReachTheChannelToTheGlasses() {
        val main = File(System.getProperty("ei.repoRoot"), "apps/android/app/src/main/java/com/glancenative")
        val users = main.walk().filter { it.extension == "kt" && Regex("GlassesPicture|GlassesSlot|PictureImport|glasses-pictures").containsMatchIn(it.readText()) }
            .map { it.relativeTo(main).invariantSeparatorsPath }.toSet()
        assertEquals(setOf("GlassesPicture.kt", "GlassesPictures.kt", "PictureImport.kt", "SettingsScreens.kt", "durable/HabitualOverview.kt"), users)
        val own = listOf("GlassesPicture.kt", "GlassesPictures.kt", "PictureImport.kt").joinToString { File(main, it).readText() }
        assertFalse(Regex("Socket|DurableServer|DurableRuntime|sendBroadcast|startActivity").containsMatchIn(own))
    }
}
