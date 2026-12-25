package com.kralnugames.filebyfile.core

enum class KeepReason(val text: String) {
    PROTECTED("Keeping your protected copy."), FAVOURITE("Keeping your favourite."), CHOSEN("Keeping the one you chose."),
    KEPT("Keeping the one you already kept."), SHARPEST("Keeping the biggest picture."), CAMERA("Keeping the camera original."),
    EARLIEST("Keeping the earliest copy."), ONLY("Keeping one copy.")
}

/** Files with identical contents. [extras] are the ones that may be suggested for the bin. */
data class DuplicateGroup(val sha256: String, val files: List<FileItem>, val keeper: FileItem, val reason: KeepReason, val extras: List<FileItem>) {
    val reclaimable: Long get() = extras.sumOf { it.size }
}

data class SimilarGroup(val files: List<FileItem>) { val size: Long get() = files.sumOf { it.size } }

object Duplicates {
    /**
     * Whether any file still has to be read. Most files of equal size turn out to differ at the ends, so they never need a full read:
     * they are finished, not waiting. [quick] is what's known of a file's ends, [sha] of all of it.
     */
    fun stillToRead(files: List<FileItem>, quick: (FileItem) -> String?, sha: (FileItem) -> String?): Boolean {
        val pool = hashCandidates(files).map { Triple(it, quick(it), sha(it)) }
        return pool.any { it.second == null && it.third == null } || pool.filter { it.second != null && it.second != "unreadable" }.groupBy { it.first.size to it.second }.values.any { g -> g.size > 1 && g.any { it.third == null } }
    }
    /** Only files that share an exact size with another file need reading. Empty files are junk, not duplicates. */
    fun hashCandidates(files: List<FileItem>): List<FileItem> =
        files.filter { it.size > 0 && it.key != null }.groupBy { it.size }.values.filter { it.size > 1 }.flatten()

    /**
     * Exact groups. Files already in the bin don't count as copies: a bin-bound file can't be the reason another one is safe to lose.
     * [chosen] maps a group's hash to the copy the player picked.
     */
    fun exact(lib: Library, chosen: Map<String, String> = emptyMap(), includeRecent: Boolean = false): List<DuplicateGroup> =
        hashCandidates(lib.files).filter { lib.pileOf(it.id) != Pile.BIN }
            .mapNotNull { f -> lib.analysis[f.id]?.sha256?.let { (it to f.size) to f } }
            .groupBy({ it.first }, { it.second }).filter { it.value.size > 1 }
            .mapNotNull { (k, v) ->
                val (keep, why) = pickKeeper(v, lib, chosen[k.first])
                val extras = v.filter { it.id != keep.id && lib.isSortable(it, includeRecent) }
                if (extras.isEmpty()) null else DuplicateGroup(k.first, listOf(keep) + v.filter { it.id != keep.id }.sortedBy { it.date }, keep, why, extras)
            }.sortedByDescending { it.reclaimable }

    fun pickKeeper(copies: List<FileItem>, lib: Library, chosen: String? = null): Pair<FileItem, KeepReason> {
        copies.find { it.id == chosen }?.let { return it to KeepReason.CHOSEN }
        val best = copies.sortedWith(
            compareByDescending<FileItem> { it.favourite }.thenByDescending { lib.isProtected(it) }.thenByDescending { lib.pileOf(it.id) == Pile.KEEP }
                .thenByDescending { it.pixels }.thenByDescending { it.isCameraOriginal }.thenBy { it.date }.thenBy { it.added }.thenBy { it.id }
        ).first()
        val rest = copies - best
        val why = when {
            best.favourite -> KeepReason.FAVOURITE
            lib.isProtected(best) -> KeepReason.PROTECTED
            lib.pileOf(best.id) == Pile.KEEP -> KeepReason.KEPT
            rest.any { it.pixels > 0 } && rest.all { it.pixels < best.pixels } -> KeepReason.SHARPEST
            best.isCameraOriginal && rest.none { it.isCameraOriginal } -> KeepReason.CAMERA
            rest.all { it.date > best.date } -> KeepReason.EARLIEST
            else -> KeepReason.ONLY
        }
        return best to why
    }

    /**
     * Photos that look alike. Every member is compared with the group's first photo, not chained friend-of-a-friend, so a long
     * burst can't drift into unrelated pictures. Identical copies are left to [exact]; screenshots are skipped because
     * different chats look the same to a fingerprint.
     */
    fun similar(lib: Library): List<SimilarGroup> {
        val seenSha = HashSet<String>()
        val pool = lib.files.filter { it.type == FileType.IMAGE && !it.isScreenshot && it.key != null && lib.isSortable(it) }
            .filter { lib.analysis[it.id]?.look?.usable == true }
            .sortedWith(compareByDescending<FileItem> { it.isCameraOriginal }.thenBy { it.date }.thenBy { it.id })
            .filter { f -> lib.analysis[f.id]?.sha256?.let { seenSha.add(it) } ?: true }
        fun look(f: FileItem) = lib.analysis.getValue(f.id).look!!
        // 16 bands of 8 bits: two hashes 12 bits apart must agree on at least 4 whole bands, so nothing is missed by only comparing inside bands.
        val bands = HashMap<Int, MutableList<Int>>()
        pool.forEachIndexed { i, f -> bandKeys(look(f)).forEach { bands.getOrPut(it) { ArrayList() }.add(i) } }
        val taken = BooleanArray(pool.size); val stampSeen = IntArray(pool.size) { -1 }; val out = ArrayList<SimilarGroup>()
        for (i in pool.indices) {
            if (taken[i]) continue
            val a = look(pool[i]); val group = ArrayList<FileItem>()
            for (k in bandKeys(a)) for (j in bands.getValue(k)) {
                if (j <= i || taken[j] || stampSeen[j] == i) continue
                stampSeen[j] = i
                val b = look(pool[j])
                if (a.distance(b) <= LookHash.MAX_DISTANCE && a.colourGap(b) <= LookHash.MAX_COLOUR_GAP && sameShape(pool[i], pool[j])) { taken[j] = true; group += pool[j] }
            }
            if (group.isNotEmpty()) { taken[i] = true; out += SimilarGroup((listOf(pool[i]) + group).sortedWith(compareByDescending<FileItem> { it.pixels }.thenByDescending { it.size })) }
        }
        return out.sortedByDescending { it.size }
    }

    private fun bandKeys(h: LookHash) = List(16) { b -> (b shl 8) or ((if (b < 8) h.across ushr (b * 8) else h.down ushr ((b - 8) * 8)).toInt() and 255) }
    private fun sameShape(a: FileItem, b: FileItem): Boolean {
        if (a.pixels == 0L || b.pixels == 0L) return true
        val ra = a.width.toDouble() / a.height; val rb = b.width.toDouble() / b.height
        return maxOf(ra / rb, rb / ra) < 1.12 || maxOf(ra * rb, 1 / (ra * rb)) < 1.12 // the second allows a sideways copy's swapped numbers
    }
}
