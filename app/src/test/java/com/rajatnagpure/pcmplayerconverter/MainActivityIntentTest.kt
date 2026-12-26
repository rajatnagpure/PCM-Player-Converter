package com.rajatnagpure.pcmplayerconverter

import org.junit.Assert.assertEquals
import org.junit.Test

class MainActivityIntentTest {

    @Test
    fun `pcm extension routes to converter`() {
        val route = MainActivity.resolveRouteForIntent(
            uriString = "content://media/external/audio/test_file.pcm",
            mimeType = "application/octet-stream",
            encodedUri = "ENC"
        )
        assertEquals("converter?uri=ENC", route)
    }

    @Test
    fun `uppercase and multi-dot pcm extensions route to converter`() {
        assertEquals(
            "converter?uri=ENC",
            MainActivity.resolveRouteForIntent("content://test/MY.BACKUP.PCM", null, "ENC")
        )
    }

    @Test
    fun `pcm mime type routes to converter even without extension`() {
        assertEquals(
            "converter?uri=ENC",
            MainActivity.resolveRouteForIntent("content://provider/42", "audio/pcm", "ENC")
        )
    }

    @Test
    fun `compressed and wav audio files route to generator`() {
        for (uri in listOf(
            "content://media/audio/song.mp3",
            "content://media/audio/clip.wav",
            "content://media/audio/voice.m4a",
            "content://media/audio/track.flac"
        )) {
            assertEquals("generator?uri=ENC", MainActivity.resolveRouteForIntent(uri, "audio/mpeg", "ENC"))
        }
    }

    @Test
    fun `unknown non-pcm files default to generator`() {
        assertEquals(
            "generator?uri=ENC",
            MainActivity.resolveRouteForIntent("content://test/document.bin", "application/octet-stream", "ENC")
        )
    }
}
