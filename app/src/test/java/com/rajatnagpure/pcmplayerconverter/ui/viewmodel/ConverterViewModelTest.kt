package com.rajatnagpure.pcmplayerconverter.ui.viewmodel

import android.app.Application
import android.net.Uri
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsEvents
import com.rajatnagpure.pcmplayerconverter.analytics.FakeAnalyticsTracker
import com.rajatnagpure.pcmplayerconverter.data.local.LocalFileDataSource
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileLook
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.AudioOutputFormat
import com.rajatnagpure.pcmplayerconverter.domain.model.PcmEncoding
import com.rajatnagpure.pcmplayerconverter.domain.model.WavHeader
import com.rajatnagpure.pcmplayerconverter.domain.usecase.PlayAudioUseCase
import com.rajatnagpure.pcmplayerconverter.service.ConversionEvents
import com.rajatnagpure.pcmplayerconverter.service.ConversionOrigin
import com.rajatnagpure.pcmplayerconverter.service.ConversionResult
import com.rajatnagpure.pcmplayerconverter.ui.navigation.AppTab
import com.rajatnagpure.pcmplayerconverter.ui.navigation.FileInbox
import com.rajatnagpure.pcmplayerconverter.ui.navigation.IncomingFile
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ConverterViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val player = mockk<PlayAudioUseCase>(relaxed = true)
    private val files = mockk<LocalFileDataSource>()
    private val conversionEvents = ConversionEvents()
    private val inbox = FileInbox()
    private val analytics = FakeAnalyticsTracker()
    private lateinit var viewModel: ConverterViewModel

    private val state get() = viewModel.uiState.value

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        viewModel = ConverterViewModel(
            player, files, mockk<Application>(relaxed = true), conversionEvents, inbox, analytics
        )
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** A file of this kind, as the picker or another app hands it over. */
    private fun fileOf(name: String, kind: FileKind = FileKind.Raw): Uri {
        val uri = Uri.parse("content://media/external/file/${name.hashCode()}")
        coEvery { files.look(uri, any()) } returns FileLook(name, 2_000_000, "application/octet-stream", kind)
        coEvery { files.getFileFromUri(uri) } returns File(name)
        return uri
    }

    private fun pick(uri: Uri) {
        viewModel.onFileSelected(uri)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private fun wav(channels: Int, sampleRate: Int, bits: Int) =
        FileKind.Wav(WavHeader(format = 1, channels, sampleRate, bitsPerSample = bits, dataOffset = 44, dataSize = 100))

    @Test
    fun `a raw file is selected without comment`() = runTest {
        pick(fileOf("test.pcm"))

        assertEquals(File("test.pcm"), state.selectedFile)
        assertNull(state.notice)
        assertFalse(state.isOpening)
    }

    @Test
    fun `an MP3 isn't played as noise, but offered to be decoded`() = runTest {
        val mp3 = fileOf("song.mp3", FileKind.Encoded("an MP3 file"))
        pick(mp3)

        assertNull(state.selectedFile)
        assertEquals("song.mp3 is an MP3 file, not raw PCM. Here it would only play as noise.", state.notice!!.text)
        assertEquals(listOf(FileAction.DECODE, FileAction.USE_ANYWAY), state.notice!!.actions)
        coVerify(exactly = 0) { files.getFileFromUri(any()) }

        viewModel.onFileAction(FileAction.DECODE)
        val passedOn = inbox.next.value!!
        assertEquals(AppTab.GENERATOR, passedOn.tab)
        assertEquals(mp3, passedOn.uri)
        assertNull(state.notice)
        assertEquals("generator", analytics.named(AnalyticsEvents.FILE_MOVED).single().params[AnalyticsEvents.P_TARGET])
    }

    @Test
    fun `a file without sound is explained, can be used anyway, and counts once`() = runTest {
        pick(fileOf("take.pcm"))
        pick(fileOf("photo.jpg", FileKind.NotSound("a picture")))

        assertEquals("photo.jpg is a picture. There's no sound in it.", state.notice!!.text)
        assertEquals("what was selected before stays", File("take.pcm"), state.selectedFile)
        assertEquals("jpg", analytics.named(AnalyticsEvents.FILE_REFUSED).single().params[AnalyticsEvents.P_FILE_EXT])

        viewModel.onFileAction(FileAction.USE_ANYWAY)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(File("photo.jpg"), state.selectedFile)
        assertNull(state.notice)
        assertEquals(1, analytics.named(AnalyticsEvents.FILE_USED_ANYWAY).size)
        assertEquals(listOf("pcm", "jpg"), analytics.named(AnalyticsEvents.FILE_IMPORT).map { it.params[AnalyticsEvents.P_FILE_EXT] })
    }

    @Test
    fun `analytics learn why a file was refused`() = runTest {
        pick(fileOf("photo.pcm", FileKind.NotSound("a picture")))
        pick(fileOf("song.pcm", FileKind.Encoded("an MP3 file")))
        pick(fileOf("take.pcm", FileKind.Empty))
        pick(fileOf("master.pcm", wav(channels = 2, sampleRate = 48000, bits = 24)))

        assertEquals(
            listOf("a picture", "an MP3 file", "empty", "a 24-bit WAV file with 2 channels"),
            analytics.named(AnalyticsEvents.FILE_REFUSED).map { it.params[AnalyticsEvents.P_ERROR_TYPE] }
        )
    }

    @Test
    fun `an empty file can't be used anyway`() = runTest {
        pick(fileOf("take.pcm", FileKind.Empty))

        assertEquals("take.pcm is empty. There's nothing in it to play.", state.notice!!.text)
        assertEquals(emptyList<FileAction>(), state.notice!!.actions)
        assertNull(state.selectedFile)
    }

    @Test
    fun `a WAV brings its own settings`() = runTest {
        viewModel.updateConfig(AudioConfig(outputFormat = AudioOutputFormat.FLAC))
        pick(fileOf("voice.wav", wav(channels = 1, sampleRate = 16000, bits = 16)))

        assertEquals(File("voice.wav"), state.selectedFile)
        assertEquals(AudioConfig(16000, 1, PcmEncoding.BIT_16, AudioOutputFormat.FLAC), state.audioConfig)
        assertEquals("Settings filled in from the file: 16000 Hz, mono, 16-bit PCM.", state.notice!!.text)
    }

    @Test
    fun `a WAV that the app can't play says so, without promising that decoding helps`() = runTest {
        pick(fileOf("master.wav", wav(channels = 2, sampleRate = 48000, bits = 24)))

        assertNull(state.selectedFile)
        assertEquals("master.wav is a 24-bit WAV file with 2 channels. This app can't play that kind.", state.notice!!.text)
        assertEquals(listOf(FileAction.USE_ANYWAY), state.notice!!.actions)
    }

    @Test
    fun `a compressed WAV is offered to be decoded`() = runTest {
        pick(fileOf("call.wav", FileKind.Wav(WavHeader(format = 7, channels = 1, sampleRate = 8000, bitsPerSample = 8, dataOffset = 58, dataSize = 100))))

        assertEquals("call.wav is a compressed WAV file, not raw PCM. Here it would only play as noise.", state.notice!!.text)
        assertEquals(listOf(FileAction.DECODE, FileAction.USE_ANYWAY), state.notice!!.actions)
    }

    @Test
    fun `someone who finds nothing in the picker can see every file, and keeps what was selected`() = runTest {
        pick(fileOf("take.pcm"))
        viewModel.onNothingPicked()

        assertEquals(listOf(FileAction.SHOW_ALL), state.notice!!.actions)
        assertFalse(state.notice!!.isProblem)
        assertEquals(File("take.pcm"), state.selectedFile)
    }

    @Test
    fun `a file from another app is taken from the inbox and counted as such`() = runTest {
        val file = IncomingFile(fileOf("take.pcm"), AppTab.CONVERTER, AnalyticsEvents.SOURCE_EXTERNAL, FileLook("take.pcm", 10, null, FileKind.Raw))
        inbox.put(file)
        viewModel.onFileArrived(file)
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(inbox.next.value)
        assertEquals(File("take.pcm"), state.selectedFile)
        val import = analytics.named(AnalyticsEvents.FILE_IMPORT).single().params
        assertEquals("external_intent", import[AnalyticsEvents.P_SOURCE])
        assertEquals("converter", import[AnalyticsEvents.P_TARGET])
        assertEquals("pcm", import[AnalyticsEvents.P_FILE_EXT])
        coVerify(exactly = 0) { files.look(any(), any()) }
    }

    @Test
    fun `a file that the Generator passes on isn't counted twice`() = runTest {
        viewModel.onFileArrived(IncomingFile(fileOf("take.pcm"), AppTab.CONVERTER, AnalyticsEvents.SOURCE_OTHER_TAB, FileLook("take.pcm", 10, null, FileKind.Raw)))
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(FileNotice.RAW_ALREADY, state.notice)
        assertEquals(0, analytics.named(AnalyticsEvents.FILE_IMPORT).size)
    }

    @Test
    fun `a file that can't be opened is an error, before and during the copy`() = runTest {
        val gone = Uri.parse("content://media/external/file/404")
        coEvery { files.look(gone, any()) } returns null
        pick(gone)
        assertEquals(FileNotice.CANT_OPEN, state.notice)

        val cutOff = fileOf("cut.pcm")
        coEvery { files.getFileFromUri(cutOff) } returns null
        pick(cutOff)
        assertEquals(FileNotice.CANT_OPEN, state.notice)
        assertNull(state.selectedFile)
        assertFalse(state.isOpening)
        assertEquals(2, analytics.named(AnalyticsEvents.FILE_IMPORT_FAILED).size)
        assertEquals(0, analytics.named(AnalyticsEvents.FILE_IMPORT).size)
    }

    @Test
    fun `the sample is ready to play and isn't counted as someone's own file`() = runTest {
        viewModel.updateConfig(AudioConfig(sampleRate = 8000, channels = 1, encoding = PcmEncoding.BIT_8))
        coEvery { files.sampleFile() } returns File("sample.pcm")
        viewModel.openSample()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(File("sample.pcm"), state.selectedFile)
        assertEquals(AudioConfig(44100, 2, PcmEncoding.BIT_16), state.audioConfig)
        assertEquals(1, analytics.named(AnalyticsEvents.SAMPLE_OPENED).size)
        assertEquals(0, analytics.named(AnalyticsEvents.FILE_IMPORT).size)

        viewModel.togglePlay()
        testDispatcher.scheduler.advanceUntilIdle()
        val played = analytics.named(AnalyticsEvents.PLAYBACK_START).single().params
        assertEquals("sample", played[AnalyticsEvents.P_SOURCE])
        assertEquals("text, or the reports can't show it", "44100", played[AnalyticsEvents.P_SAMPLE_RATE])
    }

    @Test
    fun `a file that Android has cleared away is asked for again`() = runTest {
        pick(fileOf("take.pcm"))
        coEvery { player.play(any(), any()) } throws FileNotFoundException("/data/user/0/cache/take.pcm: open failed: ENOENT")
        viewModel.togglePlay()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("The file is no longer there. Please select it again", state.errorMessage)
        assertFalse(state.isPlaying)
    }

    @Test
    fun `a full phone doesn't crash the sample`() = runTest {
        coEvery { files.sampleFile() } throws IOException("No space left on device")
        viewModel.openSample()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(FileNotice.NO_ROOM_FOR_SAMPLE, state.notice)
        assertFalse(state.isOpening)
    }

    @Test
    fun `a newer file wins over one that is still being copied`() = runTest {
        val slow = fileOf("slow.pcm")
        val quick = fileOf("quick.pcm")
        coEvery { files.getFileFromUri(slow) } coAnswers { delay(5_000); File("slow.pcm") }

        viewModel.onFileSelected(slow)
        testDispatcher.scheduler.advanceTimeBy(100)
        assertTrue(state.isOpening)
        viewModel.onFileSelected(quick)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(File("quick.pcm"), state.selectedFile)
        assertFalse(state.isOpening)
    }

    @Test
    fun `analytics never learn the file name`() = runTest {
        pick(fileOf("private name.pcm"))
        pick(fileOf("private photo.jpg", FileKind.NotSound("a picture")))
        pick(fileOf("private song.mp3", FileKind.Encoded("an MP3 file")))
        pick(fileOf("private take.pcm", FileKind.Empty))
        pick(fileOf("private master.wav", wav(channels = 2, sampleRate = 48000, bits = 24)))

        assertTrue(analytics.events.none { event -> event.params.values.any { it.toString().contains("private") } })
        assertEquals("1-10MB", analytics.named(AnalyticsEvents.FILE_IMPORT).first().params[AnalyticsEvents.P_SIZE_BUCKET])
    }

    @Test
    fun `saveFileToUri triggers conversion service and sets isConverting`() = runTest {
        pick(fileOf("test.pcm"))
        val outputUri = mockk<Uri>(relaxed = true)
        every { outputUri.toString() } returns "content://out/result.wav"
        viewModel.saveFileToUri(outputUri)

        assertTrue(state.isConverting)
    }

    @Test
    fun `successful conversion shows conversion completed`() = runTest {
        conversionEvents.publish(ConversionResult(42L, ConversionOrigin.CONVERTER, success = true, outputName = "song.wav"))
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Conversion completed — saved as song.wav", state.conversionMessage)
        assertEquals("Conversion completed — saved as song.wav", state.toastMessage)
        assertEquals(true, state.conversionSucceeded)
        assertFalse(state.isConverting)
    }

    @Test
    fun `generator results are ignored by the converter`() = runTest {
        conversionEvents.publish(ConversionResult(1L, ConversionOrigin.GENERATOR, success = true, outputName = "x.pcm"))
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(state.conversionMessage)
    }

    @Test
    fun `failed conversion shows failure reason`() = runTest {
        conversionEvents.publish(ConversionResult(7L, ConversionOrigin.CONVERTER, success = false, errorMessage = "Disk full"))
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Conversion failed: Disk full", state.conversionMessage)
        assertEquals(false, state.conversionSucceeded)
    }

    @Test
    fun `cancelling the save picker is logged`() = runTest {
        viewModel.cancelSave()
        assertEquals(1, analytics.named(AnalyticsEvents.CONVERSION_CANCELLED).size)
    }
}
