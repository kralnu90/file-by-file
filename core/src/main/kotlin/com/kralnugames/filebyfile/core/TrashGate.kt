package com.kralnugames.filebyfile.core

/** What the review screen shows. [blocked] must be empty before anything can move. */
data class BinReview(
    val files: List<FileItem>, val media: List<FileItem>, val permanent: List<FileItem>,
    val blocked: List<FileItem>, val recent: List<FileItem>, val lastCopies: List<FileItem>, val largest: List<FileItem>,
) {
    val size get() = files.sumOf { it.size }
    val ids get() = files.mapTo(HashSet()) { it.id }
}

/**
 * Permission to move files. It can only be made by [TrashGate], and the code that talks to Android accepts nothing else,
 * so there is no way to trash a file that skipped the review.
 */
class TrashPlan internal constructor(val files: List<FileItem>, val permanent: Boolean) {
    /** Android passes the list between apps in one parcel with a size limit, so very large bins need more than one confirmation. */
    val batches: List<List<FileItem>> get() = files.chunked(BATCH)
    companion object { const val BATCH = 1000 }
}

sealed interface Approval {
    data class Go(val plan: TrashPlan, val held: List<Held>) : Approval
    data class No(val why: String) : Approval
}
data class Held(val file: FileItem, val why: String)

object TrashGate {
    fun review(lib: Library): BinReview {
        val bin = lib.bin.sortedByDescending { it.size }; val binIds = bin.mapTo(HashSet()) { it.id }
        val copies = lib.files.filter { lib.analysis[it.id]?.sha256 != null }.groupBy { lib.analysis[it.id]!!.sha256 to it.size }
        val last = copies.values.filter { g -> g.size > 1 && g.all { it.id in binIds } }.flatten()
        return BinReview(bin, bin.filter { it.source == Source.MEDIA }, bin.filter { it.source == Source.DOC },
            bin.filter { lib.isProtected(it) }, bin.filter { lib.isRecent(it) }, last, bin.take(3))
    }

    /**
     * The one door to the trash.
     * [shown] is exactly what was on the review screen, [lib] is the state now, and [fresh] asks Android about a file this second.
     * Files that changed, vanished or became favourites since the scan are held back. So is a duplicate whose surviving copy has gone.
     */
    fun approve(shown: BinReview, lib: Library, permanent: Boolean, understoodPermanent: Boolean, fresh: (FileItem) -> FileItem?): Approval {
        val now = review(lib)
        if (now.ids != shown.ids) return Approval.No("The bin changed while you were looking. Have another look first.")
        if (now.blocked.isNotEmpty()) return Approval.No("${Fmt.count(now.blocked.size, "protected file")} in the bin. Take ${if (now.blocked.size == 1) "it" else "them"} out or unprotect first.")
        if (permanent && !understoodPermanent) return Approval.No("These would be deleted for good, so they need their own yes.")
        val wanted = if (permanent) now.permanent else now.media
        if (wanted.isEmpty()) return Approval.No("There's nothing to move.")
        val binIds = now.ids; val held = ArrayList<Held>()
        val bySha = lib.files.filter { lib.analysis[it.id]?.sha256 != null }.groupBy { lib.analysis[it.id]!!.sha256 to it.size }
        val alive = HashMap<String, Boolean>()
        fun stillThere(f: FileItem) = alive.getOrPut(f.id) { fresh(f)?.stamp == f.stamp }
        val go = wanted.filter { f ->
            val live = fresh(f)
            val survivors = lib.analysis[f.id]?.sha256?.let { bySha[it to f.size] }.orEmpty().filter { it.id !in binIds }
            val why = when {
                live == null -> "It's already gone, or File by File can't see it any more."
                live.stamp != f.stamp -> "It changed since the last scan, so it was left alone."
                live.favourite && f.id !in lib.unprotectedFavourites -> "It's a favourite now, so it was left alone."
                survivors.isNotEmpty() && survivors.none { stillThere(it) } -> "The copy you were keeping has gone, so this one was left alone."
                else -> null
            }
            if (why != null) held += Held(f, why); why == null
        }
        return if (go.isEmpty()) Approval.No(held.firstOrNull()?.why ?: "There's nothing to move.") else Approval.Go(TrashPlan(go, permanent), held)
    }
}
