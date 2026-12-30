package com.rajatnagpure.pcmplayerconverter.domain.file

/** What the Generator's file picker offers: files that have to be decoded. */
val DECODABLE_FILE_TYPES = arrayOf("audio/*", "video/*", "application/ogg")

/**
 * What the Converter's file picker offers. Android doesn't know .pcm, .raw or any other name for raw samples, so
 * it calls those files "octet-stream". Programs, pictures and documents have names of their own, and stay grey.
 * The intent filters in AndroidManifest.xml list the same types.
 */
val SOUND_FILE_TYPES = DECODABLE_FILE_TYPES + arrayOf("application/octet-stream", "binary/octet-stream", "application/pcm", "application/x-pcm")
