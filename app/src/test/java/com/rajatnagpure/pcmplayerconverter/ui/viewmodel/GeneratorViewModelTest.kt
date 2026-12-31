package com.rajatnagpure.pcmplayerconverter.ui.viewmodel

import android.app.Application
import android.net.Uri
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsEvents
import com.rajatnagpure.pcmplayerconverter.analytics.FakeAnalyticsTracker
import com.rajatnagpure.pcmplayerconverter.data.local.LocalFileDataSource
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileLook
import com.rajatnagpure.pcmplayerconverter.domain.usecase.ConvertAudioToPcmUseCase
import com.rajatnagpure.pcmplayerconverter.domain.usecase.RecordAudioUseCase
import com.rajatnagpure.pcmplayerconverter.service.ConversionEvents
import com.rajatnagpure.pcmplayerconverter.service.ConversionOrigin
import com.rajatnagpure.pcmplayerconverter.service.ConversionResult
import com.rajatnagpure.pcmplayerconverter.ui.navigation.AppTab
import com.rajatnagpure.pcmplayerconverter.ui.navigation.FileInbox
import com.rajatnagpure.pcmplayerconverter.ui.navigation.IncomingFile
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class GeneratorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val decoder = mockk<ConvertAudioToPcmUseCase>()
    private val files = mockk<LocalFileDataSource>()
    private val events = ConversionEvents()
    private val inbox = FileInbox()
    private val analytics = FakeAnalyticsTracker()
    private lateinit var viewModel: GeneratorViewModel

    private val state get() = viewModel.uiState.value
    private val mp3 = FileKind.Encoded("an MP3 file")

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        val recorder = mockk<RecordAudioUseCase>(relaxed = true) { every { amplitudeFlow } returns MutableStateFlow(0f) }
        viewModel = GeneratorViewModel(recorder, decoder, files, mockk<Application>(relaxed = true), events, inbox, analytics)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun fileOf(name: String, kind: FileKind, canDecode: Boolean = true): Uri {
        val uri = Uri.parse("content://media/external/file/${name.hashCode()}")
        coEvery { files.look(uri, any()) } returns FileLook(name, 10, "audio/mpeg", kind)
        coEvery { files.getFileFromUri(uri) } returns File(name)
        coEvery { decoder.canConvert(File(name)) } returns canDecode
        return uri
    }

    private fun pick(uri: Uri) {
        viewModel.onFileSelectedForConversion(uri)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `music is selected and can be converted`() = runTest {
        pick(fileOf("test.mp3", mp3))

        assertEquals(File("test.mp3"), state.selectedFileToConvert)
        assertNull(state.notice)
        assertEquals("generator", analytics.named(AnalyticsEvents.FILE_IMPORT).single().params[AnalyticsEvents.P_TARGET])

        val out = mockk<Uri>(relaxed = true)
        every { out.toString() } returns "content://out/file.pcm"
        viewModel.saveFileToUri(out)
        assertTrue(state.isConverting)
    }

    @Test
    fun `raw PCM is passed on to the Converter`() = runTest {
        val uri = fileOf("take.pcm", FileKind.Raw)
        pick(uri)

        val passedOn = inbox.next.value!!
        assertEquals(AppTab.CONVERTER, passedOn.tab)
        assertEquals(uri, passedOn.uri)
        assertEquals(AnalyticsEvents.SOURCE_OTHER_TAB, passedOn.source)
        assertNull(state.selectedFileToConvert)
        assertEquals("converter", analytics.named(AnalyticsEvents.FILE_MOVED).single().params[AnalyticsEvents.P_TARGET])
    }

    @Test
    fun `sound that the phone can't decode is explained before anyone picks a place to save it`() = runTest {
        pick(fileOf("song.wma", FileKind.Encoded("a WMA file"), canDecode = false))

        assertNull(state.selectedFileToConvert)
        assertEquals("song.wma is a WMA file, but Android can't read any sound in it.", state.notice!!.text)
        assertEquals(listOf(FileAction.CHOOSE_ANOTHER), state.notice!!.actions)
        assertEquals("a WMA file that Android can't read", analytics.named(AnalyticsEvents.FILE_REFUSED).single().params[AnalyticsEvents.P_ERROR_TYPE])
    }

    @Test
    fun `a file without sound is explained, and analytics learn what it was`() = runTest {
        pick(fileOf("photo.jpg", FileKind.NotSound("a picture")))
        assertEquals("photo.jpg is a picture. There's no sound in it.", state.notice!!.text)
        pick(fileOf("song.mp3", FileKind.Empty))
        assertEquals("song.mp3 is empty. There's nothing in it to play.", state.notice!!.text)

        assertEquals(listOf("a picture", "empty"), analytics.named(AnalyticsEvents.FILE_REFUSED).map { it.params[AnalyticsEvents.P_ERROR_TYPE] })
    }

    @Test
    fun `a file from the Converter is taken from the inbox and isn't counted twice`() = runTest {
        val file = IncomingFile(fileOf("song.mp3", mp3), AppTab.GENERATOR, AnalyticsEvents.SOURCE_OTHER_TAB, FileLook("song.mp3", 10, null, mp3))
        inbox.put(file)
        viewModel.onFileArrived(file)
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(inbox.next.value)
        assertEquals(File("song.mp3"), state.selectedFileToConvert)
        assertEquals(0, analytics.named(AnalyticsEvents.FILE_IMPORT).size)
    }

    @Test
    fun `a file that can't be opened is an error`() = runTest {
        val gone = Uri.parse("content://media/external/file/404")
        coEvery { files.look(gone, any()) } returns null
        pick(gone)

        assertEquals(FileNotice.CANT_OPEN, state.notice)
        assertEquals(1, analytics.named(AnalyticsEvents.FILE_IMPORT_FAILED).size)
    }

    @Test
    fun `converter results do not leak into generator and own results show completed`() = runTest {
        events.publish(ConversionResult(1L, ConversionOrigin.CONVERTER, true, "a.wav"))
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(state.statusMessage)

        events.publish(ConversionResult(2L, ConversionOrigin.GENERATOR, true, "b.pcm"))
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("Conversion completed — saved as b.pcm", state.statusMessage)
    }
}
