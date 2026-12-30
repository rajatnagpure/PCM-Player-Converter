package com.rajatnagpure.pcmplayerconverter

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.rajatnagpure.pcmplayerconverter.domain.file.SOUND_FILE_TYPES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** For which files other apps offer this one, in Share and in Open with. */
@RunWith(RobolectricTestRunner::class)
class MainActivityIntentTest {

    private fun isOfferedFor(intent: Intent): Boolean {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return context.packageManager.queryIntentActivities(intent.setPackage(context.packageName), 0).any { it.activityInfo.name.endsWith("MainActivity") }
    }

    private fun share(type: String) = Intent(Intent.ACTION_SEND).setType(type)
    private fun open(uri: String, type: String) = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), type)

    @Test
    fun `sound and files without a known type are offered`() {
        for (type in SOUND_FILE_TYPES.map { it.replace("*", "mp4") } + "*/*") {
            assertTrue("share $type", isOfferedFor(share(type)))
            assertTrue("open $type", isOfferedFor(open("content://com.example.files/1234", type)))
        }
    }

    @Test
    fun `files without sound are not`() {
        for (type in listOf(
            "application/vnd.android.package-archive", "application/zip", "application/pdf", "application/json",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "image/jpeg", "text/plain", "text/html"
        )) {
            assertFalse("share $type", isOfferedFor(share(type)))
            assertFalse("open $type", isOfferedFor(open("content://com.example.files/1234", type)))
        }
    }

    @Test
    fun `an address that ends in pcm is offered with any type`() {
        for (path in listOf("take.pcm", "folder/take.pcm", "com.example.app/files/take.1.pcm")) {
            assertEquals(path, true, isOfferedFor(open("content://com.example.files/$path", "text/plain")))
        }
        assertFalse(isOfferedFor(open("content://com.example.files/take.pcm.txt", "text/plain")))
    }
}
