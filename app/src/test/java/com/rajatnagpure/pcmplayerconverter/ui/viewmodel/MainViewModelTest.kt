package com.rajatnagpure.pcmplayerconverter.ui.viewmodel

import android.content.Intent
import android.net.Uri
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsEvents
import com.rajatnagpure.pcmplayerconverter.analytics.FakeAnalyticsTracker
import com.rajatnagpure.pcmplayerconverter.data.audio.PcmPlayer
import com.rajatnagpure.pcmplayerconverter.data.local.LocalFileDataSource
import com.rajatnagpure.pcmplayerconverter.data.repository.ThemeRepository
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileLook
import com.rajatnagpure.pcmplayerconverter.ui.navigation.AppTab
import com.rajatnagpure.pcmplayerconverter.ui.navigation.FileInbox
import com.rajatnagpure.pcmplayerconverter.ui.theme.NeuTheme
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Files from other apps have to reach the tab that can use them. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MainViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val files = mockk<LocalFileDataSource>()
    private val inbox = FileInbox()
    private val analytics = FakeAnalyticsTracker()
    // What a file manager really sends: an address that ends in a number
    private val uri = Uri.parse("content://media/external/file/1000012345")
    private lateinit var viewModel: MainViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        val themes = mockk<ThemeRepository> { every { currentTheme } returns MutableStateFlow(NeuTheme.CYBERPUNK) }
        viewModel = MainViewModel(PcmPlayer(), themes, files, inbox, analytics)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun open(name: String, kind: FileKind, action: String = Intent.ACTION_VIEW) {
        coEvery { files.look(uri, any()) } returns FileLook(name, 100, "application/octet-stream", kind)
        viewModel.openFromOutside(Intent(action), uri, isReturning = false)
        dispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `a pcm file opens in the Converter, although its address ends in a number`() = runTest(dispatcher) {
        open("take.pcm", FileKind.Raw)

        val file = inbox.next.value!!
        assertEquals(AppTab.CONVERTER, file.tab)
        assertEquals(uri, file.uri)
        assertEquals("take.pcm", file.look!!.name)
        val event = analytics.named(AnalyticsEvents.EXTERNAL_FILE_OPEN).single()
        assertEquals(mapOf("action" to "view", "mime_group" to "application", "target" to "converter"), event.params)
    }

    @Test
    fun `music, video and WAV open in the Generator`() = runTest(dispatcher) {
        open("song.mp3", FileKind.Encoded("an MP3 file"), Intent.ACTION_SEND)
        assertEquals(AppTab.GENERATOR, inbox.next.value!!.tab)
        assertEquals("send", analytics.named(AnalyticsEvents.EXTERNAL_FILE_OPEN).single().params[AnalyticsEvents.P_ACTION])

        open("voice.wav", FileKind.Wav(null))
        assertEquals(AppTab.GENERATOR, inbox.next.value!!.tab)
    }

    @Test
    fun `a file without sound goes to the Converter, which explains it`() = runTest(dispatcher) {
        open("photo.jpg", FileKind.NotSound("a picture"))
        assertEquals(AppTab.CONVERTER, inbox.next.value!!.tab)
    }

    @Test
    fun `turning the phone doesn't open the file again, opening it once more does`() = runTest(dispatcher) {
        coEvery { files.look(uri, any()) } returns FileLook("take.pcm", 100, null, FileKind.Raw)
        val request = Intent(Intent.ACTION_VIEW)
        viewModel.openFromOutside(request, uri, isReturning = false)
        dispatcher.scheduler.advanceUntilIdle()
        val first = inbox.next.value!!
        inbox.take(first)

        viewModel.openFromOutside(request, uri, isReturning = true)
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(inbox.next.value)
        coVerify(exactly = 1) { files.look(uri, any()) }

        viewModel.openFromOutside(Intent(Intent.ACTION_VIEW), uri, isReturning = false)
        dispatcher.scheduler.advanceUntilIdle()
        assertNotNull(inbox.next.value)
    }

    @Test
    fun `a file that is out of reach is an error, but not for someone who just comes back`() = runTest(dispatcher) {
        coEvery { files.look(uri, any()) } returns null
        viewModel.openFromOutside(Intent(Intent.ACTION_VIEW), uri, isReturning = true)
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(inbox.next.value)

        viewModel.openFromOutside(Intent(Intent.ACTION_VIEW).setDataAndType(uri, ""), uri, isReturning = false)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(AppTab.CONVERTER, inbox.next.value!!.tab)
        assertNull(inbox.next.value!!.look)
        assertEquals("unknown", analytics.named(AnalyticsEvents.EXTERNAL_FILE_OPEN).single().params[AnalyticsEvents.P_MIME_GROUP])
    }
}
