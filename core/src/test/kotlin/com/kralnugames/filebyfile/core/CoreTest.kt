package com.kralnugames.filebyfile.core

import org.junit.Assert.*
import org.junit.Test

private const val NOW = 1_800_000_000_000L

private class MemoryStore(val saved: MutableMap<String, Decision> = LinkedHashMap(), val steps: MutableList<UndoStep> = ArrayList()) : DecisionStore {
    private fun put(c: Map<String, Decision?>) = c.forEach { (k, v) -> if (v == null) saved.remove(k) else saved[k] = v }
    override fun save(changed: Map<String, Decision?>, journal: UndoStep) { put(changed); steps += journal }
    override fun undone(restored: Map<String, Decision?>, step: UndoStep) { put(restored); steps.removeAll { it.seq == step.seq } }
    override fun forget(ids: Collection<String>) { ids.forEach { saved.remove(it) } }
    override fun clearJournal() = steps.clear()
}

private fun file(id: String, size: Long = 1000, days: Int = 400, folder: String = "DCIM/Camera", type: FileType = FileType.IMAGE, name: String = "$id.jpg",
    fav: Boolean = false, w: Int = 4000, h: Int = 3000, source: Source = Source.MEDIA) = FileItem(id, source, type, name, folder, size,
    NOW - days * DAY_MS, NOW - days * DAY_MS, null, "", w, h, fav, PathKey.of("primary", folder, name))

private fun lib(files: List<FileItem>, sha: Map<String, String> = emptyMap(), dec: Map<String, Decision> = emptyMap(), prot: Set<String> = emptySet(), session: Long = 1, analysis: Map<String, Analysis> = emptyMap(), unfav: Set<String> = emptySet()) =
    Library(files, analysis + sha.mapValues { Analysis(it.value) }, dec, prot, unfav, session = session, now = NOW)

class CoreTest {
    // ---- numbers ----
    @Test fun breakdownAddsUp() {
        val fs = listOf(file("a", 3 * GB), file("b", 1 * GB, folder = "Download"), file("s", 500 * MB, folder = "Pictures/Screenshots"), file("v", 2 * GB, type = FileType.VIDEO),
            file("d", 7 * MB, folder = "Bills", type = FileType.DOCUMENT, source = Source.DOC), file("m", 90 * MB, folder = "Music", type = FileType.AUDIO))
        val t = StorageTotals(128 * GB, 20 * GB); val b = Breakdown.categories(fs, t)
        assertEquals(t.used, b.sumOf { it.size }); assertEquals(1000, b.sumOf { it.tenths }); assertEquals(fs.size, b.sumOf { it.count })
        assertEquals(t.used - fs.sumOf { it.size }, b.last().size); assertEquals(Breakdown.NOT_VISIBLE, b.last().label)
        assertEquals(fs.sumOf { it.size }, Breakdown.folders(fs, t).sumOf { it.size })
    }
    @Test fun plainNumbers() {
        assertEquals("6.8 GB", Fmt.size(6_800_000_000)); assertEquals("1 GB", Fmt.size(999_960_000)); assertEquals("40 KB", Fmt.size(40_000)); assertEquals("1 byte", Fmt.size(1)); assertEquals("0 bytes", Fmt.size(0)); assertEquals("1 MB", Fmt.size(999_600))
        assertEquals("17%", Fmt.pct(17, 100)); assertEquals("under 0.1%", Fmt.pct(1, 1_000_000)); assertEquals("99%", Fmt.pct(9999, 10000)); assertEquals("0%", Fmt.pct(0, 5)); assertEquals("0%", Fmt.pct(5, 0)); assertEquals("10%", Fmt.pct(996, 10000))
    }

    // ---- one physical file is one file ----
    @Test fun sameFileSeenTwiceIsNotADuplicate() {
        val media = file("content://media/1", folder = "Documents/Bills", name = "Scan.JPG")
        val (v, d, n) = PathKey.fromDocId("primary:Documents/Bills/scan.jpg")!!
        val doc = file("content://docs/x", folder = d, name = n, source = Source.DOC).copy(key = PathKey.of(v, d, n))
        val merged = PathKey.mergeViews(listOf(doc, media))
        assertEquals(listOf(media), merged)
        assertTrue(Duplicates.exact(lib(merged, mapOf(media.id to "x", doc.id to "x"))).isEmpty())
    }
    @Test fun unknownPlaceIsNeverADuplicate() {
        val a = file("a"); val b = file("b").copy(key = null)
        assertTrue(Duplicates.exact(lib(listOf(a, b), mapOf("a" to "x", "b" to "x"))).isEmpty())
        assertNull(PathKey.fromDocId("msf:123")); assertNull(PathKey.fromDocId("primary:"))
        assertEquals(Triple("primary", "Download", "a b.pdf"), PathKey.fromRawDocId("raw:/storage/emulated/0/Download/a b.pdf"))
    }

    // ---- duplicates ----
    @Test fun sameSizeDifferentContentsIsNotADuplicate() = assertTrue(Duplicates.exact(lib(listOf(file("a"), file("b")), mapOf("a" to "x", "b" to "y"))).isEmpty())
    @Test fun emptyFilesAreNotDuplicates() = assertTrue(Duplicates.hashCandidates(listOf(file("a", 0), file("b", 0))).isEmpty())
    @Test fun keeperOrder() {
        val cam = file("cam", days = 100); val wa = file("wa", days = 300, folder = "WhatsApp/Media"); val dl = file("dl", days = 500, folder = "Download")
        val sha = listOf(cam, wa, dl).associate { it.id to "x" }
        var g = Duplicates.exact(lib(listOf(wa, dl, cam), sha)).single()
        assertEquals("cam", g.keeper.id); assertEquals(KeepReason.CAMERA, g.reason); assertEquals(2000, g.reclaimable)
        g = Duplicates.exact(lib(listOf(wa.copy(favourite = true), dl, cam), sha)).single(); assertEquals("wa", g.keeper.id); assertEquals(KeepReason.FAVOURITE, g.reason)
        g = Duplicates.exact(lib(listOf(wa, dl, cam), sha), mapOf("x" to "dl")).single(); assertEquals("dl", g.keeper.id); assertEquals(setOf("wa", "cam"), g.extras.map { it.id }.toSet())
        g = Duplicates.exact(lib(listOf(wa, dl), sha)).single(); assertEquals("dl", g.keeper.id); assertEquals(KeepReason.EARLIEST, g.reason)
    }
    @Test fun protectedAndFavouriteCopiesAreNeverExtras() {
        val a = file("a", fav = true); val b = file("b", fav = true); val c = file("c"); val d = file("d")
        val g = Duplicates.exact(lib(listOf(a, b, c, d), listOf("a", "b", "c", "d").associateWith { "x" }, prot = setOf("d"))).single()
        assertEquals(listOf("c"), g.extras.map { it.id })
    }
    @Test fun binnedCopyIsNotAReasonToBinAnother() {
        val a = file("a"); val b = file("b"); val sha = mapOf("a" to "x", "b" to "x")
        assertTrue(Duplicates.exact(lib(listOf(a, b), sha, mapOf("a" to Decision(Pile.BIN, NOW, a.stamp, 1)))).isEmpty())
    }

    // ---- lookalikes ----
    private fun scene(w: Int, h: Int, seed: Int, bright: Int = 0): IntArray { val r = java.util.Random(seed.toLong()); val c = IntArray(36) { r.nextInt(200) }
        return IntArray(w * h) { i -> val x = (i % w) * 5.0 / w; val y = (i / w) * 5.0 / h; val x0 = x.toInt(); val y0 = y.toInt(); val fx = x - x0; val fy = y - y0
            val v = ((c[y0 * 6 + x0] * (1 - fx) + c[y0 * 6 + x0 + 1] * fx) * (1 - fy) + (c[y0 * 6 + 6 + x0] * (1 - fx) + c[y0 * 6 + 7 + x0] * fx) * fy).toInt() + bright; (255 shl 24) or (v shl 16) or (v shl 8) or v } }
    @Test fun resizedAndBrightenedCopiesLookAlike() {
        val a = LookHash.of(scene(400, 300, 1), 400, 300); val small = LookHash.of(scene(160, 120, 1), 160, 120); val lit = LookHash.of(scene(400, 300, 1, 12), 400, 300)
        assertTrue("${a.distance(small)}", a.distance(small) <= LookHash.MAX_DISTANCE); assertTrue(a.distance(lit) <= LookHash.MAX_DISTANCE)
        for (s in 2..60) assertTrue("scene $s", a.distance(LookHash.of(scene(400, 300, s), 400, 300)) > LookHash.MAX_DISTANCE)
        assertFalse(LookHash.of(IntArray(10000) { -1 }, 100, 100).usable)
    }
    @Test fun lookalikesAreGroupedButNeverPreselected() {
        val fs = (1..6).map { file("p$it", 1000L + it, days = 400 + it) }
        val an = fs.mapIndexed { i, f -> f.id to Analysis(null, LookHash.of(scene(300, 225, if (i < 3) 1 else i + 5, if (i < 3) i * 4 else 0), 300, 225)) }.toMap()
        val l = lib(fs, analysis = an)
        assertEquals(setOf("p1", "p2", "p3"), Duplicates.similar(l).single().files.map { it.id }.toSet())
        val b = Buckets.all(l).first { it.kind == BucketKind.SIMILAR }; assertTrue(b.preselect.isEmpty()); assertEquals(3, b.files.size)
    }
    @Test fun sharpnessLooksForTheBestPatch() {
        val soft = scene(300, 300, 3); assertTrue(Sharpness.of(soft, 300, 300) < Sharpness.MIGHT_BE_BLURRY)
        val part = soft.copyOf(); for (y in 120 until 170) for (x in 120 until 170) if ((x / 2 + y / 2) % 2 == 0) part[y * 300 + x] = -1
        assertTrue(Sharpness.of(part, 300, 300) > Sharpness.MIGHT_BE_BLURRY)
    }

    // ---- buckets ----
    @Test fun bucketsLeaveProtectedFavouriteRecentAndDecidedAlone() {
        val old = file("old", folder = "Pictures/Screenshots"); val fav = file("fav", folder = "Pictures/Screenshots", fav = true); val pro = file("pro", folder = "Pictures/Screenshots")
        val rec = file("rec", folder = "Pictures/Screenshots", days = 5); val kept = file("kept", folder = "Pictures/Screenshots")
        val b = Buckets.all(lib(listOf(old, fav, pro, rec, kept), prot = setOf("pro"), dec = mapOf("kept" to Decision(Pile.KEEP, NOW, kept.stamp, 1))))
        assertEquals(setOf("old"), b.flatMap { it.files }.map { it.id }.toSet())
    }
    @Test fun oldPhotoCopiedYesterdayCountsAsRecent() { val f = file("a", folder = "Download").copy(added = NOW - DAY_MS); assertTrue(Buckets.all(lib(listOf(f))).all { it.files.isEmpty() }) }
    @Test fun bucketTotals() {
        val vs = listOf(file("a", 600 * MB, type = FileType.VIDEO), file("b", 2 * GB, type = FileType.VIDEO), file("c", 120 * MB, type = FileType.VIDEO), file("z", 0, folder = "Download"))
        val b = Buckets.all(lib(vs)).associateBy { it.id }
        assertEquals(2_600 * MB, b.getValue("video-huge").size); assertEquals(120 * MB, b.getValue("video-big").size); assertEquals(1, b.getValue("tiny").files.size); assertEquals("6 months", Buckets.months(182))
    }

    // ---- decisions and undo ----
    @Test fun undoIsUnlimitedAndBucketsAreOneStep() {
        val fs = (1..600).map { file("f$it") }; val l = lib(fs); val s = MemoryStore(); val b = DecisionBook(emptyMap(), emptyList(), s)
        b.apply(mapOf(fs[0] to Pile.KEEP), l, 1, NOW, "one"); b.apply(fs.associateWith { Pile.BIN }, l, 1, NOW, "bucket"); assertEquals(600, s.saved.size)
        val again = DecisionBook(s.saved, s.steps, s) // the app was closed in between
        again.undo(); assertEquals(1, again.decisions.size); assertEquals(Pile.KEEP, again.decisions["f1"]!!.pile); again.undo(); assertTrue(s.saved.isEmpty()); assertNull(again.undo())
    }
    @Test fun protectedFilesAreRefusedByTheBin() {
        val a = file("a"); val f = file("f", fav = true); val b = DecisionBook(emptyMap(), emptyList(), MemoryStore())
        val o = b.apply(mapOf(a to Pile.BIN, f to Pile.BIN), lib(listOf(a, f)), 1, NOW, ""); assertEquals(setOf("a"), o.changed); assertEquals(listOf(f), o.refused)
        assertEquals(setOf("f"), b.apply(mapOf(f to Pile.BIN), lib(listOf(a, f), unfav = setOf("f")), 1, NOW, "").changed)
    }
    @Test fun laterComesBackNextSessionAndCounts() {
        val a = file("a"); val b = DecisionBook(emptyMap(), emptyList(), MemoryStore())
        b.apply(mapOf(a to Pile.LATER), lib(listOf(a)), 1, NOW, ""); assertFalse(lib(listOf(a), dec = b.decisions, session = 1).isSortable(a)); assertTrue(lib(listOf(a), dec = b.decisions, session = 2).isSortable(a))
        b.apply(mapOf(a to Pile.LATER), lib(listOf(a), session = 2), 2, NOW, ""); assertEquals(2, b.decisions["a"]!!.deferred)
    }
    @Test fun aDecisionNeverSticksToADifferentFile() {
        val a = file("a"); val d = mapOf("a" to Decision(Pile.BIN, NOW, a.stamp, 1))
        assertEquals(1, lib(listOf(a), dec = d).bin.size); assertTrue(lib(listOf(a.copy(name = "x.jpg", key = "primary/dcim/x.jpg")), dec = d).bin.isEmpty()); assertTrue(lib(listOf(a.copy(modified = 5)), dec = d).bin.isEmpty())
    }

    // ---- sessions ----
    private fun mess(n: Int): Pair<List<FileItem>, Map<String, String>> {
        val fs = (0 until n).map { i -> when (i % 5) { 0 -> file("d$i", 500_000L + i / 10, folder = if (i % 2 == 0) "DCIM/Camera" else "Download"); 1 -> file("s$i", 300_000 + i.toLong(), folder = "Pictures/Screenshots"); 2 -> file("o$i", 170_000 + i.toLong(), folder = "Download", type = FileType.DOCUMENT)
            3 -> file("v$i", (120 + i) * MB, type = FileType.VIDEO); else -> file("p$i", 900_000 + i.toLong(), days = if (i % 10 == 4) 3 else 90, fav = i % 45 == 4) } }
        return fs to fs.filter { it.id.startsWith("d") }.associate { it.id to "h${it.size}" }
    }
    @Test fun quickTidyIsFiftyVariedAndSafe() {
        val (fs, sha) = mess(1000); val l = lib(fs, sha); val t = Planner.quick(l); assertEquals(50, t.size); assertEquals(50, t.map { it.seq }.toSet().size)
        val f = t.filter { !it.isStack }.map { l.byId.getValue(it.ids[0]) }; assertTrue(f.all { l.isSortable(it) }); assertEquals(2, f.count { it.type == FileType.VIDEO }); assertTrue(f.count { it.isScreenshot } >= 10); assertTrue(t.any { it.isStack })
        assertEquals(t.flatMap { it.ids }.size, t.flatMap { it.ids }.toSet().size); assertEquals(3, Planner.quick(lib((1..3).map { file("a$it", it * 1000L) })).size)
    }
    @Test fun bigMessHoldsEveryEligibleFileOnceInOrder() {
        val (fs, sha) = mess(1000); val l = lib(fs, sha); val t = Planner.big(l); val ids = t.flatMap { it.ids }
        assertEquals(ids.size, ids.toSet().size); assertEquals(fs.filter { l.isSortable(it) }.map { it.id }.toSet(), ids.toSet() ); assertEquals(t.map { it.wave }, t.map { it.wave }.sorted())
        assertTrue(Planner.big(l, includeRecent = true).flatMap { it.ids }.size > ids.size); assertTrue(Planner.big(l, includeRecent = true).flatMap { it.ids }.none { l.byId.getValue(it).favourite && !t.any { s -> s.keeper == it } && l.analysis[it] == null })
    }
    @Test fun playAWholeBigMessWithRestartsAndUndo() {
        val (fs, sha) = mess(1500); val store = MemoryStore(); var book = DecisionBook(emptyMap(), emptyList(), store)
        var s = Session(9, Mode.BIG, NOW, Planner.big(lib(fs, sha, session = 9))); val total = s.tiles.size; fun now() = lib(fs, sha, store.saved, session = 9)
        val seen = LinkedHashSet<Wave>(); var n = 0; val r = java.util.Random(4)
        while (true) {
            s.settle(now()); val floor = s.onFloor(now()); if (floor.isEmpty()) break
            assertTrue(floor.size <= Floor.SLOTS); assertEquals("no two tiles share a place", floor.size, floor.map { it.slot }.toSet().size); seen += s.wave(now())!!
            val t = floor[r.nextInt(floor.size)]; book.apply(s.wishes(t, Pile.entries[r.nextInt(3)], now()), now(), 9, NOW, "t"); n++
            assertFalse(s.isOpen(t, now()))
            if (n % 97 == 0) { val before = s.open(now()).size; book.undo(); assertEquals(before + 1, s.open(now()).size); s.settle(now()); assertTrue(s.onFloor(now()).any { it.seq == t.seq }) }
            if (n % 200 == 0) { val a = s.onFloor(now()); s = Session(9, Mode.BIG, NOW, s.tiles); book = DecisionBook(store.saved, store.steps, store); assertEquals(a, s.onFloor(now())) }
        }
        assertEquals(100, s.progress(now())); assertEquals(listOf(Wave.DUPLICATES, Wave.SCREENSHOTS, Wave.DOWNLOADS, Wave.VIDEOS, Wave.REST), seen.toList()); assertTrue(n >= total)
        // whatever was binned, every duplicate group still has a copy outside the bin
        fs.filter { sha[it.id] != null }.groupBy { sha[it.id] }.values.filter { it.size > 1 }.forEach { g -> assertTrue(g.any { store.saved[it.id]?.pile != Pile.BIN }) }
    }
    @Test fun binningAStackNeedsItsKeeper() {
        val a = file("a"); val b = file("b"); val s = Session(1, Mode.QUICK, NOW, listOf(Tile(0, Wave.MIX, listOf("a", "b"), "a")))
        assertEquals(mapOf(a to Pile.KEEP, b to Pile.BIN), s.wishes(s.tiles[0], Pile.BIN, lib(listOf(a, b)))); assertTrue(s.wishes(s.tiles[0], Pile.BIN, lib(listOf(b))).isEmpty())
        assertEquals("b", s.rekeep(0, "b")!!.keeper); assertEquals(mapOf(a to Pile.BIN, b to Pile.KEEP), s.wishes(s.tiles[0], Pile.BIN, lib(listOf(a, b))))
    }
    @Test fun tileSizes() { assertEquals(48, Floor.tileDp(40_000)); assertEquals(112, Floor.tileDp(3 * GB)); assertTrue(Floor.tileDp(3 * MB) < Floor.tileDp(300 * MB)); for (i in 0 until Floor.SLOTS) { val (x, y) = Floor.place(i); assertTrue(x in 0f..1f && y in 0f..1f) } }

    // ---- the gate ----
    private fun binned(vararg f: FileItem) = f.associate { it.id to Decision(Pile.BIN, NOW, it.stamp, 1) }
    private fun go(a: Approval) = (a as Approval.Go)
    @Test fun gateLetsReviewedFilesThrough() {
        val fs = (1..2500).map { file("f$it") }; val l = lib(fs, dec = binned(*fs.toTypedArray())); val g = go(TrashGate.approve(TrashGate.review(l), l, Way.ASKED, false) { it })
        assertEquals(2500, g.plan.files.size); assertEquals(3, g.plan.batches.size); assertFalse(g.plan.permanent)
    }
    @Test fun gateBlocksProtectedUnseenAndEmpty() {
        val a = file("a"); val b = file("b"); val l = lib(listOf(a, b), dec = binned(a, b))
        assertTrue(TrashGate.approve(TrashGate.review(lib(listOf(a, b), dec = binned(a))), l, Way.ASKED, false) { it } is Approval.No)
        val p = lib(listOf(a, b), dec = binned(a, b), prot = setOf("a")); assertEquals(listOf(a), TrashGate.review(p).blocked); assertTrue(TrashGate.approve(TrashGate.review(p), p, Way.ASKED, false) { it } is Approval.No)
        val e = lib(listOf(a)); assertTrue(TrashGate.approve(TrashGate.review(e), e, Way.ASKED, false) { it } is Approval.No)
    }
    @Test fun gateHoldsBackAnythingThatChanged() {
        val fs = listOf("gone", "edited", "faved", "fine").map { file(it) }; val l = lib(fs, dec = binned(*fs.toTypedArray()))
        val g = go(TrashGate.approve(TrashGate.review(l), l, Way.ASKED, false) { f -> when (f.id) { "gone" -> null; "edited" -> f.copy(size = 5); "faved" -> f.copy(favourite = true); else -> f } })
        assertEquals(listOf("fine"), g.plan.files.map { it.id }); assertEquals(3, g.held.size)
    }
    @Test fun gateNeverRemovesTheLastCopyByAccident() {
        val a = file("a"); val b = file("b"); val sha = mapOf("a" to "x", "b" to "x"); val l = lib(listOf(a, b), sha, binned(b))
        assertTrue(TrashGate.approve(TrashGate.review(l), l, Way.ASKED, false) { if (it.id == "a") null else it } is Approval.No)
        assertEquals(1, go(TrashGate.approve(TrashGate.review(l), l, Way.ASKED, false) { it }).plan.files.size)
        assertEquals(2, TrashGate.review(lib(listOf(a, b), sha, binned(a, b))).lastCopies.size)
    }
    @Test fun permanentDeletesAreSeparateAndNeedTheirOwnYes() {
        val m = file("m"); val d = file("d", source = Source.DOC, folder = "Bills"); val l = lib(listOf(m, d), dec = binned(m, d)); val r = TrashGate.review(l)
        assertEquals(listOf("m"), go(TrashGate.approve(r, l, Way.ASKED, true) { it }).plan.files.map { it.id })
        assertTrue(TrashGate.approve(r, l, Way.FOR_GOOD, false) { it } is Approval.No)
        val g = go(TrashGate.approve(r, l, Way.FOR_GOOD, true) { it }); assertEquals(listOf("d"), g.plan.files.map { it.id }); assertTrue(g.plan.permanent)
    }
    @Test fun twentyThousandFilesStayQuick() {
        val r = java.util.Random(1); val fs = (1..20_000).map { file("f$it", 1000L + it % 9000, days = 60 + it % 900, folder = if (it % 4 == 0) "Pictures/Screenshots" else "DCIM/Camera") }
        val l = lib(fs, analysis = fs.associate { it.id to Analysis("h${it.size}", LookHash(r.nextLong(), r.nextLong(), 0x808080, 99), 500.0) }); val t = System.nanoTime()
        Buckets.all(l); val big = Planner.big(l); val s = Session(1, Mode.BIG, NOW, big); s.settle(l); println("20,000 files: buckets + plan + first floor in ${(System.nanoTime() - t) / 1_000_000} ms")
        val t2 = System.nanoTime(); repeat(20) { s.settle(l); s.onFloor(l); s.progress(l) }; println("one floor refresh: ${(System.nanoTime() - t2) / 20_000_000.0} ms")
    }
    @Test fun emptyBucketsDontSpeakForNewFiles() {
        val a = file("a", days = 1); val b = file("b", days = 1); val l = lib(listOf(a, b), mapOf("a" to "x", "b" to "x")); val e = Buckets.all(l).first { it.id == "exact" }
        assertTrue(e.files.isEmpty()); assertEquals(2, Buckets.leftOut(l)); assertEquals("No exact duplicates among files older than 30 days.", e.emptyText)
        assertEquals("No exact duplicates found.", Buckets.all(lib(listOf(file("old", days = 90)))).first { it.id == "exact" }.emptyText)
    }
    @Test fun filesAndroidWontAskAboutNeedTheirOwnYesAndNeverSkipTheTrash() {
        val m = file("m"); val z = file("z", source = Source.FILE, folder = "Download"); val d = file("d", source = Source.DOC, folder = "Bills"); val l = lib(listOf(m, z, d), dec = binned(m, z, d)); val r = TrashGate.review(l)
        assertEquals(listOf("z"), r.unasked.map { it.id }); assertTrue(TrashGate.approve(r, l, Way.UNASKED, false) { it } is Approval.No)
        val g = go(TrashGate.approve(r, l, Way.UNASKED, true) { it }); assertEquals(listOf("z"), g.plan.files.map { it.id }); assertFalse(g.plan.permanent)
        assertEquals(listOf("m"), go(TrashGate.approve(r, l, Way.ASKED, true) { it }).plan.files.map { it.id }); assertEquals(listOf("d"), go(TrashGate.approve(r, l, Way.FOR_GOOD, true) { it }).plan.files.map { it.id })
        val p = lib(listOf(z), dec = binned(z), prot = setOf("z")); assertTrue(TrashGate.approve(TrashGate.review(p), p, Way.UNASKED, true) { it } is Approval.No)
    }
    @Test fun appFilesAreLeftAlone() {
        for ((d, n) in listOf("Android/media/com.whatsapp/WhatsApp/Databases" to "msgstore.db.crypt14", "WhatsApp/Databases" to "x.txt", "Download" to ".hidden", "DCIM/.thumbnails" to "a.jpg", "Documents" to "passwords.kdbx", "Game/Backups" to "save1.zip", "Download" to "chats.crypt15")) assertTrue("$d/$n", PathKey.leaveAlone(d, n))
        for ((d, n) in listOf("Download" to "plans.zip", "Documents/Bills" to "bill.pdf", "" to "notes.txt", "Download/android" to "app.apk")) assertFalse("$d/$n", PathKey.leaveAlone(d, n))
    }
    @Test fun aFileWithATrashBeatsTheSameFileWithout() { val doc = file("doc", source = Source.DOC, folder = "Bills").copy(key = "k"); val f = doc.copy(id = "file", source = Source.FILE); assertEquals(listOf("file"), PathKey.mergeViews(listOf(doc, f)).map { it.id }) }
    @Test fun copiesAnAppMightNeedStartUnticked() {
        val fs = listOf(file("a", source = Source.FILE, folder = "Download", days = 300), file("b", source = Source.FILE, folder = "Download", days = 200), file("c", source = Source.FILE, folder = "SomeGame", days = 100)); val e = Buckets.all(lib(fs, fs.associate { it.id to "x" })).first { it.id == "exact" }
        assertEquals(setOf("b", "c"), e.files.mapTo(HashSet()) { it.id }); assertEquals(setOf("b"), e.preselect)
    }

    // ---- one look at the floor ----
    /** The floor used to go over every tile for each question. The one shared look must always give the same answers. */
    @Test fun oneLookGivesTheSameAnswersAsManyDid() {
        val r = java.util.Random(4); val files = (0 until 400).map { file("f$it", days = 60 + r.nextInt(900), folder = listOf("DCIM/Camera", "Download", "Pictures/Screenshots")[it % 3], fav = it % 50 == 0) }; val sha = (0 until 60).associate { "f$it" to "x${it / 3}" }
        val store = MemoryStore(); val book = DecisionBook(emptyMap(), emptyList(), store)
        fun now() = lib(files, sha, store.saved.toMap(), setOf("f7", "f8"))
        val s = Session(1, Mode.BIG, NOW, Planner.big(now()))
        repeat(120) { n -> val l = now(); s.settle(l)
            val open = s.tiles.filter { t -> val left = s.openFiles(t, l); if (t.isStack) left.any { it.id != t.keeper } else left.isNotEmpty() }; val wave = open.firstOrNull()?.wave; val v = s.view(l)
            assertEquals(open, v.open); assertEquals(wave, v.wave); assertEquals(open.count { it.wave == wave }, v.inWave); assertEquals(open.filter { it.wave == wave && it.slot >= 0 }, v.onFloor); assertSame("asking twice costs nothing", v, s.view(l))
            assertEquals(l.bin.size to l.bin.sumOf { it.size }, l.binned); if (open.isEmpty()) return
            if (n % 9 == 8) book.undo() else s.onFloor(l).shuffled(r).take(1 + r.nextInt(6)).forEach { t -> book.apply(s.wishes(t, Pile.entries[r.nextInt(3)], now()), now(), 1, NOW, "x") } }
    }
    @Test fun documentsBucketSaysWhereItLooked() {
        val d = file("d", folder = "Documents", type = FileType.DOCUMENT, name = "a.pdf", source = Source.FILE)
        fun b(all: Boolean, l: List<FileItem>) = Buckets.all(lib(l), everything = all).first { it.id == "documents" }
        for (l in listOf(listOf(d), emptyList())) { assertFalse((b(true, l).hint + b(true, l).emptyText).contains("shared")); assertTrue(b(false, l).hint.contains("shared") && b(false, l).emptyText.contains("shared")) }
    }
    @Test fun filesThatOnlyShareASizeAreFinishedOnceTheirEndsAreRead() {
        val a = file("a"); val b = file("b"); val c = file("c", 5); fun left(q: Map<String, String>, h: Map<String, String> = emptyMap()) = Duplicates.stillToRead(listOf(a, b, c), { q[it.id] }, { h[it.id] })
        assertTrue("nothing read yet", left(emptyMap())); assertTrue("one half read", left(mapOf("a" to "x"))); assertFalse("same size, different ends: done", left(mapOf("a" to "x", "b" to "y")))
        assertTrue("same ends: read them fully", left(mapOf("a" to "x", "b" to "x"))); assertTrue(left(mapOf("a" to "x", "b" to "x"), mapOf("a" to "h"))); assertFalse(left(mapOf("a" to "x", "b" to "x"), mapOf("a" to "h", "b" to "h"))); assertFalse("can't be read: don't try forever", left(mapOf("a" to "unreadable", "b" to "unreadable")))
    }
}
