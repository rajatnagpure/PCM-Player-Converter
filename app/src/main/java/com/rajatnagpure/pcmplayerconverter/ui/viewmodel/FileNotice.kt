package com.rajatnagpure.pcmplayerconverter.ui.viewmodel

import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig

/** What someone can do about a file that didn't fit where they brought it. */
enum class FileAction(val label: String) {
    DECODE("Turn it into PCM"),
    USE_ANYWAY("Use it anyway"),
    CHOOSE_ANOTHER("Choose another file"),
    SHOW_ALL("Show every file")
}

/**
 * One line about the file that was just brought in, and what can be done with it.
 * [reason] tells analytics why a file was refused: what it is instead, and never its name.
 */
data class FileNotice(
    val text: String,
    val isProblem: Boolean = true,
    val actions: List<FileAction> = emptyList(),
    val reason: String? = null
) {

    companion object {
        val CANT_OPEN = FileNotice("Couldn't open that file. Try selecting it here.")
        val NOTHING_PICKED = FileNotice("Is your file missing or grey in the list?", isProblem = false, actions = listOf(FileAction.SHOW_ALL))
        val NO_ROOM_FOR_SAMPLE = FileNotice("Couldn't make the sample. The phone's storage may be full.")
        val SAMPLE = FileNotice("A short tune to try. Press Play Input, or convert it.", isProblem = false)
        val RAW_ALREADY = FileNotice("This is raw PCM already, so it opened here.", isProblem = false)

        /** On the Converter, for a file that has to be decoded first. */
        fun wouldBeNoise(name: String, what: String) = FileNotice(
            "${short(name)} is $what, not raw PCM. Here it would only play as noise.",
            actions = listOf(FileAction.DECODE, FileAction.USE_ANYWAY),
            reason = what
        )

        /** On the Converter, for a WAV with samples the app has no setting for. Decoding wouldn't change those. */
        fun unknownSamples(name: String, what: String) =
            FileNotice("${short(name)} is $what. This app can't play that kind.", actions = listOf(FileAction.USE_ANYWAY), reason = what)

        fun noSound(name: String, what: String, vararg actions: FileAction) =
            FileNotice("${short(name)} is $what. There's no sound in it.", actions = actions.toList(), reason = what)

        fun empty(name: String, vararg actions: FileAction) =
            FileNotice("${short(name)} is empty. There's nothing in it to play.", actions = actions.toList(), reason = "empty")

        /** On the Generator, for a file that this phone can't decode. */
        fun cantDecode(name: String, what: String) = FileNotice(
            "${short(name)} is $what, but Android can't read any sound in it.",
            actions = listOf(FileAction.CHOOSE_ANOTHER),
            reason = "$what that Android can't read"
        )

        fun settingsFromFile(config: AudioConfig): FileNotice {
            val channels = if (config.channels == 1) "mono" else "stereo"
            return FileNotice("Settings filled in from the file: ${config.sampleRate} Hz, $channels, ${config.encoding.description}.", isProblem = false)
        }

        /** Keeps both ends of a long name, because the end says what kind of file it is. */
        private fun short(name: String) = if (name.length <= 32) name else name.take(18) + "…" + name.takeLast(12)
    }
}
