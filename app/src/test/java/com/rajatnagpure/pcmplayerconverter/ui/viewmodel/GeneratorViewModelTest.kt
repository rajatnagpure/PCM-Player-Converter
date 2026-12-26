package com.rajatnagpure.pcmplayerconverter.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.rajatnagpure.pcmplayerconverter.analytics.FakeAnalyticsTracker
import com.rajatnagpure.pcmplayerconverter.data.local.LocalFileDataSource
import com.rajatnagpure.pcmplayerconverter.domain.usecase.RecordAudioUseCase
import com.rajatnagpure.pcmplayerconverter.service.ConversionEvents
import com.rajatnagpure.pcmplayerconverter.service.ConversionOrigin
import com.rajatnagpure.pcmplayerconverter.service.ConversionResult
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@ExperimentalCoroutinesApi
@RunWith(RobolectricTestRunner::class)
class GeneratorViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var testDispatcher: TestDispatcher

    @Before
    fun setup() {
        testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `savedStateHandle uri triggers onFileSelectedForConversion`() = runTest {
        val recordUseCase = mockk<RecordAudioUseCase>(relaxed = true)
        every { recordUseCase.amplitudeFlow } returns MutableStateFlow(0f)
        val localData = mockk<LocalFileDataSource>(relaxed = true)
        val fakeFile = tempFolder.newFile("test.wav")
        coEvery { localData.getFileFromUri(any()) } returns fakeFile

        val savedStateHandle = SavedStateHandle(mapOf("uri" to "content://com.example/test.wav"))
        val vm = GeneratorViewModel(
            recordUseCase, localData, savedStateHandle,
            mockk<Application>(relaxed = true), ConversionEvents(), FakeAnalyticsTracker()
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(fakeFile, vm.uiState.value.selectedFileToConvert)
    }

    @Test
    fun `saveFile starts background conversion and sets isConverting`() = runTest {
        val recordUseCase = mockk<RecordAudioUseCase>(relaxed = true)
        every { recordUseCase.amplitudeFlow } returns MutableStateFlow(0f)
        val localData = mockk<LocalFileDataSource>(relaxed = true)
        val fakeFile = tempFolder.newFile("test.mp3")
        coEvery { localData.getFileFromUri(any()) } returns fakeFile

        val savedStateHandle = SavedStateHandle(mapOf("uri" to "content://com.example/test.mp3"))
        val vm = GeneratorViewModel(
            recordUseCase, localData, savedStateHandle,
            mockk<Application>(relaxed = true), ConversionEvents(), FakeAnalyticsTracker()
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertNotNull(vm.uiState.value.selectedFileToConvert)

        val mockUri = mockk<Uri>(relaxed = true)
        every { mockUri.toString() } returns "content://out/file.pcm"
        vm.saveFileToUri(mockUri)

        assertTrue(vm.uiState.value.isConverting)
    }

    @Test
    fun `converter results do not leak into generator and own results show completed`() = runTest {
        val recordUseCase = mockk<RecordAudioUseCase>(relaxed = true)
        every { recordUseCase.amplitudeFlow } returns MutableStateFlow(0f)
        val events = ConversionEvents()
        val vm = GeneratorViewModel(
            recordUseCase, mockk(relaxed = true), SavedStateHandle(),
            mockk<Application>(relaxed = true), events, FakeAnalyticsTracker()
        )
        testDispatcher.scheduler.advanceUntilIdle()

        events.publish(ConversionResult(1L, ConversionOrigin.CONVERTER, true, "a.wav"))
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.uiState.value.statusMessage)

        events.publish(ConversionResult(2L, ConversionOrigin.GENERATOR, true, "b.pcm"))
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("Conversion completed — saved as b.pcm", vm.uiState.value.statusMessage)
    }
}
