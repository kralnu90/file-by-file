package com.kralnugames.filebyfile.core

import kotlin.math.ceil

enum class Mode(val label: String) { QUICK("Quick Tidy"), BIG("Big Mess") }

enum class Wave(val label: String) {
    MIX("A bit of everything"), DUPLICATES("the exact duplicates"), SCREENSHOTS("screenshots"), DOWNLOADS("old downloads and documents"),
    VIDEOS("the big videos"), REST("everything else, oldest first")
}

/** One thing on the floor: a file, or a stack of identical copies. [slot] is its place on the rug, -1 while it's still buried. */
data class Tile(val seq: Int, val wave: Wave, val ids: List<String>, val keeper: String? = null, val slot: Int = -1) {
    val isStack get() = ids.size > 1
    val badge get() = ids.size
}

object Floor {
    const val SLOTS = 54
    const val MAX_VISIBLE = 50
    const val QUICK_SIZE = 50
    private const val MIN_VISIBLE = 10

    /** The rug shows through more and more as a wave empties, however many files are waiting underneath. */
    fun target(open: Int, total: Int): Int = if (total <= 0) 0 else minOf(open, maxOf(MIN_VISIBLE, ceil(MAX_VISIBLE.toDouble() * open / total).toInt()), MAX_VISIBLE)

    /** Tile width in dp before the size setting. Log scale: 40 KB is small, 2 GB is a boulder. */
    fun tileDp(bytes: Long): Int {
        val pts = listOf(5.0 to 48, 6.0 to 54, 7.0 to 62, 8.0 to 76, 9.0 to 100, 9.31 to 112)
        val x = Math.log10(maxOf(1L, bytes).toDouble())
        if (x <= pts.first().first) return pts.first().second
        for ((a, b) in pts.zipWithNext()) if (x <= b.first) return Math.round(a.second + (b.second - a.second) * (x - a.first) / (b.first - a.first)).toInt()
        return pts.last().second
    }

    /** Where a slot sits, as fractions of the rug: a loose grid with a fixed wobble, so a saved floor looks the same tomorrow. */
    fun place(slot: Int): Triple<Float, Float, Float> {
        val col = slot % 6; val row = slot / 6
        var h = slot * 7919L + 104729; h = h xor (h shl 13); h = h xor (h ushr 7); h = h xor (h shl 17)
        val a = ((h and 1023) / 1023f) - .5f; val b = ((h ushr 10 and 1023) / 1023f) - .5f; val c = ((h ushr 20 and 1023) / 1023f) - .5f
        return Triple((col + .5f + a * .34f) / 6f, (row + .5f + b * .34f) / 9f, c * 16f)
    }
}

/**
 * A tidy in progress. Which tiles are finished is always worked out from the decisions themselves, so resuming, undoing and
 * sorting the same file from a bucket can't disagree with the floor.
 */
class Session(val id: Long, val mode: Mode, val started: Long, tiles: List<Tile>, val includeRecent: Boolean = false) {
    var tiles: List<Tile> = tiles; private set
    val waves: List<Wave> = tiles.map { it.wave }.distinct().sorted()

    /** The files in a tile that still need a decision. */
    fun openFiles(t: Tile, lib: Library): List<FileItem> = t.ids.mapNotNull { lib.byId[it] }.filter { lib.isUndecided(it) && !lib.isProtected(it) }
    /** Called for every tile after every move, so it makes no lists. */
    fun isOpen(t: Tile, lib: Library): Boolean = t.ids.any { id -> (!t.isStack || id != t.keeper) && lib.byId[id]?.let { lib.isUndecided(it) && !lib.isProtected(it) } == true }

    /** Everything the floor needs to know, from one look at the tiles. Looking again costs nothing until a tile or a decision changes. */
    class View(internal val tiles: List<Tile>, internal val lib: Library, val open: List<Tile>) {
        val wave = open.firstOrNull()?.wave
        val inWave = open.count { it.wave == wave }
        val onFloor = open.filter { it.wave == wave && it.slot >= 0 }
        val progress = if (tiles.isEmpty() || open.isEmpty()) 100 else minOf(99, (tiles.size - open.size) * 100 / tiles.size)
    }
    @Volatile private var last: View? = null
    fun view(lib: Library): View = last?.takeIf { it.lib === lib && it.tiles === tiles } ?: View(tiles, lib, tiles.filter { isOpen(it, lib) }).also { last = it }
    fun open(lib: Library) = view(lib).open
    fun wave(lib: Library): Wave? = view(lib).wave
    fun progress(lib: Library): Int = view(lib).progress

    /** Tiles on the rug now. Digs up buried ones when there's room; returns the ones that moved so they can be saved. */
    fun settle(lib: Library): List<Tile> {
        val wave = wave(lib) ?: return emptyList()
        val total = tiles.count { it.wave == wave }; val open = view(lib).open.filter { it.wave == wave }
        val shown = open.filter { it.slot >= 0 }; val used = shown.mapTo(HashSet()) { it.slot }
        val moved = ArrayList<Tile>()
        // Undo can bring back a tile whose place has been taken; it gets the nearest free one.
        shown.groupBy { it.slot }.values.filter { it.size > 1 }.flatMap { it.drop(1) }.forEach { t -> free(used, t.slot)?.let { used += it; moved += t.copy(slot = it) } }
        val need = Floor.target(open.size, total) - shown.size
        if (need > 0) open.filter { it.slot < 0 }.take(need).forEach { t -> free(used, (t.seq * 31 + 17) % Floor.SLOTS)?.let { used += it; moved += t.copy(slot = it) } }
        if (moved.isNotEmpty()) { val m = moved.associateBy { it.seq }; tiles = tiles.map { m[it.seq] ?: it } }
        return moved
    }
    fun onFloor(lib: Library): List<Tile> = view(lib).onFloor

    /**
     * What putting this tile in a pile means. Binning a stack keeps one copy; if the copy meant to stay has gone since the
     * floor was laid, nothing in the stack is binned.
     */
    fun wishes(t: Tile, pile: Pile, lib: Library): Map<FileItem, Pile?> {
        val open = openFiles(t, lib)
        if (!t.isStack || pile != Pile.BIN) return open.associateWith { pile }
        val keeper = t.keeper?.let { lib.byId[it] }?.takeIf { lib.pileOf(it.id) != Pile.BIN } ?: return emptyMap()
        return open.associateWith { if (it.id == keeper.id) Pile.KEEP else Pile.BIN }
    }
    fun rekeep(seq: Int, keeper: String): Tile? { val t = tiles.find { it.seq == seq && keeper in it.ids }?.copy(keeper = keeper) ?: return null; tiles = tiles.map { if (it.seq == seq) t else it }; return t }

    companion object {
        private fun free(used: Set<Int>, from: Int) = (0 until Floor.SLOTS).map { (from + it) % Floor.SLOTS }.firstOrNull { it !in used }
    }
}

object Planner {
    private fun stack(g: DuplicateGroup, seq: Int, wave: Wave) = Tile(seq, wave, listOf(g.keeper.id) + g.extras.map { it.id }, g.keeper.id)

    /** About fifty decisions picked for impact and variety. If there aren't fifty worth making, it's a shorter tidy. */
    fun quick(lib: Library, chosen: Map<String, String> = emptyMap(), size: Int = Floor.QUICK_SIZE): List<Tile> {
        val used = HashSet<String>(); val picks = ArrayList<Tile>()
        fun add(l: List<FileItem>, n: Int) = l.asSequence().filter { it.id !in used }.take(minOf(n, size - picks.size).coerceAtLeast(0)).toList().forEach { used += it.id; picks += Tile(0, Wave.MIX, listOf(it.id)) }
        val exact = Duplicates.exact(lib, chosen)
        val stacked = exact.flatMapTo(HashSet()) { g -> g.files.map { it.id } }
        exact.take(minOf(size, 12)).forEach { g -> used += g.files.map { it.id }; picks += stack(g, 0, Wave.MIX) }
        // Files in other duplicate groups wait for their stack; the odd copy on its own would hide that it's a copy.
        val ok = lib.files.filter { lib.isSortable(it) && it.id !in stacked }
        add(ok.filter { lib.decisions[it.id]?.pile == Pile.LATER }.sortedBy { lib.decisions.getValue(it.id).at }, 8)
        add(ok.filter { it.type == FileType.VIDEO && it.size >= 100 * MB }.sortedByDescending { it.size }, 2)
        add(ok.filter { it.isScreenshot }.sortedBy { it.date }, 14)
        add(ok.filter { (it.category == Category.DOWNLOADS || it.category == Category.DOCUMENTS) && lib.isOld(it) }.sortedByDescending { it.size }, 12)
        add(ok.filter { lib.isOld(it) && it.type != FileType.VIDEO }.sortedByDescending { it.size }, size)
        add(ok.filter { it.type != FileType.VIDEO || it.size < 100 * MB }.sortedByDescending { it.size }, size)
        return picks.shuffled(java.util.Random(lib.session * 31 + 7)).mapIndexed { i, t -> t.copy(seq = i) }
    }

    /** Every eligible file exactly once, in waves. */
    fun big(lib: Library, chosen: Map<String, String> = emptyMap(), includeRecent: Boolean = false): List<Tile> {
        val exact = Duplicates.exact(lib, chosen, includeRecent)
        val used = exact.flatMapTo(HashSet()) { g -> g.extras.map { it.id } + g.keeper.id }
        val out = exact.mapTo(ArrayList()) { stack(it, 0, Wave.DUPLICATES) }
        fun wave(w: Wave, l: List<FileItem>) = l.filter { used.add(it.id) }.forEach { out += Tile(0, w, listOf(it.id)) }
        val ok = lib.files.filter { lib.isSortable(it, includeRecent) }.sortedBy { it.date }
        wave(Wave.SCREENSHOTS, ok.filter { it.isScreenshot })
        wave(Wave.DOWNLOADS, ok.filter { (it.category == Category.DOWNLOADS || it.category == Category.DOCUMENTS) && lib.isOld(it) })
        wave(Wave.VIDEOS, ok.filter { it.type == FileType.VIDEO && it.size >= 100 * MB }.sortedByDescending { it.size })
        wave(Wave.REST, ok)
        return out.mapIndexed { i, t -> t.copy(seq = i) }
    }
}
