package com.rajatnagpure.pcmplayerconverter.domain.file

/** What the Generator's file picker offers: files that have to be decoded. */
val DECODABLE_FILE_TYPES = arrayOf("audio/*", "video/*", "application/ogg")

/**
 * What the Converter's file picker offers. Android doesn't know .pcm, .raw or any other name for raw samples, so
 * it calls those files "octet-stream". Downloads keep what the web server said instead, and servers have many ways
 * to say that they don't know. Programs, pictures and documents have types of their own, and stay grey.
 * The intent filter for Share in AndroidManifest.xml lists the same types.
 */
val SOUND_FILE_TYPES = DECODABLE_FILE_TYPES + arrayOf(
    "application/octet-stream", "binary/octet-stream", "octet/stream", "application/binary", "application/unknown",
    "application/download", "application/force-download", "vnd.android.document/file", "application/pcm", "application/x-pcm"
)

/** For a file that is still grey, because it was given a type that is plainly wrong. */
val ALL_FILE_TYPES = arrayOf("*/*")
