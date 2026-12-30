package com.rajatnagpure.pcmplayerconverter.analytics

import com.rajatnagpure.pcmplayerconverter.domain.model.ConversionException
import java.io.FileNotFoundException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsEventsTest {

    @Test
    fun `sizeBucket boundaries`() {
        assertEquals("unknown", AnalyticsEvents.sizeBucket(-1))
        assertEquals("<100KB", AnalyticsEvents.sizeBucket(0))
        assertEquals("<100KB", AnalyticsEvents.sizeBucket(100L * 1024 - 1))
        assertEquals("100KB-1MB", AnalyticsEvents.sizeBucket(100L * 1024))
        assertEquals("1-10MB", AnalyticsEvents.sizeBucket(1024L * 1024))
        assertEquals("10-50MB", AnalyticsEvents.sizeBucket(10L * 1024 * 1024))
        assertEquals("50-200MB", AnalyticsEvents.sizeBucket(50L * 1024 * 1024))
        assertEquals(">200MB", AnalyticsEvents.sizeBucket(200L * 1024 * 1024))
    }

    @Test
    fun `extensionOf never leaks file names`() {
        assertEquals("pcm", AnalyticsEvents.extensionOf("My Secret Recording.PCM"))
        assertEquals("none", AnalyticsEvents.extensionOf("noextension"))
        assertEquals("none", AnalyticsEvents.extensionOf("weird.name with spaces"))
        assertEquals("none", AnalyticsEvents.extensionOf(null))
    }

    @Test
    fun `event and param names respect GA4 limits`() {
        val names = AnalyticsEvents::class.java.declaredFields
            .filter { it.type == String::class.java && java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .map { it.isAccessible = true; it.get(null) as String }
        assertTrue(names.isNotEmpty())
        names.forEach { name ->
            assertTrue("$name too long", name.length <= 40)
        }
    }

    @Test
    fun `errorType names the real reason and never the message`() {
        assertEquals("IllegalStateException", AnalyticsEvents.errorType(IllegalStateException("x")))
        val unreadable = ConversionException(ConversionException.UNREADABLE_FILE, "Can't read secret.mp3", IOException("no extractor"))
        assertEquals("unreadable_file", AnalyticsEvents.errorType(unreadable))
        assertEquals("unreadable_file", AnalyticsEvents.errorType(Exception("wrapped", unreadable)))
        assertEquals("IOException", AnalyticsEvents.errorType(Exception("Decoding failed", IOException("/data/secret.mp3"))))
        assertEquals("Exception", AnalyticsEvents.errorType(Exception("nothing more is known")))
        assertEquals("unknown", AnalyticsEvents.errorType(null))
    }

    @Test
    fun `error reports never hold a file name`() {
        val gone = FileNotFoundException("/data/user/0/app/cache/my secret.pcm: open failed: ENOENT")
        for (error in listOf(gone, Exception("wrapped", gone), SecurityException("Permission Denial: content://media/my secret.pcm"))) {
            val reported = AnalyticsEvents.withoutPaths(error)
            assertFalse(generateSequence(reported) { it.cause }.any { "secret" in it.toString() })
            assertEquals(AnalyticsEvents.errorType(error), reported.message)
        }
        assertEquals("the place in the code stays", gone.stackTrace.toList(), AnalyticsEvents.withoutPaths(Exception("wrapped", gone)).stackTrace.toList())
        val harmless = IllegalStateException("format changed twice")
        assertSame(harmless, AnalyticsEvents.withoutPaths(harmless))
    }
}
