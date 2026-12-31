package com.rajatnagpure.pcmplayerconverter.domain.file

import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind.Encoded
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind.NotSound
import com.rajatnagpure.pcmplayerconverter.domain.model.WavHeader
import java.nio.ByteBuffer
import java.nio.CharBuffer

/**
 * Works out what a file is from its first bytes, and only then from its name. Other apps often send a file
 * without its real name, and a name can be wrong.
 *
 * Raw PCM has no mark of its own, so it's what is left when nothing else fits. That's why every check here is
 * strict: real samples must not pass one by accident.
 */
object FileSniffer {

    /** How much of a file [identify] wants to see: enough for a few MP3 frames in a row. */
    const val HEAD_BYTES = 16 * 1024

    fun identify(head: ByteArray, name: String, mimeType: String? = null): FileKind {
        if (head.isEmpty()) return FileKind.Empty
        val ending = name.substringAfterLast('.', "").lowercase()
        return byContent(head, ending) ?: byName(ending) ?: byType(mimeType) ?: FileKind.Raw
    }

    private fun byContent(head: ByteArray, ending: String): FileKind? {
        // The ending names the format better: an Ogg file can be OGG or OPUS, and an MP4 can be M4A
        fun encoded(otherwise: String) = Encoded(MEDIA_ENDINGS[ending] ?: otherwise)
        fun has(mark: String, at: Int = 0) = head.has(mark, at)

        return when {
            has("RIFF") || has("RF64") -> when {
                has("WAVE", at = 8) -> FileKind.Wav(WavHeader.read(head.inputStream()))
                has("AVI ", at = 8) -> encoded("an AVI file")
                has("WEBP", at = 8) -> NotSound("a picture")
                else -> null
            }
            has("FORM") && has("AIF", at = 8) -> encoded("an AIFF file")
            has("ID3") -> encoded("an MP3 file")
            has("fLaC") -> encoded("a FLAC file")
            has("OggS") -> encoded("an OGG file")
            has("#!AMR") -> encoded("an AMR file")
            has("MThd") -> encoded("a MIDI file")
            // Photos from phones use the same container as MP4, and say so right after the mark
            has("ftyp", at = 4) -> when {
                PICTURE_BRANDS.any { has(it, at = 8) } -> NotSound("a picture")
                has("M4A", at = 8) -> encoded("an M4A file")
                else -> encoded("an MP4 file")
            }
            has("moov", at = 4) || has("mdat", at = 4) -> encoded("a MOV file")
            has("\u001A\u0045\u00DF\u00A3") -> encoded("an MKV file")
            has("\u0030\u0026\u00B2\u0075\u008E\u0066\u00CF\u0011") -> encoded("a WMA file")

            has("PK\u0003\u0004") -> NotSound(
                when (ending) {
                    in APP_ENDINGS -> "an Android app"
                    in DOCUMENT_ENDINGS -> "a document"
                    else -> "a ZIP archive"
                }
            )
            has("Rar!\u001A\u0007") -> NotSound("a RAR archive")
            has("7z\u00BC\u00AF\u0027\u001C") -> NotSound("a 7Z archive")
            has("\u001F\u008B\u0008") -> NotSound("a GZ archive")
            has("\u00FD7zXZ\u0000") -> NotSound("an XZ archive")
            has("%PDF-") -> NotSound("a PDF")
            has("\u00D0\u00CF\u0011\u00E0\u00A1\u00B1\u001A\u00E1") -> NotSound("a document")
            isJpeg(head) || PICTURE_MARKS.any { has(it) } -> NotSound("a picture")
            has("\u007FELF") || has("dex\n") || isWindowsProgram(head) -> NotSound("a program")
            has("SQLite format 3") -> NotSound("a database")

            isMp3(head) -> encoded("an MP3 file")
            isAac(head) -> encoded("an AAC file")
            isText(head) -> NotSound("a text file")
            else -> null
        }
    }

    private fun byName(ending: String): FileKind? =
        if (ending in RAW_ENDINGS) FileKind.Raw else MEDIA_ENDINGS[ending]?.let(::Encoded)

    /** Leaves out sound on purpose: apps send raw samples as "audio/mpeg" or "audio/anything" too. */
    private fun byType(mimeType: String?): FileKind? = when (mimeType?.substringBefore('/')) {
        "video" -> Encoded("a video")
        "image" -> NotSound("a picture")
        "font" -> NotSound("a font")
        else -> null
    }

    /** True if [mark] stands at [at]. Each character of it is one byte. */
    private fun ByteArray.has(mark: String, at: Int = 0) =
        size >= at + mark.length && mark.indices.all { this[at + it] == mark[it].code.toByte() }

    // ---------------------------------------------------------------- formats without a clear mark

    /**
     * MP3 and AAC files can start straight with a frame, and a frame is marked by only a few bits, which real
     * samples can contain too. But each frame says where the next one starts, so following a few of them settles it.
     */
    private inline fun hasFramesInARow(frameLength: (at: Int) -> Int?): Boolean {
        var at = 0
        repeat(FRAMES_IN_A_ROW) { at += frameLength(at) ?: return false }
        return true
    }

    private fun isMp3(head: ByteArray) = hasFramesInARow { at ->
        if (at + 3 > head.size) return@hasFramesInARow null
        val second = head.unsigned(at + 1)
        val third = head.unsigned(at + 2)
        val version = (second shr 3) and 3 // 3 is MPEG-1, 2 is MPEG-2, 0 is MPEG-2.5
        val bitrate = third shr 4
        val rate = (third shr 2) and 3
        val isLayer3 = (second and 0xE6) == 0xE2
        if (head.unsigned(at) != 0xFF || !isLayer3 || version == 1 || bitrate !in 1..14 || rate == 3) return@hasFramesInARow null

        val isMpeg1 = version == 3
        val kbps = (if (isMpeg1) MPEG1_KBPS else MPEG2_KBPS)[bitrate - 1]
        val sampleRate = MPEG1_RATES[rate] / (if (isMpeg1) 1 else if (version == 2) 2 else 4)
        val padding = (third shr 1) and 1
        (if (isMpeg1) 144_000 else 72_000) * kbps / sampleRate + padding
    }

    private fun isAac(head: ByteArray) = hasFramesInARow { at ->
        if (at + 6 > head.size) return@hasFramesInARow null
        val isFrame = head.unsigned(at) == 0xFF && (head.unsigned(at + 1) and 0xF6) == 0xF0 && ((head.unsigned(at + 2) shr 2) and 0xF) <= 12
        val length = ((head.unsigned(at + 3) and 3) shl 11) or (head.unsigned(at + 4) shl 3) or (head.unsigned(at + 5) shr 5)
        length.takeIf { isFrame && it > 7 }
    }

    /**
     * A quiet recording can start with "FF D8 FF" too: in 16-bit samples that's just -40 and something below zero.
     * In a picture, a block with a readable name comes next, such as "JFIF" or "Exif", or a table with a fixed length.
     */
    private fun isJpeg(head: ByteArray): Boolean {
        if (!head.has("\u00FF\u00D8\u00FF") || head.size < 10) return false
        val isTable = head.has("\u00DB\u0000", at = 3) && head.unsigned(5) in JPEG_TABLE_BYTES
        return isTable || (6..9).all { head.unsigned(it) in 0x20..0x7E }
    }

    /** "MZ" alone is only two bytes, but a real program also says where its "PE" header is. */
    private fun isWindowsProgram(head: ByteArray): Boolean {
        if (!head.has("MZ") || head.size < 0x40) return false
        val at = head.unsigned(0x3C) or (head.unsigned(0x3D) shl 8)
        return head.has("PE\u0000\u0000", at)
    }

    /** Nothing but readable characters. Sound never looks like that: even silence is zeros, not letters. */
    private fun isText(head: ByteArray): Boolean {
        val text = CharBuffer.allocate(head.size)
        // "false" because the head may stop in the middle of a character, which isn't a mistake
        if (Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(head), text, false).isError) return false
        text.flip()
        if (text.any { it < ' ' && it !in "\t\n\r\u000C" }) return false
        // 8-bit silence can be letters: "UUUU" in A-law, or "wxyx" from a cheap recorder. But a text also has spaces,
        // line breaks, digits or punctuation, which all come before "A".
        return text.any { it < 'A' } && text.toSet().size >= 5
    }

    private fun ByteArray.unsigned(at: Int) = this[at].toInt() and 0xFF

    private const val FRAMES_IN_A_ROW = 3
    private val MPEG1_RATES = intArrayOf(44100, 48000, 32000)
    private val MPEG1_KBPS = intArrayOf(32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val MPEG2_KBPS = intArrayOf(8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

    private val PICTURE_BRANDS = listOf("heic", "heix", "hevc", "mif1", "msf1", "avif", "crx ")
    private val JPEG_TABLE_BYTES = setOf(67, 132, 197) // one, two or three tables of 65 bytes, and the length itself
    private val PICTURE_MARKS = listOf("\u0089PNG\r\n\u001A\n", "GIF8", "II*\u0000", "MM\u0000*")
    private val APP_ENDINGS = setOf("apk", "xapk", "apkm", "apks", "aab")
    private val DOCUMENT_ENDINGS = setOf("docx", "xlsx", "pptx", "odt", "ods", "odp", "epub")

    /** A .wav without a WAV header is samples that lost their header, so it's raw too. */
    private val RAW_ENDINGS = setOf("pcm", "raw", "wav", "wave")

    private val MEDIA_ENDINGS = mapOf(
        "mp3" to "an MP3 file", "m4a" to "an M4A file", "m4b" to "an M4B file", "m4r" to "an M4R file", "aac" to "an AAC file",
        "flac" to "a FLAC file", "ogg" to "an OGG file", "oga" to "an OGA file", "opus" to "an OPUS file",
        "amr" to "an AMR file", "awb" to "an AWB file", "3ga" to "a 3GA file", "wma" to "a WMA file",
        "aif" to "an AIFF file", "aiff" to "an AIFF file", "caf" to "a CAF file", "ape" to "an APE file",
        "mid" to "a MIDI file", "midi" to "a MIDI file",
        "mp4" to "an MP4 file", "m4v" to "an M4V file", "mov" to "a MOV file", "3gp" to "a 3GP file", "3gpp" to "a 3GP file",
        "mkv" to "an MKV file", "mka" to "an MKA file", "webm" to "a WEBM file", "avi" to "an AVI file", "wmv" to "a WMV file",
        "ts" to "a TS video", "mts" to "an MTS video", "m2ts" to "an M2TS video", "mpg" to "an MPEG video", "mpeg" to "an MPEG video",
        "mp2" to "an MP2 file", "ac3" to "an AC3 file"
    )
}
