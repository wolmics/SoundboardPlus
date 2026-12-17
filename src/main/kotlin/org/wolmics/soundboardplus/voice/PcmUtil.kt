package org.wolmics.soundboardplus.voice

import kotlin.math.floor


class Resampler(inputRate: Int, outputRate: Int) {

    private val step = inputRate.toDouble() / outputRate

    // Positions are relative to a virtual buffer whose index 0 is the previous chunk's last sample
    // and whose indices 1..n are the current chunk.
    private var pos = 0.0
    private var prev: Short = 0

    fun reset() {
        pos = 0.0
        prev = 0
    }

    // How many input samples need to produce exactly the output samples.
    fun inputFor(outCount: Int): Int = floor(pos + (outCount - 1) * step).toInt() + 1

    fun process(input: ShortArray): ShortArray {
        val n = input.size
        if (n == 0) return input

        val out = ShortArray((n / step).toInt() + 2)
        var o = 0
        while (true) {
            val p = pos + o * step
            if (p >= n) break
            val idx = p.toInt()
            val a = if (idx == 0) prev.toInt() else input[idx - 1].toInt()
            val b = input[idx].toInt()
            out[o++] = (a + (b - a) * (p - idx)).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        pos = pos + o * step - n
        prev = input[n - 1]
        return if (o == out.size) out else out.copyOf(o)
    }
}

// Resamples interleaved audio with [channels] samples per frame (1 = mono, 2 = stereo).
// Each channel has its own resampler so the channels stay in sync.
class ChannelResampler(inputRate: Int, outputRate: Int, private val channels: Int) {

    private val resamplers = List(channels) { Resampler(inputRate, outputRate) }

    fun reset() = resamplers.forEach { it.reset() }

    // Input frames needed to produce outFrames output frames.
    fun inputFor(outFrames: Int): Int = resamplers[0].inputFor(outFrames)

    fun process(input: ShortArray): ShortArray {
        if (channels == 1) return resamplers[0].process(input)
        val frames = input.size / channels
        if (frames == 0) return ShortArray(0)

        val plane = ShortArray(frames)
        val outPlanes = Array(channels) { ShortArray(0) }
        var outFrames = 0
        for (c in 0 until channels) {
            for (i in 0 until frames) plane[i] = input[i * channels + c]
            val out = resamplers[c].process(plane)
            outPlanes[c] = out
            outFrames = out.size
        }

        val out = ShortArray(outFrames * channels)
        for (i in 0 until outFrames) {
            for (c in 0 until channels) out[i * channels + c] = outPlanes[c][i]
        }
        return out
    }
}

// Changes decoded interleaved PCM to the playback layout: 1 = mono, 2 = stereo.
// frameCount is the number of frames in pcm; trimFrames drops frames from the front.
fun convertChannels(
    pcm: ShortArray,
    sourceChannels: Int,
    outputChannels: Int,
    frameCount: Int,
    trimFrames: Int = 0
): ShortArray {
    val src = sourceChannels.coerceAtLeast(1)
    val first = trimFrames.coerceIn(0, frameCount)
    val frames = frameCount - first
    if (frames <= 0) return ShortArray(0)

    val out = ShortArray(frames * outputChannels)
    if (outputChannels == 1) {
        for (i in 0 until frames) {
            val base = (first + i) * src
            if (src == 1) {
                out[i] = pcm[base]
            } else {
                var sum = 0
                for (c in 0 until src) sum += pcm[base + c]
                out[i] = (sum / src).toShort()
            }
        }
    } else {
        if (src == 1) {
            for (i in 0 until frames) {
                val s = pcm[first + i]
                out[i * 2] = s
                out[i * 2 + 1] = s
            }
        } else {
            for (i in 0 until frames) {
                val base = (first + i) * src
                out[i * 2] = pcm[base]
                out[i * 2 + 1] = pcm[base + 1]
            }
        }
    }
    return out
}
