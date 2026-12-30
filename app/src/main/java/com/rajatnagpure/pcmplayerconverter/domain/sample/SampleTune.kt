package com.rajatnagpure.pcmplayerconverter.domain.sample

import com.rajatnagpure.pcmplayerconverter.domain.model.AudioConfig
import com.rajatnagpure.pcmplayerconverter.domain.model.PcmEncoding
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Four seconds of music as raw PCM, for people who have no PCM file at hand.
 * It's worked out on the phone, because as a file it would add up to 700 KB to a 2 MB download.
 */
object SampleTune {

    const val FILE_NAME = "sample.pcm"
    const val SAMPLE_RATE = 44_100
    const val CHANNELS = 2
    const val SECONDS = 4

    /** [config] with the settings that make the tune sound right. */
    fun applyTo(config: AudioConfig) = config.copy(sampleRate = SAMPLE_RATE, channels = CHANNELS, encoding = PcmEncoding.BIT_16)

    /** [key] counts half tones, as on a MIDI keyboard: 60 is middle C. [side] goes from 0, left, to 1, right. */
    private class Note(val second: Double, val key: Int, val side: Double)

    private val NOTES = listOf(
        Note(0.00, 72, 0.3), Note(0.22, 76, 0.7), Note(0.44, 79, 0.3), Note(0.66, 84, 0.7),
        Note(1.00, 81, 0.4), Note(1.22, 79, 0.6), Note(1.44, 76, 0.5),
        Note(1.85, 60, 0.5), Note(1.88, 67, 0.3), Note(1.91, 76, 0.7), Note(1.94, 84, 0.5)
    )

    fun samples(): ByteArray {
        val frames = SECONDS * SAMPLE_RATE
        val left = DoubleArray(frames)
        val right = DoubleArray(frames)
        for (note in NOTES) {
            val pitch = 440.0 * 2.0.pow((note.key - 69) / 12.0)
            // A plucked string: overtones are softer and fade sooner
            for (overtone in 1..3) {
                addTone((note.second * SAMPLE_RATE).toInt(), pitch * overtone, fade = 1.0 + 2.0 * overtone, loudness = 1.0 / (overtone * overtone)) { frame, value ->
                    left[frame] += value * (1 - note.side)
                    right[frame] += value * note.side
                }
            }
        }

        val loudest = maxOf(left.maxOf { abs(it) }, right.maxOf { abs(it) })
        val out = ByteBuffer.allocate(frames * CHANNELS * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (frame in 0 until frames) {
            val ending = ((frames - frame) / (0.4 * SAMPLE_RATE)).coerceAtMost(1.0) // so it doesn't stop with a click
            val scale = 0.8 * Short.MAX_VALUE / loudest * ending
            out.putShort((left[frame] * scale).toInt().toShort())
            out.putShort((right[frame] * scale).toInt().toShort())
        }
        return out.array()
    }

    /** A sine wave that dies away. Each value follows from the two before it, which spares slow phones 4 million sines. */
    private inline fun addTone(start: Int, pitch: Double, fade: Double, loudness: Double, add: (frame: Int, value: Double) -> Unit) {
        val step = 2 * Math.PI * pitch / SAMPLE_RATE
        val shrink = exp(-fade / SAMPLE_RATE)
        val a = 2 * shrink * cos(step)
        val b = -shrink * shrink
        var before = 0.0
        var value = loudness * shrink * sin(step)
        for (frame in start + 1 until SECONDS * SAMPLE_RATE) {
            add(frame, value)
            val next = a * value + b * before
            before = value
            value = next
        }
    }
}
