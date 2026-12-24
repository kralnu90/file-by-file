package com.kralnugames.filebyfile.core

import java.util.Locale

object Fmt {
    /** Same units Android's own storage screen uses: 1 GB is 1,000,000,000 bytes. */
    fun size(bytes: Long): String {
        fun one(v: Double, u: String) = if (v >= 99.95) "${Math.round(v)} $u" else "${String.format(Locale.UK, "%.1f", v).removeSuffix(".0")} $u"
        return when {
            bytes < 1000 -> if (bytes == 1L) "1 byte" else "$bytes bytes"
            bytes < 999_500 -> "${Math.round(bytes / 1000.0)} KB"
            bytes < 999_950_000 -> one(bytes / 1e6, "MB")
            else -> one(bytes / 1e9, "GB")
        }
    }

    /** One decimal under 10%, whole numbers above. Never rounds something real down to 0 or something incomplete up to 100. */
    fun pct(part: Long, whole: Long): String {
        if (whole <= 0 || part <= 0) return "0%"
        val p = part * 100.0 / whole
        return when {
            part >= whole -> "100%"
            p < 0.1 -> "under 0.1%"
            p < 9.95 -> String.format(Locale.UK, "%.1f", p).removeSuffix(".0") + "%"
            p > 99 -> "99%"
            else -> "${Math.round(p)}%"
        }
    }

    /** Tenths of a percent for each part, nudged so they add up to exactly 100.0. */
    fun shares(parts: List<Long>): List<Int> {
        val total = parts.sum(); if (total <= 0) return parts.map { 0 }
        val exact = parts.map { it * 1000.0 / total }; val out = exact.map { it.toInt() }.toMutableList()
        exact.indices.sortedByDescending { exact[it] - out[it] }.take(1000 - out.sum()).forEach { out[it]++ }
        return out
    }
    fun tenths(t: Int, real: Long) = if (t == 0 && real > 0) "under 0.1%" else "${t / 10}.${t % 10}%"
    fun count(n: Int, one: String = "file", many: String = one + "s") = "${String.format(Locale.UK, "%,d", n)} ${if (n == 1) one else many}"
}
