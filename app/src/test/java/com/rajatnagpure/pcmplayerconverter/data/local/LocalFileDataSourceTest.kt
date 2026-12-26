package com.rajatnagpure.pcmplayerconverter.data.local

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LocalFileDataSourceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context = mockk()
    private val contentResolver: ContentResolver = mockk()
    private val dataSource = LocalFileDataSource(context)

    @Test
    fun `getFileFromUri returns file if uri has file scheme`() = runTest {
        val file = tempFolder.newFile("test.pcm")
        val uri = Uri.fromFile(file)
        
        val result = dataSource.getFileFromUri(uri)
        
        assertNotNull(result)
        assertEquals(file.absolutePath, result?.absolutePath)
    }

    @Test
    fun `getFileFromUri copies content if scheme is content`() = runTest {
        // Arrange
        val content = "test data".toByteArray()
        val uri = Uri.parse("content://test/audio")
        val cacheDir = tempFolder.newFolder("cache")
        val cursor: android.database.Cursor = mockk()
        
        every { context.contentResolver } returns contentResolver
        every { context.cacheDir } returns cacheDir
        
        // Mock cursor for display name
        every { contentResolver.query(uri, any(), any(), any(), any()) } returns cursor
        every { cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME) } returns 0
        every { cursor.moveToFirst() } returns true
        every { cursor.getString(0) } returns "test.pcm"
        every { cursor.close() } returns Unit
        
        every { contentResolver.openInputStream(uri) } returns content.inputStream()

        // Act
        val result = dataSource.getFileFromUri(uri)

        // Assert
        assertNotNull(result)
        assertEquals(content.size.toLong(), result?.length())
    }

    @Test
    fun `files are copied away from the caller's thread`() = runTest {
        val uri = Uri.parse("content://test/audio")
        every { context.contentResolver } returns contentResolver
        every { context.cacheDir } returns tempFolder.newFolder("cache")
        every { contentResolver.query(uri, any(), any(), any(), any()) } returns null
        var copiedOn: Thread? = null
        every { contentResolver.openInputStream(uri) } answers { copiedOn = Thread.currentThread(); "x".byteInputStream() }

        dataSource.copyUriToCache(uri)

        assertNotEquals(Thread.currentThread(), copiedOn)
    }

    @Test
    fun `a cancelled copy leaves the earlier file with that name alone`() = runBlocking {
        val uri = Uri.parse("content://test/audio")
        val cacheDir = tempFolder.newFolder("cache")
        val earlier = File(cacheDir, "temp_audio_file").apply { writeText("earlier") }
        every { context.contentResolver } returns contentResolver
        every { context.cacheDir } returns cacheDir
        every { contentResolver.query(uri, any(), any(), any(), any()) } returns null
        val copying = CountDownLatch(1)
        val finish = CountDownLatch(1)
        every { contentResolver.openInputStream(uri) } returns object : InputStream() {
            override fun read(): Int { copying.countDown(); finish.await(); return -1 }
        }

        val job = launch(Dispatchers.Default) { dataSource.copyUriToCache(uri) }
        withContext(Dispatchers.IO) { copying.await() }
        job.cancel()
        finish.countDown()
        job.join()

        assertEquals("earlier", earlier.readText())
        assertEquals(listOf(earlier), cacheDir.listFiles()?.toList())
    }
}
