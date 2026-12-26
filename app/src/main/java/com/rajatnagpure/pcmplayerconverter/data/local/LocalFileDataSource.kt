package com.rajatnagpure.pcmplayerconverter.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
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
    // Both public functions can copy a whole file, so they leave the caller's thread themselves.

    suspend fun getFileFromUri(uri: Uri): File? = withContext(Dispatchers.IO) { findOrCopyToCache(uri) }

    suspend fun copyUriToCache(uri: Uri): File? = withContext(Dispatchers.IO) { getFileFromCache(uri) }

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
        var name = "temp_audio_file"
        try {
            val returnCursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            returnCursor?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex != -1) {
                        val fileName = cursor.getString(nameIndex)
                        if (!fileName.isNullOrEmpty()) {
                            name = fileName
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val file = File(context.cacheDir, name)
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
}
