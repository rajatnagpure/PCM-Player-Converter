package com.rajatnagpure.pcmplayerconverter.domain.file

import com.rajatnagpure.pcmplayerconverter.domain.model.WavHeader

/**
 * What a file holds, as far as this app cares.
 * Each `what` finishes the sentence "song.mp3 is …", so it reads "an MP3 file" or "a picture".
 */
sealed interface FileKind {

    /** Raw samples, or bytes that nothing recognises. Only the person who brought the file can tell which. */
    data object Raw : FileKind

    /** Samples behind a header that says how they were recorded. The header is null if it's damaged. */
    data class Wav(val header: WavHeader?) : FileKind

    /** Sound or video that has to be decoded before it's PCM. */
    data class Encoded(val what: String) : FileKind

    data object Empty : FileKind

    /** Nothing in it to play. */
    data class NotSound(val what: String) : FileKind
}

/** What can be known about a file without copying it. [size] is -1 if the app that has the file doesn't say. */
data class FileLook(val name: String, val size: Long, val mimeType: String?, val kind: FileKind)
