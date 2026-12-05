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

fun toMono(pcm: ShortArray, channels: Int, length: Int = pcm.size): ShortArray {
    if (channels == 1) return if (length == pcm.size) pcm else pcm.copyOf(length)
    return ShortArray(length / channels) { i ->
        ((pcm[i * 2].toInt() + pcm[i * 2 + 1].toInt()) / 2).toShort()
    }
}
