package com.rajatnagpure.pcmplayerconverter.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileLook
import com.rajatnagpure.pcmplayerconverter.domain.file.FileSniffer
import com.rajatnagpure.pcmplayerconverter.domain.model.WavHeader
import com.rajatnagpure.pcmplayerconverter.domain.sample.SampleTune
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Chunk size for copying audio files. With Kotlin's default of 8 KB, a file in shared storage costs a
 * round trip to the media provider for every 8 KB.
 */
const val COPY_BUFFER_BYTES = 256 * 1024

@Singleton
class LocalFileDataSource @Inject constructor(
    @ApplicationContext private val context: Context
) {
    // All public functions can wait for another app or copy a whole file, so they leave the caller's thread themselves.

    /**
     * What [uri] is, from its real name and its first bytes, without copying it. [claimedType] is what the
     * sending app says it is. Null if the file can't be opened, for example because it's gone.
     */
    suspend fun look(uri: Uri, claimedType: String? = null): FileLook? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val head = resolver.openInputStream(uri)?.use { it.readHead(FileSniffer.HEAD_BYTES) } ?: return@withContext null
            val (name, size) = describe(uri)
            // The other app knows the file but couldn't get it, for example from the cloud. That isn't an empty file.
            if (head.isEmpty() && size > 0) return@withContext null
            val type = resolver.getType(uri) ?: claimedType
            var kind = FileSniffer.identify(head, name, type)
            // Long notes or a cover picture can come before the settings, so they may not be in the first bytes
            if (kind == FileKind.Wav(null)) kind = FileKind.Wav(resolver.openInputStream(uri)?.buffered()?.use(WavHeader::read))
            FileLook(name, size, type, kind)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun getFileFromUri(uri: Uri): File? = withContext(Dispatchers.IO) { findOrCopyToCache(uri) }

    suspend fun copyUriToCache(uri: Uri): File? = withContext(Dispatchers.IO) { getFileFromCache(uri) }

    /** The app's own tune as a raw PCM file. */
    suspend fun sampleFile(): File = withContext(Dispatchers.IO) {
        File(context.cacheDir, SampleTune.FILE_NAME).apply { writeBytes(SampleTune.samples()) }
    }

    private suspend fun findOrCopyToCache(uri: Uri): File? {
        // Content URIs always copy to app cache to avoid scoped-storage permission issues.
        if ("content".equals(uri.scheme, ignoreCase = true)) {
            return getFileFromCache(uri)
        }

        if ("file".equals(uri.scheme, ignoreCase = true)) {
            val path = uri.path
            if (path != null) {
                val f = File(path)
                if (runCatching { f.exists() && f.canRead() }.getOrDefault(false)) {
                    return f
                }
            }
        }
        return getFileFromCache(uri)
    }

    private suspend fun getFileFromCache(uri: Uri): File? {
        val file = File(context.cacheDir, describe(uri).first)
        // The screen stays usable during the copy, so an earlier file with the same name may be playing
        // or converting right now. Fill another file first and swap it in when it's complete.
        var partial: File? = null
        try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return null
            partial = File.createTempFile("import", null, context.cacheDir)
            val outputStream = FileOutputStream(partial)
            inputStream.use { input ->
                outputStream.use { output ->
                    input.copyTo(output, COPY_BUFFER_BYTES)
                }
            }
            currentCoroutineContext().ensureActive()
            if (partial.renameTo(file)) return file
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            partial?.delete()
        }
        return null
    }

    /**
     * The file's name and size, as the app that has it tells them. The address often ends in a number, so it's
     * only used for the name when that app says nothing. The size is -1 if it isn't told.
     */
    private fun describe(uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = -1L
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameAt = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeAt = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameAt != -1) name = cursor.getString(nameAt)
                    if (sizeAt != -1 && !cursor.isNull(sizeAt)) size = cursor.getLong(sizeAt)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        if (size < 0 && "file".equals(uri.scheme, ignoreCase = true)) size = File(uri.path.orEmpty()).length()
        return (safeName(name) ?: safeName(uri.lastPathSegment)?.takeIf { '.' in it } ?: "temp_audio_file") to size
    }

    internal companion object {
        /** The longest file name that Android's storage takes, in bytes. */
        private const val MAX_NAME_BYTES = 255

        /** A name that can only mean a file in the folder it's put in: another app could send "../settings.xml". */
        fun safeName(name: String?): String? {
            val last = name?.substringAfterLast('/')?.filterNot { it.isISOControl() }?.trim()
            if (last.isNullOrEmpty() || last == "." || last == "..") return null
            if (last.toByteArray().size <= MAX_NAME_BYTES) return last
            return last.take(50) + "." + last.substringAfterLast('.').take(10)
        }

        /** The first [count] bytes, or fewer if the file is shorter. */
        private fun InputStream.readHead(count: Int): ByteArray {
            val bytes = ByteArray(count)
            var filled = 0
            while (filled < count) {
                val read = read(bytes, filled, count - filled)
                if (read < 0) break
                filled += read
            }
            return bytes.copyOf(filled)
        }
    }
}
