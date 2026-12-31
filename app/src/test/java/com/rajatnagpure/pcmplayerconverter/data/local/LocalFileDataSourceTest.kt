package com.rajatnagpure.pcmplayerconverter.data.local

import android.content.ContentResolver
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileLook
import com.rajatnagpure.pcmplayerconverter.domain.model.wavOf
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        every { cursor.getColumnIndex(android.provider.OpenableColumns.SIZE) } returns -1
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

    /** An app that has one file, and tells its name, size and type. */
    private fun provide(uri: Uri, name: String?, content: ByteArray, type: String? = null) {
        every { context.contentResolver } returns contentResolver
        every { context.cacheDir } returns tempFolder.root
        every { contentResolver.getType(uri) } returns type
        every { contentResolver.openInputStream(uri) } answers { content.inputStream() }
        every { contentResolver.query(uri, any(), any(), any(), any()) } answers {
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any?>(name, content.size)) }
        }
    }

    private val numbered = Uri.parse("content://media/external/file/1000012345")

    @Test
    fun `look finds the real name behind an address that ends in a number, and copies nothing`() = runTest {
        provide(numbered, "take.pcm", ByteArray(100_000), "application/octet-stream")

        assertEquals(FileLook("take.pcm", 100_000, "application/octet-stream", FileKind.Raw), dataSource.look(numbered))
        assertEquals(emptyList<File>(), tempFolder.root.listFiles()!!.toList())
    }

    @Test
    fun `look goes by the content when there is no name`() = runTest {
        provide(numbered, null, "ID3".toByteArray() + ByteArray(100))

        val look = dataSource.look(numbered)!!
        assertEquals(FileKind.Encoded("an MP3 file"), look.kind)
        assertEquals("temp_audio_file", look.name)
    }

    @Test
    fun `look uses the end of the address when the app says no name`() = runTest {
        val uri = Uri.parse("content://com.example/files/take.pcm")
        provide(uri, null, ByteArray(10))
        assertEquals("take.pcm", dataSource.look(uri)!!.name)
    }

    @Test
    fun `look finds the settings of a WAV behind a cover picture`() = runTest {
        val picture = "ID3 ".toByteArray() + byteArrayOf(0, 0, 1, 0) + ByteArray(65_536)
        provide(numbered, "song.wav", wavOf(ByteArray(100), sampleRate = 22050, before = picture))

        val header = (dataSource.look(numbered)!!.kind as FileKind.Wav).header!!
        assertEquals(22050, header.sampleRate)
        assertEquals(44L + picture.size, header.dataOffset)
    }

    @Test
    fun `a file is only empty if the app that has it doesn't say otherwise`() = runTest {
        provide(numbered, "take.pcm", ByteArray(0))
        assertEquals(FileKind.Empty, dataSource.look(numbered)!!.kind)

        // A file in the cloud: its size is known, but nothing comes
        provide(numbered, "take.pcm", ByteArray(64_000))
        every { contentResolver.openInputStream(numbered) } answers { ByteArray(0).inputStream() }
        assertNull(dataSource.look(numbered))
    }

    @Test
    fun `look says nothing about a file it may not open`() = runTest {
        provide(numbered, "take.pcm", ByteArray(10))
        every { contentResolver.openInputStream(numbered) } throws SecurityException("Permission Denial")
        assertNull(dataSource.look(numbered))
    }

    @Test
    fun `another app can't choose where its file is written`() = runTest {
        provide(numbered, "../shared_prefs/pcm_settings.xml", "evil".toByteArray())

        assertEquals(File(tempFolder.root, "pcm_settings.xml"), dataSource.getFileFromUri(numbered))
        assertNull(LocalFileDataSource.safeName(".."))
        assertNull(LocalFileDataSource.safeName("folder/"))
    }

    @Test
    fun `a name that is too long for Android keeps its ending`() {
        val name = LocalFileDataSource.safeName("न".repeat(120) + ".pcm")!!
        assertTrue(name.endsWith(".pcm"))
        assertTrue(name.toByteArray().size <= 255)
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
