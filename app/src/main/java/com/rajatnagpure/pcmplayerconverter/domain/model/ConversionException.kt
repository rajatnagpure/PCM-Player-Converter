package com.rajatnagpure.pcmplayerconverter.domain.model

/**
 * A conversion that can't go on. The message is for the person using the app. [reason] is a fixed word for
 * analytics, because a message can hold a file name, and those never leave the phone.
 */
class ConversionException(val reason: String, message: String, cause: Throwable? = null) : Exception(message, cause) {
    companion object {
        const val INPUT_MISSING = "input_missing"
        const val UNREADABLE_FILE = "unreadable_file"
        const val NO_SOUND = "no_sound"
        const val NO_DECODER = "no_decoder"
        const val DECODER_ERROR = "decoder_error"
        const val OUTPUT_CLOSED = "output_closed"
    }
}
