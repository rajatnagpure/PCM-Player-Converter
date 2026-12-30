package com.rajatnagpure.pcmplayerconverter.ui.navigation

import android.net.Uri
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind
import com.rajatnagpure.pcmplayerconverter.domain.file.FileLook
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The two tabs. The Converter takes raw samples; the Generator turns other sound into PCM, and records. */
enum class AppTab(val route: String) {
    CONVERTER("converter"),
    GENERATOR("generator");

    companion object {
        /** The tab that can do something with a file. */
        fun forKind(kind: FileKind?) = when (kind) {
            is FileKind.Encoded, is FileKind.Wav -> GENERATOR
            // Also where the message appears when a file has no sound in it, or can't be opened
            FileKind.Raw, is FileKind.NotSound, FileKind.Empty, null -> CONVERTER
        }
    }
}

/** A file on its way to [tab]. Not a data class: opening the same file twice is two arrivals. */
class IncomingFile(val uri: Uri, val tab: AppTab, val source: String, val look: FileLook?)

/**
 * Where a file waits for its tab: one that another app sent, or that one tab passes on to the other.
 * It's kept until the tab is on screen and takes it, so a file that arrives while the app starts isn't lost.
 */
@Singleton
class FileInbox @Inject constructor() {
    private val _next = MutableStateFlow<IncomingFile?>(null)
    val next: StateFlow<IncomingFile?> = _next.asStateFlow()

    fun put(file: IncomingFile) {
        _next.value = file
    }

    fun take(file: IncomingFile) {
        _next.compareAndSet(file, null)
    }
}
