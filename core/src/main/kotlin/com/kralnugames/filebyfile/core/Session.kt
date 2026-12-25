package com.kralnugames.filebyfile.core

import kotlin.math.ceil

/** Saved by position, so only ever add to the end. */
enum class Mode(val label: String) { QUICK("Quick Tidy"), BIG("Big Mess"), FOLDER("Folder tidy") }

/** Saved by position, so only ever add to the end. The order they come in is the order of the tiles, not of this list. */
enum class Wave(val label: String) {
    MIX("A bit of everything"), DUPLICATES("the exact duplicates"), SCREENSHOTS("screenshots"), DOWNLOADS("old downloads and documents"),
    VIDEOS("the big videos"), REST("everything else, oldest first"),
    FOLDERS("folders full of small files"), CONTENTS("the rest, biggest first"), OPENED("what was in the folder")
}

/** One thing on the floor: a file, a stack of identical copies, or a crate holding everything in one [folder]. [slot] is its place on the rug, -1 while it's still buried. */
data class Tile(val seq: Int, val wave: Wave, val ids: List<String>, val keeper: String? = null, val slot: Int = -1, val folder: String? = null) {
    val isCrate get() = folder != null
    val isStack get() = !isCrate && ids.size > 1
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
class Session(val id: Long, val mode: Mode, val started: Long, tiles: List<Tile>, val includeRecent: Boolean = false, /** The folders being cleaned, if that's all this tidy is about. */ val scope: List<String> = emptyList()) {
    var tiles: List<Tile> = tiles; private set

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
        if (need > 0) open.filter { it.slot < 0 }.take(need).forEach { t -> free(used, Math.floorMod(t.seq * 31 + 17, Floor.SLOTS))?.let { used += it; moved += t.copy(slot = it) } }
        if (moved.isNotEmpty()) { val m = moved.associateBy { it.seq }; tiles = tiles.map { m[it.seq] ?: it } }
        return moved
    }
    fun onFloor(lib: Library): List<Tile> = view(lib).onFloor

    /**
     * What putting this tile in a pile means. Binning a stack keeps one copy; if the copy meant to stay has gone since the
     * floor was laid, nothing in the stack is binned. A crate with a protected file in it isn't binned at all, unless the person
     * has been shown that and chosen to bin what's [around] it. The protected file stays either way.
     */
    fun wishes(t: Tile, pile: Pile, lib: Library, around: Boolean = false): Map<FileItem, Pile?> {
        if (t.isCrate && pile == Pile.BIN && !around && guarded(t, lib).isNotEmpty()) return emptyMap()
        val open = openFiles(t, lib)
        if (!t.isStack || pile != Pile.BIN) return open.associateWith { pile }
        val keeper = t.keeper?.let { lib.byId[it] }?.takeIf { lib.pileOf(it.id) != Pile.BIN } ?: return emptyMap()
        return open.associateWith { if (it.id == keeper.id) Pile.KEEP else Pile.BIN }
    }
    /** Protected files in a crate's folder. */
    fun guarded(t: Tile, lib: Library): List<FileItem> = t.folder?.let { d -> lib.files.filter { lib.isProtected(it) && Folders.holds(d, it) } }.orEmpty()
    /** Takes a crate off the floor and tips out what's still undecided in it. Returns the new tiles, which come before everything else. */
    fun open(seq: Int, lib: Library, rule: CrateRule): List<Tile> {
        val t = tiles.find { it.seq == seq && it.isCrate } ?: return emptyList(); val out = Planner.unpack(t, openFiles(t, lib), rule)
        val first = tiles.minOf { it.seq } - out.size; val new = out.mapIndexed { i, x -> x.copy(seq = first + i) }
        tiles = new + tiles.filter { it.seq != seq }; return new
    }
    fun drop(seq: Int) { tiles = tiles.filter { it.seq != seq } }
    fun rekeep(seq: Int, keeper: String): Tile? { val t = tiles.find { it.seq == seq && keeper in it.ids }?.copy(keeper = keeper) ?: return null; tiles = tiles.map { if (it.seq == seq) t else it }; return t }

    companion object {
        private fun free(used: Set<Int>, from: Int) = (0 until Floor.SLOTS).map { (from + it) % Floor.SLOTS }.firstOrNull { it !in used }
    }
}

object Planner {
    private fun stack(g: DuplicateGroup, wave: Wave) = Tile(0, wave, listOf(g.keeper.id) + g.extras.map { it.id }, g.keeper.id)
    private fun crates(m: Map<String, List<FileItem>>, wave: Wave) = m.entries.sortedByDescending { it.value.size }.map { (d, l) -> Tile(0, wave, l.map { it.id }, folder = d) }
    private fun List<Tile>.numbered() = mapIndexed { i, t -> t.copy(seq = i) }

    /** Of about fifty tiles, at most this many may be files or stacks that give back less than [CrateRule.SMALL]. */
    const val QUICK_SMALL = 5
    const val QUICK_CRATES = 3

    /**
     * About fifty decisions picked for impact and variety. If there aren't fifty worth making, it's a shorter tidy, not one padded out with crumbs.
     * Folders full of small files are one crate each, and their files never turn up on their own.
     */
    fun quick(lib: Library, chosen: Map<String, String> = emptyMap(), size: Int = Floor.QUICK_SIZE, rule: CrateRule = CrateRule()): List<Tile> {
        val used = HashSet<String>(); val picks = ArrayList<Tile>()
        fun add(l: List<FileItem>, n: Int) = l.asSequence().filter { it.id !in used }.take(minOf(n, size - picks.size).coerceAtLeast(0)).toList().forEach { used += it.id; picks += Tile(0, Wave.MIX, listOf(it.id)) }
        fun add(g: DuplicateGroup) { used += g.files.map { it.id }; picks += stack(g, Wave.MIX) }
        val sortable = lib.files.filter { lib.isSortable(it) }; val crated = Crates.find(sortable, rule); val inside = crated.values.flatMapTo(HashSet()) { l -> l.map { it.id } }
        // A folder with something new in it is probably still in use, so it isn't suggested. Its small files still don't get to fill the floor.
        val busy = if (crated.isEmpty()) null else Folders(lib.files.filter { lib.isRecent(it) })
        picks += crates(crated.filter { busy!![it.key] == null }, Wave.MIX).take(minOf(size, QUICK_CRATES))
        val (worth, crumbs) = Duplicates.exact(lib.only { it.id !in inside }, chosen).let { all -> all.partition { it.reclaimable >= CrateRule.SMALL } }
        worth.take(minOf(size - picks.size, 12)).forEach(::add)
        // Files in other duplicate groups wait for their stack; the odd copy on its own would hide that it's a copy.
        val stacked = (worth + crumbs).flatMapTo(HashSet()) { g -> g.files.map { it.id } }
        val rest = sortable.filter { it.id !in stacked && it.id !in inside }
        add(rest.filter { lib.decisions[it.id]?.pile == Pile.LATER }.sortedBy { lib.decisions.getValue(it.id).at }, 8)
        val (ok, small) = rest.partition { it.size >= CrateRule.SMALL }
        add(ok.filter { it.type == FileType.VIDEO && it.size >= 100 * MB }.sortedByDescending { it.size }, 2)
        add(ok.filter { it.isScreenshot }.sortedBy { it.date }, 14)
        add(ok.filter { (it.category == Category.DOWNLOADS || it.category == Category.DOCUMENTS) && lib.isOld(it) }.sortedByDescending { it.size }, 12)
        add(ok.filter { lib.isOld(it) && it.type != FileType.VIDEO }.sortedByDescending { it.size }, size)
        add(ok.filter { it.type != FileType.VIDEO || it.size < 100 * MB }.sortedByDescending { it.size }, size)
        val few = minOf(QUICK_SMALL, size - picks.size); crumbs.take(minOf(few, 2)).forEach(::add); add(small.sortedByDescending { it.size }, few - minOf(few, 2, crumbs.size))
        return picks.shuffled(java.util.Random(lib.session * 31 + 7)).numbered()
    }

    /** Every eligible file exactly once, in waves. */
    fun big(lib: Library, chosen: Map<String, String> = emptyMap(), includeRecent: Boolean = false, rule: CrateRule = CrateRule()): List<Tile> {
        val all = lib.files.filter { lib.isSortable(it, includeRecent) }; val crated = Crates.find(all, rule); val used = crated.values.flatMapTo(HashSet()) { l -> l.map { it.id } }
        val exact = Duplicates.exact(if (used.isEmpty()) lib else lib.only { it.id !in used }, chosen, includeRecent)
        exact.forEach { g -> used += g.extras.map { it.id }; used += g.keeper.id }
        val out = ArrayList(crates(crated, Wave.FOLDERS)); exact.mapTo(out) { stack(it, Wave.DUPLICATES) }
        fun wave(w: Wave, l: List<FileItem>) = l.filter { used.add(it.id) }.forEach { out += Tile(0, w, listOf(it.id)) }
        val ok = all.sortedBy { it.date }
        wave(Wave.SCREENSHOTS, ok.filter { it.isScreenshot })
        wave(Wave.DOWNLOADS, ok.filter { (it.category == Category.DOWNLOADS || it.category == Category.DOCUMENTS) && lib.isOld(it) })
        wave(Wave.VIDEOS, ok.filter { it.type == FileType.VIDEO && it.size >= 100 * MB }.sortedByDescending { it.size })
        wave(Wave.REST, ok)
        return out.numbered()
    }

    /**
     * Everything in the chosen folders and nothing from anywhere else, new files included, because the person pointed at them.
     * Protected files are still left out. Copies are only matched with each other inside the folders, so a stack can't reach outside them.
     */
    fun folder(lib: Library, paths: List<String>, chosen: Map<String, String> = emptyMap(), rule: CrateRule = CrateRule()): List<Tile> {
        val roots = Folders.outermost(paths); val here = Folders.files(roots, lib.files).mapTo(HashSet()) { it.id }; val all = lib.files.filter { it.id in here && lib.isSortable(it, true) }
        val crated = LinkedHashMap<String, List<FileItem>>(); roots.filter { it.isNotEmpty() }.forEach { p -> crated += Crates.find(all.filter { Folders.holds(p, it) }, rule, p) }
        val used = crated.values.flatMapTo(HashSet()) { l -> l.map { it.id } }
        val exact = Duplicates.exact(lib.only { it.id in here && it.id !in used }, chosen, true); exact.forEach { g -> used += g.extras.map { it.id }; used += g.keeper.id }
        return (crates(crated, Wave.FOLDERS) + exact.map { stack(it, Wave.DUPLICATES) } + all.filter { it.id !in used }.sortedByDescending { it.size }.map { Tile(0, Wave.CONTENTS, listOf(it.id)) }).numbered()
    }

    /** What comes out of an opened crate: smaller crates if there are folders inside big enough, then single files, biggest first. */
    fun unpack(t: Tile, files: List<FileItem>, rule: CrateRule): List<Tile> {
        val crated = Crates.find(files, rule, t.folder!!, open = true); val used = crated.values.flatMapTo(HashSet()) { l -> l.map { it.id } }
        return crates(crated, Wave.OPENED) + files.filter { it.id !in used }.sortedByDescending { it.size }.map { Tile(0, Wave.OPENED, listOf(it.id)) }
    }
}
