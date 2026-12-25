package com.kralnugames.filebyfile.core

import org.junit.Assert.*
import org.junit.Test

class FoldersTest {
    private val NOW = 1_800_000_000_000L
    private fun f(folder: String, name: String, size: Long = 9_000, days: Int = 900, type: FileType = FileType.IMAGE, source: Source = Source.FILE, fav: Boolean = false) =
        FileItem("$folder/$name", source, type, name, folder, size, NOW - days * DAY_MS, favourite = fav, key = PathKey.of("primary", folder, name))
    private fun lib(files: List<FileItem>, sha: Map<String, String> = emptyMap(), dec: Map<String, Decision> = emptyMap(), prot: Set<String> = emptySet(), session: Long = 1) =
        Library(files, sha.mapValues { Analysis(it.value) }, dec, prot, session = session, now = NOW)
    /** A made-up old game: thousands of tiny files, spread over folders in folders. */
    private val game = "Download/Old Monster Game"
    private fun game(n: Int = 3000, days: Int = 900) = (0 until n).map { i -> when (i % 10) { 0 -> f("$game/Audio/SE", "s$i.ogg", 40_000 + i.toLong(), days, FileType.AUDIO); 1 -> f("$game/Data", "d$i.rxdata", 2_000 + i.toLong(), days, FileType.OTHER); else -> f("$game/Graphics/Sprites", "p$i.png", 3_000 + i.toLong(), days) } } + f(game, "Game.exe", 4 * MB, days, FileType.OTHER)
    private fun photos(n: Int) = (0 until n).map { f("DCIM/Camera", "IMG_$it.jpg", 2 * MB + it * 1000, 60 + it, source = Source.MEDIA) }

    @Test fun totalsRollUpAndMatchTheFiles() {
        val fs = game() + photos(40) + f("", "loose.txt", 10) + f("Downloads2", "x.bin", 5); val t = Folders(fs)
        val g = t[game]!!; assertEquals(3001, g.count); assertEquals(1, g.loose); assertEquals(fs.filter { it.folder.startsWith(game) }.sumOf { it.size }, g.size); assertEquals(setOf("$game/Audio", "$game/Data", "$game/Graphics"), g.inside.toSet()); assertEquals("Old Monster Game", g.name)
        assertEquals("80% pictures, 10% other files, 10% audio", g.mix); assertEquals(NOW - 900 * DAY_MS, g.newest); assertEquals(fs.size, t.inside("").sumOf { it.count }); assertEquals(fs.sumOf { it.size }, t.inside("").sumOf { it.size })
        assertEquals("only what lies loose, never the whole phone", 1, t[""]!!.count); assertEquals(listOf("loose.txt"), Folders.files(listOf(""), fs).map { it.name }); assertFalse("a longer name isn't inside", Folders.holds("Download", fs.last())); assertNull(t["nowhere"])
        assertEquals(listOf("A", "A2"), Folders.outermost(listOf("A/b", "A", "A2", "A/b/c", "A"))); assertEquals("Old Monster Game and 1 more", Folders.title(listOf(game, "A")))
    }
    @Test fun aCrateIsTheFolderThatMeansSomething() {
        val g = game(); fun find(l: List<FileItem>, r: CrateRule = CrateRule(), from: String = "", open: Boolean = false) = Crates.find(l, r, from, open).mapValues { it.value.size }
        assertEquals("not all of Download", mapOf(game to 3001), find(g + f("Download", "a.pdf"))); assertEquals("through folders that only hold one folder", mapOf("Games/Old/Big" to 600), find((0..599).map { f("Games/Old/Big", "$it") }))
        assertEquals("opened: the crates inside it", mapOf("$game/Graphics" to 2400), find(g, from = game, open = true)); assertEquals(emptyMap<String, Int>(), find(g, CrateRule(0))); assertEquals(emptyMap<String, Int>(), find(g, CrateRule(5000)))
        assertEquals("asked not to: its insides can still be", mapOf("$game/Graphics/Sprites" to 2400), find(g, CrateRule(skip = setOf(game))))
        assertEquals("exactly 500 isn't over 500", emptyMap<String, Int>(), find((1..500).map { f("X", "$it") })); assertEquals(mapOf("X" to 501), find((1..501).map { f("X", "$it") })); assertEquals("mostly big files", emptyMap<String, Int>(), find((1..600).map { f("X", "$it", if (it % 2 == 0) 200_000 else 10) }))
        for (d in listOf("DCIM/Camera", "DCIM/Holiday", "Pictures/WhatsApp Images", "WhatsApp/Media", "Pictures/Screenshots", "Pictures/Telegram")) assertEquals("people's own pictures: $d", emptyMap<String, Int>(), find((0..900).map { f(d, "$it") }))
    }
    @Test fun everyFileIsInOneTileOnly() {
        val g = game() + photos(80); val sha = g.filter { it.name.startsWith("p") }.associate { it.id to "h${it.size / 2}" } + g.filter { it.name in setOf("IMG_1.jpg", "IMG_2.jpg") }.associate { it.id to "same" }
        // Two photos the same, and hundreds of sprites with copies of themselves in the same folder.
        val fs = g.map { if (it.name == "IMG_2.jpg") it.copy(size = 2 * MB + 1000) else it }; val l = lib(fs, sha)
        for (t in listOf(Planner.big(l, includeRecent = true), Planner.quick(l), Planner.folder(l, listOf(game, "DCIM")))) { val ids = t.flatMap { it.ids }; assertEquals(ids.size, ids.toSet().size); assertEquals(3001, t.single { it.isCrate }.ids.size); assertEquals("no stacks of sprites", 1, t.count { it.isStack }) }
        assertEquals(fs.size, Planner.big(l).sumOf { it.ids.size }); assertEquals(Wave.FOLDERS, Planner.big(l).first().wave)
    }
    /** How v0.4.0 chose, kept here only to show the difference on the same files. */
    private fun quickBefore(lib: Library): List<FileItem> {
        val used = HashSet<String>(); val picks = ArrayList<FileItem>(); fun add(l: List<FileItem>, n: Int) = l.asSequence().filter { it.id !in used }.take(minOf(n, 50 - picks.size).coerceAtLeast(0)).toList().forEach { used += it.id; picks += it }
        val ok = lib.files.filter { lib.isSortable(it) }; add(ok.filter { it.type == FileType.VIDEO && it.size >= 100 * MB }.sortedByDescending { it.size }, 2); add(ok.filter { it.isScreenshot }.sortedBy { it.date }, 14)
        add(ok.filter { (it.category == Category.DOWNLOADS || it.category == Category.DOCUMENTS) && lib.isOld(it) }.sortedByDescending { it.size }, 12); add(ok.filter { lib.isOld(it) && it.type != FileType.VIDEO }.sortedByDescending { it.size }, 50); add(ok.sortedByDescending { it.size }, 50); return picks
    }
    /** What the floor held before this version, and what it holds now, on a phone that's mostly crumbs. */
    @Test fun quickTidyIsAimed() {
        val r = java.util.Random(8); val crumbs = (0 until 9000).map { f("Download/bits${it % 40}", "c$it", 200L + r.nextInt(30_000), 400 + it % 900, FileType.OTHER) }; val shots = (0 until 300).map { f("Pictures/Screenshots", "s$it.png", if (it < 280) 20_000L + it else 600_000L + it, 1500 - it, source = Source.MEDIA) }
        val few = photos(12) + f("Movies", "big.mp4", 900 * MB, 300, FileType.VIDEO, Source.MEDIA); val l = lib(game(6000) + crumbs + shots + few); val t = Planner.quick(l); val singles = t.filter { !it.isCrate }.map { l.byId.getValue(it.ids[0]) }
        println("Quick Tidy on ${l.files.size} files, mostly crumbs: ${t.size} tiles, ${t.count { it.isCrate }} crate of ${t.first { it.isCrate }.ids.size}, ${singles.count { it.size < CrateRule.SMALL }} small files, ${Fmt.size(t.flatMap { it.ids }.sumOf { l.byId.getValue(it).size })} in play. v0.4.0 on the same files: " + quickBefore(l).let { b -> "${b.size} tiles, ${b.count { it.size < CrateRule.SMALL }} small files, ${Fmt.size(b.sumOf { it.size })}" })
        assertEquals(1, t.count { it.isCrate }); assertEquals(Planner.QUICK_SMALL, singles.count { it.size < CrateRule.SMALL }); assertTrue(few.all { f -> singles.any { it.id == f.id } }); assertEquals("the oldest worthwhile screenshots", 20, singles.count { it.isScreenshot && it.size > 500_000 }); assertTrue(t.size in 30..50)
        assertEquals("nothing but crumbs: a very short tidy", Planner.QUICK_SMALL, Planner.quick(lib(crumbs)).size)
        val used = Planner.quick(lib(game() + f(game, "save.rxdata", days = 2) + photos(10))); assertTrue("a game played this week isn't suggested", used.none { it.isCrate }); assertEquals(10, used.size)
        assertTrue(Planner.quick(l, rule = CrateRule(0)).none { it.isCrate })
    }
    @Test fun aChosenFolderIgnoresAgeAndNothingElse() {
        val new = (0 until 30).map { f("Download/New", "n$it", 200_000L + it, 1) }; val fav = f("Download/New", "fav.jpg", 300_000, 1, fav = true); val hand = f("Download/New", "hand.pdf", 300_000, 1); val copy = f("Download/New", "copy", 700_000, 1); val out = f("DCIM/Camera", "orig", 700_000, 500)
        val l = lib(new + fav + hand + copy + out, mapOf(copy.id to "z", out.id to "z"), prot = setOf(hand.id)); assertTrue(Planner.quick(l).none { t -> t.ids.any { it.startsWith("Download/New") } })
        val t = Planner.folder(l, listOf("Download/New")); assertEquals((new + copy).map { it.id }.toSet(), t.flatMap { it.ids }.toSet()); assertTrue("a copy outside is never pulled in", t.none { it.isStack }); assertEquals("biggest first", copy.id, t[0].ids[0])
        assertEquals("two chosen side by side stay two", setOf("Games/A", "Games/B"), Planner.folder(lib((0..1300).map { f(if (it % 2 == 0) "Games/A" else "Games/B", "$it") }), listOf("Games/A", "Games/B")).mapNotNull { it.folder }.toSet())
    }
    @Test fun aCrateGoesAsOneAndProtectedFilesStopIt() {
        val g = game(); val clean = lib(g); val t = Planner.folder(clean, listOf(game)); val s = Session(1, Mode.FOLDER, NOW, t, true, listOf(game)); assertEquals(1, t.size); s.settle(clean); assertEquals(1, s.onFloor(clean).size)
        for (p in Pile.entries) assertEquals(g.associateWith { p }, s.wishes(t[0], p, clean))
        val safe = lib(g, prot = setOf(g[5].id)); val s2 = Session(1, Mode.FOLDER, NOW, Planner.folder(safe, listOf(game)), true, listOf(game)); val c = s2.tiles[0]
        assertEquals(listOf(g[5]), s2.guarded(c, safe)); assertTrue("the whole folder can't be binned", s2.wishes(c, Pile.BIN, safe).isEmpty()); assertEquals(g.size - 1, s2.wishes(c, Pile.KEEP, safe).size)
        val around = s2.wishes(c, Pile.BIN, safe, around = true); assertEquals(g.size - 1, around.size); assertFalse(g[5] in around)
        // protected after the floor was laid
        assertTrue(s.wishes(t[0], Pile.BIN, safe).isEmpty())
        // and however it was binned, the gate has the last word
        val dec = g.associate { it.id to Decision(Pile.BIN, NOW, it.stamp, 1) }; val all = lib(g, dec = dec, prot = setOf(g[5].id)); assertTrue(TrashGate.approve(TrashGate.review(all), all, Way.UNASKED, true) { it } is Approval.No)
    }
    @Test fun openingACrateTipsItOut() {
        val g = game() + photos(5); val l = lib(g); val s = Session(1, Mode.BIG, NOW, Planner.big(l)); val c = s.tiles.first { it.isCrate }; val before = s.tiles.flatMap { it.ids }.toSet(); s.settle(l)
        val new = s.open(c.seq, l, CrateRule()); assertEquals(before, s.tiles.flatMap { it.ids }.toSet()); assertEquals(s.tiles.size, s.tiles.map { it.seq }.toSet().size); assertEquals(s.tiles, s.tiles.sortedBy { it.seq }); assertEquals("$game/Graphics", new.single { it.isCrate }.folder)
        s.settle(l); assertEquals(Wave.OPENED, s.wave(l)); assertEquals(50, s.onFloor(l).size); assertTrue(s.onFloor(l).all { it.slot in 0 until Floor.SLOTS })
        assertTrue("opening something that isn't a crate does nothing", s.open(s.tiles.last().seq, l, CrateRule()).isEmpty())
    }
    @Test fun thirtyThousandFilesInOneTile() {
        val g = (0 until 30_000).map { f("$game/G${it % 90}", "p$it.png", 3_000L + it % 5000) }; var l = lib(g); val at = System.nanoTime(); fun ms(f: Long) = (System.nanoTime() - f) / 1_000_000
        val s = Session(1, Mode.FOLDER, NOW, Planner.folder(l, listOf(game)), true, listOf(game)); println("30,000 files to one crate: ${ms(at)} ms"); val b = DecisionBook(emptyMap(), emptyList(), object : DecisionStore { override fun save(changed: Map<String, Decision?>, journal: UndoStep) {}; override fun undone(restored: Map<String, Decision?>, step: UndoStep) {}; override fun forget(ids: Collection<String>) {}; override fun clearJournal() {} })
        val t = System.nanoTime(); assertEquals(30_000, b.apply(s.wishes(s.tiles[0], Pile.BIN, l), l, 1, NOW, "x").changed.size); l = l.with(b.decisions); println("binned: ${ms(t)} ms"); val u = System.nanoTime(); val go = TrashGate.approve(TrashGate.review(l), l, Way.UNASKED, true) { it } as Approval.Go; assertTrue(g.all { it in go.plan }); println("gate and 30,000 checks: ${ms(u)} ms"); assertTrue(ms(at) < 15_000)
    }
}
