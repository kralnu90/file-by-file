package com.kralnugames.filebyfile.core

import kotlin.math.abs

/**
 * A 128-bit "what does it look like" fingerprint: 64 bits comparing neighbours across, 64 comparing neighbours down,
 * plus the average colour. Survives resizing, recompressing and light edits.
 */
data class LookHash(val across: Long, val down: Long, val rgb: Int, val detail: Int) {
    fun distance(o: LookHash) = java.lang.Long.bitCount(across xor o.across) + java.lang.Long.bitCount(down xor o.down)
    fun colourGap(o: LookHash) = maxOf(abs((rgb shr 16 and 255) - (o.rgb shr 16 and 255)), abs((rgb shr 8 and 255) - (o.rgb shr 8 and 255)), abs((rgb and 255) - (o.rgb and 255)))
    /** Near-blank pictures (a black frame, a white page) all look alike, so they're never matched. */
    val usable get() = detail >= MIN_DETAIL

    companion object {
        const val MIN_DETAIL = 12
        const val MAX_DISTANCE = 12
        const val MAX_COLOUR_GAP = 28

        /** [px] is ARGB, row by row. */
        fun of(px: IntArray, w: Int, h: Int): LookHash {
            require(w > 0 && h > 0 && px.size >= w * h)
            val g = Array(9) { DoubleArray(9) }
            for (gy in 0 until 9) for (gx in 0 until 9) {
                val x0 = gx * w / 9; val x1 = maxOf(x0 + 1, (gx + 1) * w / 9).coerceAtMost(w)
                val y0 = gy * h / 9; val y1 = maxOf(y0 + 1, (gy + 1) * h / 9).coerceAtMost(h)
                var s = 0.0; var n = 0
                for (y in minOf(y0, h - 1) until y1) for (x in minOf(x0, w - 1) until x1) { s += luma(px[y * w + x]); n++ }
                g[gy][gx] = if (n == 0) 0.0 else s / n
            }
            var a = 0L; var d = 0L; var i = 0
            for (y in 0 until 8) for (x in 0 until 8) { if (g[y][x + 1] > g[y][x]) a = a or (1L shl i); if (g[y + 1][x] > g[y][x]) d = d or (1L shl i); i++ }
            var r = 0L; var gr = 0L; var b = 0L; val n = w * h
            for (k in 0 until n) { val p = px[k]; r += p shr 16 and 255; gr += p shr 8 and 255; b += p and 255 }
            val flat = g.flatMap { it.asList() }
            return LookHash(a, d, ((r / n).toInt() shl 16) or ((gr / n).toInt() shl 8) or (b / n).toInt(), (flat.max() - flat.min()).toInt())
        }

        fun luma(p: Int) = 0.299 * (p shr 16 and 255) + 0.587 * (p shr 8 and 255) + 0.114 * (p and 255)
    }
}

/**
 * How sharp the sharpest part of a picture is. Looking for the best patch, not the average, means a portrait with a soft
 * background or a photo with a lot of sky isn't called blurry.
 */
object Sharpness {
    const val MIGHT_BE_BLURRY = 60.0

    fun of(px: IntArray, w: Int, h: Int, grid: Int = 6): Double {
        if (w < grid * 4 || h < grid * 4) return Double.MAX_VALUE // too small to judge, so don't accuse it
        val g = DoubleArray(w * h) { LookHash.luma(px[it]) }
        var best = 0.0
        for (by in 0 until grid) for (bx in 0 until grid) {
            var s = 0.0; var s2 = 0.0; var n = 0
            for (y in maxOf(1, by * h / grid) until minOf(h - 1, (by + 1) * h / grid)) for (x in maxOf(1, bx * w / grid) until minOf(w - 1, (bx + 1) * w / grid)) {
                val i = y * w + x; val l = 4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w]; s += l; s2 += l * l; n++
            }
            if (n > 0) best = maxOf(best, s2 / n - (s / n) * (s / n))
        }
        return best
    }
}
