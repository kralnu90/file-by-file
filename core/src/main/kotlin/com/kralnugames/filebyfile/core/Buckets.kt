package com.kralnugames.filebyfile.core

enum class BucketKind { EXACT, SIMILAR, SCREENSHOTS, VIDEOS, DOWNLOADS, DOCUMENTS, BLURRY, TINY }

/**
 * A pile of files with something in common. [preselect] is what starts ticked; it's empty wherever a person needs to look first.
 */
data class Bucket(
    val id: String, val kind: BucketKind, val title: String, val hint: String, val files: List<FileItem>, val preselect: Set<String> = emptySet(),
    val exact: List<DuplicateGroup> = emptyList(), val similar: List<SimilarGroup> = emptyList(), val emptyText: String = "Nothing here. Lovely.",
) {
    /** What this bucket could give back. For duplicates that's everything minus the copy that stays. */
    val size: Long = files.sumOf { it.size }
}

object Buckets {
    const val TINY_BYTES = 10_000L

    /** [everything]: all-files access is on, so documents come from the whole phone, not just folders picked by hand. */
    fun all(lib: Library, chosen: Map<String, String> = emptyMap(), everything: Boolean = false): List<Bucket> {
        val ok = lib.files.filter { lib.isSortable(it) }
        val exact = Duplicates.exact(lib, chosen); val extras = exact.flatMap { it.extras }
        val similar = Duplicates.similar(lib)
        // Files left alone for being new weren't looked at here, so an empty bucket mustn't speak for them.
        val older = if (leftOut(lib) == 0) "" else " older than ${lib.rules.recentDays} days"
        val shots = ok.filter { it.isScreenshot }
        fun age(f: FileItem) = lib.now - f.date
        val videos = ok.filter { it.type == FileType.VIDEO }
        val out = listOf(
            Bucket("exact", BucketKind.EXACT, "Exact duplicates", "Identical copies. One of each always stays.", extras, extras.filter { !it.mayBelongToAnApp }.mapTo(HashSet()) { it.id }, exact = exact, emptyText = if (older.isEmpty()) "No exact duplicates found." else "No exact duplicates among files$older."),
            Bucket("similar", BucketKind.SIMILAR, "Photos that look similar", "Not identical, so have a look before choosing.", similar.flatMap { it.files }, similar = similar, emptyText = if (older.isEmpty()) "No lookalikes found." else "No lookalikes among photos$older."),
            Bucket("shots-old", BucketKind.SCREENSHOTS, "Screenshots older than a year", "Mostly forgotten.", shots.filter { age(it) >= 365 * DAY_MS }, emptyText = "No old screenshots. Tidy!"),
            Bucket("shots-mid", BucketKind.SCREENSHOTS, "Screenshots, 6 to 12 months old", "Probably done with.", shots.filter { age(it) in 182 * DAY_MS until 365 * DAY_MS }, emptyText = "None from that stretch."),
            Bucket("shots-new", BucketKind.SCREENSHOTS, "Screenshots from the last 6 months", "You might still want some of these.", shots.filter { age(it) < 182 * DAY_MS }, emptyText = "None waiting."),
            Bucket("video-huge", BucketKind.VIDEOS, "Videos over 500 MB", "The boulders.", videos.filter { it.size >= 500 * MB }, emptyText = "No boulders on this floor."),
            Bucket("video-big", BucketKind.VIDEOS, "Videos, 100 to 500 MB", "Chunky ones.", videos.filter { it.size in 100 * MB until 500 * MB }, emptyText = "No chunky videos."),
            Bucket("downloads", BucketKind.DOWNLOADS, "Old downloads", "Not touched for ${months(lib.rules.oldDays)}.", ok.filter { it.category == Category.DOWNLOADS && lib.isOld(it) }, emptyText = "No old downloads that File by File can see."),
            Bucket("documents", BucketKind.DOCUMENTS, "Old documents", if (everything) "PDFs and other documents outside Download, not touched for ${months(lib.rules.oldDays)}." else "In folders you've shared, not touched for ${months(lib.rules.oldDays)}.", ok.filter { it.category == Category.DOCUMENTS && lib.isOld(it) }, emptyText = if (everything) "No old documents outside Download." else "Nothing old in the folders you've shared."),
            Bucket("blurry", BucketKind.BLURRY, "Photos that might be blurry", "A guess, not a fact. Look before you bin.", ok.filter { it.type == FileType.IMAGE && !it.isScreenshot && (lib.analysis[it.id]?.sharpness ?: Double.MAX_VALUE) < Sharpness.MIGHT_BE_BLURRY }, emptyText = "Nothing looks blurry."),
            Bucket("tiny", BucketKind.TINY, "Empty and tiny files", "Under 10 KB. They free almost nothing, but they're clutter.", ok.filter { it.size < TINY_BYTES }, emptyText = "No crumbs."),
        )
        return out.map { b -> if (b.kind == BucketKind.EXACT || b.kind == BucketKind.SIMILAR) b else b.copy(files = b.files.sortedByDescending { it.size }) }.sortedByDescending { it.size }
    }

    /** How many files are missing from every bucket only because they're new. */
    fun leftOut(lib: Library) = lib.files.count { lib.isRecent(it) && lib.isSortable(it, true) }

    fun months(days: Int): String { val m = Math.round(days / 30.4).toInt(); return if (m % 12 == 0) Fmt.count(m / 12, "year") else Fmt.count(m, "month") }
}
