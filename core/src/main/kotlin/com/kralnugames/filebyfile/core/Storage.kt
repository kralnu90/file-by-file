package com.kralnugames.filebyfile.core

data class StorageTotals(val total: Long, val free: Long) { val used: Long get() = (total - free).coerceAtLeast(0) }

/** One line of a breakdown. [category] is null for "not visible to File by File". */
data class Share(val label: String, val size: Long, val count: Int, val tenths: Int, val category: Category? = null)

object Breakdown {
    const val NOT_VISIBLE = "Not visible to File by File"

    /** Every category plus what the app can't see. Sizes add up to used space; percentages add up to 100.0. */
    fun categories(files: List<FileItem>, totals: StorageTotals): List<Share> {
        val by = files.groupBy { it.category }
        val seen = files.sumOf { it.size }
        val rows = Category.entries.map { c -> Triple(c.label, by[c].orEmpty(), c) }
        val hidden = (totals.used - seen).coerceAtLeast(0)
        val t = Fmt.shares(rows.map { r -> r.second.sumOf { it.size } } + hidden)
        return rows.mapIndexed { i, r -> Share(r.first, r.second.sumOf { it.size }, r.second.size, t[i], r.third) } +
            Share(NOT_VISIBLE, hidden, 0, t.last())
    }

    /** Friendly folder name: the places people know, otherwise the first two levels. */
    fun folderLabel(f: FileItem): String {
        val p = f.folder.split('/').filter { it.isNotEmpty() }
        return when {
            p.any { it.startsWith("WhatsApp", true) || it.equals("com.whatsapp", true) } -> "WhatsApp"
            p.any { it.startsWith("Telegram", true) || it.startsWith("org.telegram", true) } -> "Telegram"
            f.isScreenshot && p.any { it.startsWith("screenshot", true) } -> "Screenshots"
            p.isEmpty() -> "Main storage"
            else -> p.take(2).joinToString("/")
        }
    }

    fun folders(files: List<FileItem>, totals: StorageTotals): List<Share> =
        files.groupBy { folderLabel(it) }.map { (k, v) ->
            val s = v.sumOf { it.size }
            Share(k, s, v.size, if (totals.used > 0) (s * 1000 / totals.used).toInt().coerceAtMost(1000) else 0)
        }.sortedByDescending { it.size }
}
