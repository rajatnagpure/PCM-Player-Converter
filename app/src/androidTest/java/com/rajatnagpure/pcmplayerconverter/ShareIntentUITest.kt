package com.rajatnagpure.pcmplayerconverter

import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Files from other apps open on the tab that can use them, although their address ends in a number.
 * Each test sends its own intent and leaves it to Android to find the app, so the intent filters are tested too.
 */
@RunWith(AndroidJUnit4::class)
class ShareIntentUITest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    private fun intent(action: String, name: String, type: String, start: String = "", size: Int = 20_000): Intent {
        val uri = NumberedFilesProvider.uri(name, type, start, size)
        return Intent(action).setPackage(app.packageName).apply {
            if (action == Intent.ACTION_SEND) setType(type).putExtra(Intent.EXTRA_STREAM, uri) else setDataAndType(uri, type)
        }
    }

    private fun open(name: String, type: String, start: String = "") = intent(Intent.ACTION_VIEW, name, type, start)
    private fun share(name: String, type: String, start: String = "") = intent(Intent.ACTION_SEND, name, type, start)

    private fun waitFor(text: String) = composeTestRule.waitUntil(5_000) {
        composeTestRule.onAllNodesWithText(text, substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun assertNothingSays(text: String) =
        composeTestRule.onAllNodesWithText(text, substring = true, ignoreCase = true).fetchSemanticsNodes().let { assert(it.isEmpty()) }

    @Test
    fun pcm_opensInTheConverter_readyToPlay() {
        for (intent in listOf(open("take 1.pcm", "application/octet-stream"), share("take 1.pcm", "application/octet-stream"))) {
            ActivityScenario.launch<MainActivity>(intent).use {
                waitFor("take 1.pcm")
                composeTestRule.onNodeWithText("Input File", ignoreCase = true).assertExists()
                composeTestRule.onNodeWithText("Play Input", ignoreCase = true).assertIsEnabled()
            }
        }
    }

    /** My Files, Samsung's file manager, gives a .pcm an empty type and the number it has in the phone's media index. */
    @Test
    fun pcm_fromSamsungsFileManager_opensInTheConverter() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val name = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "take 4.pcm") }
        val saved = checkNotNull(app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, name))
        try {
            app.contentResolver.openOutputStream(saved)!!.use { it.write(ByteArray(20_000)) }
            val address = Uri.parse("content://media/external/file/${ContentUris.parseId(saved)}")
            ActivityScenario.launch<MainActivity>(Intent(Intent.ACTION_VIEW).setDataAndType(address, "").setPackage(app.packageName)).use {
                waitFor("take 4.pcm")
                composeTestRule.onNodeWithText("Input File", ignoreCase = true).assertExists()
                composeTestRule.onNodeWithText("Play Input", ignoreCase = true).assertIsEnabled()
            }
        } finally {
            app.contentResolver.delete(saved, null, null)
        }
    }

    @Test
    fun wav_opensInTheGenerator_readyToConvert() {
        val fmt = "fmt \u0010\u0000\u0000\u0000\u0001\u0000\u0001\u0000\u0080\u003E\u0000\u0000\u0000\u007D\u0000\u0000\u0002\u0000\u0010\u0000"
        val header = "RIFF\u0000\u0000\u0000\u0000WAVE" + fmt + "data\u0000\u0000\u0000\u0000"
        ActivityScenario.launch<MainActivity>(share("voice.wav", "audio/x-wav", header)).use {
            waitFor("Selected: voice.wav")
            composeTestRule.onNodeWithText("Convert to PCM", ignoreCase = true).assertExists()
        }
    }

    @Test
    fun picture_isExplained() {
        ActivityScenario.launch<MainActivity>(open("photo.jpg", "application/octet-stream", "\u00FF\u00D8\u00FF\u00E0\u0000\u0010JFIF")).use {
            waitFor("photo.jpg is a picture. There's no sound in it.")
        }
    }

    @Test
    fun musicThatIsBroken_isExplained() {
        ActivityScenario.launch<MainActivity>(open("song.mp3", "audio/mpeg", "ID3")).use {
            waitFor("song.mp3 is an MP3 file, but Android can't read any sound in it.")
        }
    }

    @Test
    fun pcm_thatArrivesWhileTheGeneratorIsOpen_switchesToTheConverter_andTabsDontDragItAlong() {
        val start = Intent(app, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(start).use { scenario ->
            composeTestRule.onNode(hasText("Generator", ignoreCase = true) and hasClickAction()).performClick()
            waitFor("Select Audio")

            app.startActivity(open("take 2.pcm", "application/octet-stream").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitFor("take 2.pcm")
            composeTestRule.onNodeWithText("Input File", ignoreCase = true).assertExists()

            composeTestRule.onNode(hasText("Generator", ignoreCase = true) and hasClickAction()).performClick()
            waitFor("Ready to record or convert")
            assertNothingSays("take 2.pcm")

            // ActivityScenario knows the activity by its intent, which the file has replaced
            scenario.onActivity { it.intent = start }
        }
    }

    @Test
    fun files_thatArriveWhileHelpIsOpen_closeHelp() {
        for ((intent, expected) in listOf(
            open("take 3.pcm", "application/octet-stream") to "Input File",
            open("photo.jpg", "application/octet-stream", "\u00FF\u00D8\u00FF\u00E0\u0000\u0010JFIF") to "photo.jpg is a picture",
            open("song.mp3", "audio/mpeg", "ID3") to "Select Audio"
        )) {
            val start = Intent(app, MainActivity::class.java)
            ActivityScenario.launch<MainActivity>(start).use { scenario ->
                composeTestRule.onNodeWithContentDescription("Help", substring = true).performClick()
                waitFor("PCM Knowledge Base")

                app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                waitFor(expected)

                // Help mustn't come back in place of a tab
                for ((tab, shows) in listOf("Generator" to "Select Audio", "Converter" to "Input File")) {
                    composeTestRule.onNode(hasText(tab, ignoreCase = true) and hasClickAction()).performClick()
                    waitFor(shows)
                }
                scenario.onActivity { it.intent = start }
            }
        }
    }

    @Test
    fun sample_isReadyToPlay() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeTestRule.onNodeWithText("Try it with a sample", ignoreCase = true).performClick()
            waitFor("sample.pcm")
            composeTestRule.onNodeWithText("Play Input", ignoreCase = true).assertIsEnabled()
            composeTestRule.onNodeWithText("Convert & Save", ignoreCase = true).assertIsEnabled()
        }
    }
}
