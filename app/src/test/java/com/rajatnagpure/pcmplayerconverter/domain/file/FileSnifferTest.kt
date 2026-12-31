package com.rajatnagpure.pcmplayerconverter.domain.file

import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind.Encoded
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind.NotSound
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind.Raw
import com.rajatnagpure.pcmplayerconverter.domain.file.FileKind.Wav
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileSnifferTest {

    private val samples = ByteArray(FileSniffer.HEAD_BYTES) { (sin(2 * PI * 440 * (it / 4) / 44100) * 90).toInt().toByte() }

    /** A file that starts with these characters, one byte each, followed by samples. */
    private fun startingWith(mark: String) = mark.toByteArray(Charsets.ISO_8859_1) + samples

    private fun frames(header: IntArray, length: Int, count: Int = 5) = ByteArrayOutputStream().apply {
        repeat(count) { write(ByteArray(length) { if (it < header.size) header[it].toByte() else 0x55 }) }
    }.toByteArray()

    @Test
    fun `raw samples are raw, whatever they're called`() {
        for (name in listOf("take 1.pcm", "take.raw", "take.bin", "temp_audio_file", "1234", "TAKE.PCM")) {
            assertEquals(name, Raw, FileSniffer.identify(samples, name, "application/octet-stream"))
        }
    }

    @Test
    fun `silence and noise are raw`() {
        assertEquals(Raw, FileSniffer.identify(ByteArray(20_000), "a.pcm"))
        assertEquals("A-law silence", Raw, FileSniffer.identify(ByteArray(20_000) { 0x55 }, "a.pcm"))
        assertEquals("8-bit silence", Raw, FileSniffer.identify(ByteArray(20_000) { 0x80.toByte() }, "a.pcm"))
        assertEquals("8-bit silence from a cheap recorder", Raw, FileSniffer.identify(ByteArray(20_000) { (117 + it * 7 % 9).toByte() }, "a.pcm"))
        val random = Random(1)
        repeat(5_000) { assertEquals(Raw, FileSniffer.identify(random.nextBytes(4096), "a.pcm")) }
    }

    @Test
    fun `one byte pair that looks like an MP3 frame doesn't make samples an MP3`() {
        assertEquals(Raw, FileSniffer.identify(startingWith("\u00FF\u00FB\u0090\u0064"), "a.pcm"))
        assertEquals(Raw, FileSniffer.identify(startingWith("\u00FF\u00F1\u0050\u0080\u0010\u001F"), "a.pcm"))
    }

    @Test
    fun `music is recognised without its name`() {
        val mp3Frames = frames(intArrayOf(0xFF, 0xFB, 0x90, 0x64), length = 417) // 128 kbps at 44.1 kHz
        val aacFrames = frames(intArrayOf(0xFF, 0xF1, 0x50, 0x80, 300 shr 3, (300 and 7 shl 5) or 0x1F), length = 300)
        assertEquals(Encoded("an MP3 file"), FileSniffer.identify(mp3Frames, "1000012345"))
        assertEquals(Encoded("an MP3 file"), FileSniffer.identify(startingWith("ID3\u0004"), "temp_audio_file"))
        assertEquals(Encoded("an AAC file"), FileSniffer.identify(aacFrames, "1000012345"))
        assertEquals(Encoded("a FLAC file"), FileSniffer.identify(startingWith("fLaC"), "42"))
        assertEquals(Encoded("an OGG file"), FileSniffer.identify(startingWith("OggS"), "42"))
        assertEquals(Encoded("an M4A file"), FileSniffer.identify(startingWith("\u0000\u0000\u0000\u001CftypM4A "), "42"))
        assertEquals(Encoded("an MP4 file"), FileSniffer.identify(startingWith("\u0000\u0000\u0000\u001Cftypisom"), "42"))
        assertEquals(Encoded("an MKV file"), FileSniffer.identify(startingWith("\u001AE\u00DF\u00A3"), "42"))
    }

    @Test
    fun `the name says which kind of music it is`() {
        assertEquals(Encoded("an OPUS file"), FileSniffer.identify(startingWith("OggS"), "voice.opus"))
        assertEquals(Encoded("an M4A file"), FileSniffer.identify(startingWith("\u0000\u0000\u0000\u001Cftypisom"), "memo.m4a"))
    }

    @Test
    fun `the content counts for more than the name`() {
        assertEquals(Encoded("an MP3 file"), FileSniffer.identify(startingWith("ID3\u0004"), "song.pcm"))
        assertEquals(NotSound("a text file"), FileSniffer.identify("<html><body>404 Not Found</body></html>".toByteArray(), "song.pcm"))
        assertTrue(FileSniffer.identify(startingWith("RIFF\u0000\u0000\u0000\u0000WAVEfmt "), "song.pcm") is Wav)
    }

    @Test
    fun `a known name helps when the content doesn't`() {
        assertEquals(Encoded("an MP3 file"), FileSniffer.identify(samples, "song.mp3"))
        assertEquals("a WAV that lost its header", Raw, FileSniffer.identify(samples, "song.wav"))
        assertEquals(NotSound("a picture"), FileSniffer.identify(samples, "scan.tga", "image/x-tga"))
        assertEquals(Encoded("a TS video"), FileSniffer.identify(samples, "recording.ts"))
        assertEquals(Encoded("a video"), FileSniffer.identify(samples, "1000012345", "video/mp2ts"))
    }

    @Test
    fun `samples that an app calls audio stay raw`() {
        assertEquals(Raw, FileSniffer.identify(samples, "1234", "audio/mpeg"))
        assertEquals(Raw, FileSniffer.identify(samples, "1234", "audio/*"))
    }

    @Test
    fun `files without sound say what they are`() {
        val zip = startingWith("PK\u0003\u0004")
        assertEquals(NotSound("an Android app"), FileSniffer.identify(zip, "game.apk"))
        assertEquals(NotSound("a document"), FileSniffer.identify(zip, "letter.docx"))
        assertEquals(NotSound("a ZIP archive"), FileSniffer.identify(zip, "pack.zip"))
        assertEquals(NotSound("a picture"), FileSniffer.identify(startingWith("\u00FF\u00D8\u00FF\u00E0\u0000\u0010JFIF"), "photo.jpg"))
        assertEquals(NotSound("a picture"), FileSniffer.identify(startingWith("\u0000\u0000\u0000\u001Cftypheic"), "photo"))
        assertEquals(NotSound("a PDF"), FileSniffer.identify(startingWith("%PDF-1.7"), "bill.pdf"))
        assertEquals(FileKind.Empty, FileSniffer.identify(ByteArray(0), "recording.pcm"))

        val program = startingWith("MZ").also { it[0x3C] = 0x40; it[0x3D] = 0; "PE\u0000\u0000".toByteArray().copyInto(it, 0x40) }
        assertEquals(NotSound("a program"), FileSniffer.identify(program, "setup.exe"))
        assertEquals("two letters don't make a program", Raw, FileSniffer.identify(startingWith("MZ"), "a.pcm"))
    }

    @Test
    fun `a quiet recording can start like a picture`() {
        // Quiet speech as 16-bit samples, big end first: -40, -52, -56, -46, -38 and -40, -27, -13, -5, -3
        assertEquals(Raw, FileSniffer.identify(startingWith("\u00FF\u00D8\u00FF\u00CC\u00FF\u00C8\u00FF\u00D2\u00FF\u00DA"), "a.pcm"))
        assertEquals(Raw, FileSniffer.identify(startingWith("\u00FF\u00D8\u00FF\u00E5\u00FF\u00F3\u00FF\u00FB\u00FF\u00FD"), "a.pcm"))
        assertEquals("cut off", Raw, FileSniffer.identify("\u00FF\u00D8\u00FF".toByteArray(Charsets.ISO_8859_1), "a.pcm"))
    }

    @Test
    fun `a picture is recognised without its name`() {
        val starts = mapOf(
            "from an app" to "\u00E0\u0000\u0010JFIF", "from a camera" to "\u00E1\u0062\u00A5Exif", "edited" to "\u00E1\u0004\u00D2http:",
            "with a colour profile" to "\u00E2\u0002\u001CICC_PROFILE", "from Adobe" to "\u00EE\u0000\u000EAdobe", "from ffmpeg" to "\u00FE\u0000\u0010Lavc61",
            "one table" to "\u00DB\u0000\u0043\u0000", "two tables" to "\u00DB\u0000\u0084\u0000"
        )
        for ((which, start) in starts) {
            assertEquals(which, NotSound("a picture"), FileSniffer.identify(startingWith("\u00FF\u00D8\u00FF$start"), "temp_audio_file"))
        }
        assertEquals("by its type", NotSound("a picture"), FileSniffer.identify(startingWith("\u00FF\u00D8\u00FF\u00C0"), "1234", "image/jpeg"))
    }

    @Test
    fun `texts without spaces are texts too`() {
        assertEquals(NotSound("a text file"), FileSniffer.identify("""{"a":1,"b":[1,2,3],"name":"x"}""".toByteArray(), "data.json"))
        assertEquals(NotSound("a text file"), FileSniffer.identify("export const name:string".toByteArray(), "code.ts"))
    }

    @Test
    fun `a text that is cut in the middle of a character is still a text`() {
        val text = "नमस्ते, यह एक फ़ाइल है। ".repeat(400).toByteArray()
        for (cut in 0..3) {
            assertEquals(NotSound("a text file"), FileSniffer.identify(text.copyOf(FileSniffer.HEAD_BYTES - cut), "note.txt"))
        }
    }
}
