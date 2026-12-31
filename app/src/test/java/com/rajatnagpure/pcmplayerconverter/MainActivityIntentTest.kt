package com.rajatnagpure.pcmplayerconverter

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.rajatnagpure.pcmplayerconverter.domain.file.SOUND_FILE_TYPES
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

    private val withoutSound = listOf(
        "application/vnd.android.package-archive", "application/zip", "application/pdf", "application/json",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "image/jpeg", "text/plain", "text/html"
    )

    @Test
    fun `Share offers it for sound and for files without a known type, and for nothing else`() {
        for (type in SOUND_FILE_TYPES.map { it.replace("*", "mp4") } + "*/*") assertTrue(type, isOfferedFor(share(type)))
        for (type in withoutSound) assertFalse(type, isOfferedFor(share(type)))
    }

    /** The addresses with an empty type are from the logs of Samsung phones. 8.2 wasn't offered for them. */
    @Test
    fun `Open with offers it for every file, because Samsung's file manager doesn't say what a pcm is`() {
        for (address in listOf(
            "content://media/external/file/11269", "content://0@media/external/file/11269",
            "content://com.sec.android.app.myfiles.FileProvider/device_storage/Download/take.raw"
        )) {
            assertTrue(address, isOfferedFor(open(address, "")))
        }
        for (type in SOUND_FILE_TYPES.map { it.replace("*", "mp4") } + "*/*" + withoutSound) {
            assertTrue(type, isOfferedFor(open("content://com.example.files/1234", type)))
        }
    }
}
