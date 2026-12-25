package com.kralnugames.filebyfile

import android.app.Application
import android.app.PendingIntent
import android.content.*
import android.database.*
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.provider.MediaStore
import com.kralnugames.filebyfile.core.*
import com.kralnugames.filebyfile.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

/** Stands in for Android's media service, and can be told to fall over. */
class ShakyMedia : ContentProvider() {
    enum class Mood { FINE, THROWS, SILENT }
    companion object { @Volatile var mood = Mood.FINE; @Volatile var failuresLeft = 0; val files = HashMap<Long, FileItem>(); val trashed = HashSet<Long>(); @Volatile var stuck = false; @Volatile var after: () -> Unit = {}; @Volatile var slow: java.util.concurrent.CountDownLatch? = null; @Volatile var waiting = false }
    override fun onCreate() = true
    override fun query(u: Uri, cols: Array<out String>?, args: Bundle?, c: android.os.CancellationSignal?): Cursor? {
        if (failuresLeft > 0) { failuresLeft--; throw IllegalStateException("fell over") }
        if (mood == Mood.THROWS) throw IllegalStateException("disk I/O error"); if (mood == Mood.SILENT) return null
        val where = args!!.getString(ContentResolver.QUERY_ARG_SQL_SELECTION)!!; val only = args.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) == MediaStore.MATCH_ONLY
        val ids = if (where.startsWith("relative_path")) files.filter { it.value.folder + "/" == where.substringAfter("'").substringBeforeLast("'").replace("''", "'") }.keys.toList() else if (where.startsWith("_id IN")) where.substringAfter('(').substringBefore(')').split(',').map { it.toLong() } else files.keys.toList()
        val answer = MatrixCursor(cols!!).apply { ids.filter { (it in trashed) == only }.mapNotNull { files[it] }.forEach { f -> addRow(arrayOf<Any?>(ContentUris.parseId(Uri.parse(f.id)), if (f.source == Source.FILE) 0 else 1, f.name, f.folder + "/", f.size, f.modified / 1000, f.added / 1000, f.taken, f.mime, 0, 0, 0, if (only) 4_000_000_000L else null)) } }
        if (only) slow?.let { slow = null; waiting = true; it.await() } // the answer is already out of date by the time it arrives
        return answer
    }
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun call(method: String, arg: String?, extras: Bundle?) = Bundle().apply { if (method.startsWith("create_")) putParcelable("result", PendingIntent.getActivity(context, 0, Intent("x"), PendingIntent.FLAG_IMMUTABLE)) else { putString("version", "1"); putString("android:query-arg-version", "1"); putLong("generation", 1) } }
    override fun update(u: Uri, v: ContentValues?, extras: Bundle?): Int { if (stuck) return 0; val id = ContentUris.parseId(u); if (v!!.getAsInteger("is_trashed") == 1) trashed += id else trashed -= id; after(); return 1 }
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

/** No answer from Android must never be told to anyone as "moved", "put back" or "gone", and must never crash the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NoAnswerTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val old = System.currentTimeMillis() / 1000 * 1000 - 200 * DAY_MS
    private val list = (1..3).map { FileItem("content://media/external_primary/images/media/$it", Source.MEDIA, FileType.IMAGE, "p$it.jpg", "DCIM/Camera", 1000L * it, old, mime = "image/jpeg", key = PathKey.of("primary", "DCIM/Camera", "p$it.jpg")) }
    private lateinit var m: Model

    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!ok()) { check(System.currentTimeMillis() < end) { "never happened: $what; message=${m.message}" }; Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(10)); Thread.sleep(5) } }
    @org.junit.After fun off() { Scanner.everything = { false } }
    @Before fun start() {
        ShakyMedia.stuck = false; ShakyMedia.after = {}; ShakyMedia.slow = null; ShakyMedia.waiting = false; Scanner.everything = { false }
        ShakyMedia.mood = ShakyMedia.Mood.FINE; ShakyMedia.failuresLeft = 0; ShakyMedia.trashed.clear(); ShakyMedia.files.clear(); list.forEachIndexed { i, f -> ShakyMedia.files[i + 1L] = f }
        Robolectric.setupContentProvider(ShakyMedia::class.java, "media")
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO")
        val db = Db(app); db.saveFiles(list); db.flush(); db.close(); app.getSharedPreferences("settings", 0).edit().putLong("scanAt", 1).commit()
        m = Model(app); until("ready") { m.overview != null }
    }
    private fun binAll() { m.decide(m.lib.files.associateWith { Pile.BIN }, "all"); until("bin pile") { m.overview!!.review.files.size == 3 } }
    /** Says yes to Android and lets [then] decide what the media service does next. */
    private fun yes(move: Boolean, then: () -> Unit) { m.ask = { if (move) ShakyMedia.trashed += setOf(1L, 2L, 3L) else ShakyMedia.trashed.clear(); then(); m.answered(true) } }
    private fun trashAll() { binAll(); yes(true) {}; m.moveBin(m.overview!!.review, Way.ASKED, false); until("report") { m.report != null }; until("trash list") { m.trash.size == 3 } }

    @Test fun `works when Android answers`() { trashAll(); assertEquals(3, m.report!!.moved.size); assertTrue(m.report!!.failed.isEmpty()); yes(false) {}; m.restore(m.trash.map { it.first }); until("put back") { m.message == "3 files put back." }; until("empty") { m.trash.isEmpty() } }
    @Test fun `a short wobble is ridden out`() { trashAll(); yes(false) { ShakyMedia.failuresLeft = 2 }; m.restore(m.trash.map { it.first }); until("put back") { m.message == "3 files put back." } }

    private fun noClaimOfRestore(mood: ShakyMedia.Mood) { trashAll(); val t = m.trash.map { it.first }; yes(false) { ShakyMedia.mood = mood }; m.restore(t); until("told") { m.message?.contains("stopped answering") == true && m.busy == null }
        assertEquals("still on the books", 3, m.db.also { it.flush() }.trashedIds().size) }
    @Test fun `restore says so when the service throws`() = noClaimOfRestore(ShakyMedia.Mood.THROWS)
    @Test fun `restore says so when the service is silent`() = noClaimOfRestore(ShakyMedia.Mood.SILENT)

    @Test fun `a file Android loses track of is not called put back`() { trashAll(); yes(false) { ShakyMedia.files.remove(2L) }; m.restore(m.trash.map { it.first }); until("told") { m.message?.startsWith("2 files put back. Android didn't confirm 1 file.") == true } }

    private fun noClaimOfTrash(mood: ShakyMedia.Mood) { binAll(); yes(true) { ShakyMedia.mood = mood }; m.moveBin(m.overview!!.review, Way.ASKED, false); until("report") { m.report != null && m.busy == null }
        assertEquals(0, m.report!!.moved.size); assertEquals(3, m.report!!.failed.size); assertTrue(m.report!!.failed.all { "couldn't be checked" in it.why }); assertEquals("nothing forgotten", 3, m.lib.files.size)
        until("scan gave up") { m.scan.stage == Stage.IDLE }; ShakyMedia.mood = ShakyMedia.Mood.FINE; m.startScan(); until("next scan sorts it out") { m.lib.files.isEmpty() && m.scan.stage == Stage.IDLE }; assertEquals(3, m.db.also { it.flush() }.trashedIds().size) }
    @Test fun `trashing says unsure when the service throws`() = noClaimOfTrash(ShakyMedia.Mood.THROWS)
    @Test fun `trashing says unsure when the service is silent`() = noClaimOfTrash(ShakyMedia.Mood.SILENT)

    @Test fun `nothing is asked for when files can't be checked first`() { binAll(); var asked = false; m.ask = { asked = true; m.answered(true) }; ShakyMedia.mood = ShakyMedia.Mood.SILENT; m.moveBin(m.overview!!.review, Way.ASKED, false); until("told") { m.message != null && m.busy == null }; assertFalse(asked); assertNull(m.report); assertEquals(3, m.lib.bin.size) }
    @Test fun `a failed scan keeps the list`() { ShakyMedia.mood = ShakyMedia.Mood.SILENT; m.startScan(); until("gave up") { m.scan.stopped }; assertEquals(3, m.lib.files.size) }

    // ---- all files
    private fun allFiles() { Scanner.everything = { true }
        fun f(n: Long, folder: String, name: String) { ShakyMedia.files[n] = FileItem("content://media/external_primary/file/$n", Source.FILE, FileType.DOCUMENT, name, folder, 5000 + n, old, mime = "application/zip", key = PathKey.of("primary", folder, name)) }
        f(10, "Download", "plans.zip"); f(11, "Android/media/chat", "backup.zip"); f(12, "Download", ".secret"); m.permissionsChanged(); until("sees them") { m.lib.files.size == 4 } }
    private fun binZip() { allFiles(); val z = m.lib.files.single { it.source == Source.FILE }; assertEquals("plans.zip", z.name); m.decide(mapOf(z to Pile.BIN), "zip"); until("bin") { m.overview!!.review.unasked.size == 1 } }
    @Test fun `other files go to the trash and come back`() { binZip(); m.ask = { fail("Android isn't asked") }
        m.moveBin(m.overview!!.review, Way.UNASKED, false); until("refused") { m.message?.contains("own yes") == true && m.busy == null }; assertTrue(ShakyMedia.trashed.isEmpty())
        m.moveBin(m.overview!!.review, Way.UNASKED, true); until("report") { m.report != null }; assertEquals(1, m.report!!.moved.size); assertTrue(m.report!!.deleted.isEmpty()); assertEquals(setOf(10L), ShakyMedia.trashed)
        until("listed") { m.trash.size == 1 }; m.restore(m.trash.map { it.first }); until("back") { m.message == "1 file put back." }; assertTrue(ShakyMedia.trashed.isEmpty()) }
    @Test fun `a file that wouldn't move isn't called moved`() { binZip(); ShakyMedia.stuck = true; m.moveBin(m.overview!!.review, Way.UNASKED, true); until("report") { m.report != null }; assertTrue(m.report!!.moved.isEmpty()); assertEquals(1, m.report!!.failed.size) }
    @Test fun `switching all files off doesn't forget what's in the trash`() { binZip(); m.moveBin(m.overview!!.review, Way.UNASKED, true); until("listed") { m.trash.size == 1 }
        Scanner.everything = { false }; m.refreshTrash(); until("out of sight") { m.trash.isEmpty() }; Scanner.everything = { true }; m.refreshTrash(); until("still known") { m.trash.size == 1 } }
    @Test fun `protection follows a file whose address changes`() { val doc = FileItem("content://doc/1", Source.DOC, FileType.DOCUMENT, "plans.zip", "Download", 5010, old, key = PathKey.of("primary", "Download", "plans.zip")); m.protect(doc, true); allFiles()
        val z = m.lib.files.single { it.source == Source.FILE }; assertTrue(m.lib.isProtected(z)); m.protect(z, false); assertFalse(m.lib.isProtected(m.lib.files.single { it.source == Source.FILE })) }

    /** What Android does when it rebuilds its list: same files, new addresses. */
    private fun renumber() { val n = { i: Long -> i + 5000 }; val f = ShakyMedia.files.map { (k, v) -> n(k) to v.copy(id = v.id.substringBeforeLast('/') + "/" + n(k)) }; val t = ShakyMedia.trashed.map(n); ShakyMedia.files.clear(); ShakyMedia.files.putAll(f); ShakyMedia.trashed.clear(); ShakyMedia.trashed.addAll(t) }
    @Test fun `trashed files are still found after Android renumbers everything`() { trashAll(); renumber(); m.refreshTrash(); until("found again") { m.trash.size == 3 && m.trash.all { ContentUris.parseId(Uri.parse(it.first.id)) > 5000 } }
        yes(false) {}; m.restore(m.trash.map { it.first }); until("put back") { m.message == "3 files put back." }; until("empty") { m.trash.isEmpty() } }
    @Test fun `renumbering in the middle of a move is still counted right`() { binZip(); ShakyMedia.after = { renumber() }; m.moveBin(m.overview!!.review, Way.UNASKED, true); until("report") { m.report != null }; assertEquals(1, m.report!!.moved.size); until("listed") { m.trash.size == 1 } }
    @Test fun `one failed look doesn't forget a trashed file`() { trashAll(); val f = HashMap(ShakyMedia.files); ShakyMedia.files.clear(); m.refreshTrash(); until("not listed") { m.trash.isEmpty() }; ShakyMedia.files.putAll(f); m.refreshTrash(); until("listed again") { m.trash.size == 3 } }
    @Test fun `one put back somewhere else is dropped from the list`() { trashAll(); ShakyMedia.trashed.remove(1L); m.refreshTrash(); until("two left") { m.trash.size == 2 }; assertEquals(2, m.db.also { it.flush() }.trashedIds().size) }

    @Test fun `a slow old look at the trash can't bring back a restored file`() { trashAll(); val gate = java.util.concurrent.CountDownLatch(1); ShakyMedia.slow = gate; m.refreshTrash(); until("old look is waiting") { ShakyMedia.waiting }
        val one = m.trash.first().first; m.ask = { ShakyMedia.trashed.remove(ContentUris.parseId(Uri.parse(one.id))); m.answered(true) }; m.restore(listOf(one)); until("put back") { m.message == "1 file put back." }; until("two left") { m.trash.size == 2 }
        gate.countDown(); repeat(40) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(10)); Thread.sleep(5); assertEquals(2, m.trash.size) } }
    @Test fun `if Android loses the answer about the trash, the files themselves are looked at`() { binAll(); m.ask = { m.inFront(false); ShakyMedia.trashed += setOf(1L, 2L); m.inFront(true) }; m.moveBin(m.overview!!.review, Way.ASKED, false); until("report") { m.report != null && m.busy == null }
        assertEquals(2, m.report!!.moved.size); assertEquals(1, m.report!!.failed.size) }

    // ---- a lot at once
    /** An old game: [n] small files that only all-files access shows. */
    private fun game(n: Int, keep: Long? = null) { Scanner.everything = { true }; for (i in 0 until n) { val id = 1000L + i; val name = "p$i.dat"; ShakyMedia.files[id] = FileItem("content://media/external_primary/file/$id", Source.FILE, FileType.OTHER, name, "Download/Old Game/G${i % 7}", 100L + i, old, mime = "application/octet-stream", key = PathKey.of("primary", "Download/Old Game/G${i % 7}", name)) }
        m.permissionsChanged(); until("sees them") { m.lib.files.size == n + 3 }; m.stopScan(); keep?.let { k -> m.protect(m.lib.files.single { it.id.endsWith("/$k") }, true) } }
    private fun binGame(n: Int) { m.set(m.settings.copy(crate = 200)); assertTrue(m.startFolders(listOf("Download/Old Game"))); val s = m.current!!; assertTrue(s.tiles.single().isCrate); m.decide(s.wishes(s.tiles[0], Pile.BIN, m.lib), "game"); m.leaveFloor(); until("bin") { m.overview!!.review.unasked.size == n } }

    @Test fun `a big move counts only what has arrived`() { game(730); binGame(730); val seen = ArrayList<Moving>(); var worst = 0
        ShakyMedia.after = { m.moving?.let { v -> synchronized(seen) { if (seen.lastOrNull() != v) seen += v }; if (v.phase == Phase.MOVING) worst = maxOf(worst, v.n - ShakyMedia.trashed.size) } }
        m.moveBin(m.overview!!.review, Way.UNASKED, true); until("report") { m.report != null && m.busy == null }; val r = m.report!!
        assertEquals(730, r.moved.size); assertEquals(730, ShakyMedia.trashed.size); assertTrue(r.failed.isEmpty() && r.untouched == 0 && !r.cutShort); assertNull(m.moving); assertTrue("never ahead of the truth: $worst", worst <= 0)
        assertEquals("goes up a lot at a time", listOf(0, 100, 200, 300, 400, 500, 600, 700), seen.filter { it.phase == Phase.MOVING }.map { it.n }.distinct()); assertTrue(seen.last().bytes in 1 until seen.last().all); assertNull("the note is torn up", m.db.unfinishedJob()); assertEquals(730, m.db.also { it.flush() }.trashed().size); assertEquals(3, m.lib.files.size)
        until("listed") { m.trash.size == 730 }; m.report = null; ShakyMedia.after = {}; m.restore(m.trash.map { it.first }); until("put back") { m.report != null && m.busy == null }; assertEquals(730, m.report!!.restored.size); assertTrue(ShakyMedia.trashed.isEmpty()) }
    @Test fun `stopping leaves the rest on the bin pile`() { game(730); binGame(730); ShakyMedia.after = { if (ShakyMedia.trashed.size == 150) m.stopMoving() }; m.moveBin(m.overview!!.review, Way.UNASKED, true); until("report") { m.report != null && m.busy == null }
        assertEquals(200, m.report!!.moved.size); assertEquals(530, m.report!!.untouched); assertEquals(200, ShakyMedia.trashed.size); assertEquals(530, m.lib.bin.size) }
    @Test fun `ones that won't go are named, not counted`() { game(300); binGame(300); ShakyMedia.after = { ShakyMedia.trashed.removeAll { it % 10 == 0L } }; m.moveBin(m.overview!!.review, Way.UNASKED, true); until("report") { m.report != null && m.busy == null }; assertEquals(270, m.report!!.moved.size); assertEquals(30, m.report!!.failed.size); assertEquals(30, m.lib.bin.size) }
    @Test fun `a protected file in the folder stops the whole folder`() { game(300, keep = 1005); m.set(m.settings.copy(crate = 200)); assertTrue(m.startFolders(listOf("Download/Old Game"))); val s = m.current!!; val t = s.tiles.single(); assertTrue(t.isCrate); assertTrue(m.decide(s.wishes(t, Pile.BIN, m.lib), "x").isEmpty()); assertEquals(299, m.decide(s.wishes(t, Pile.BIN, m.lib, around = true), "x").size); assertTrue(m.lib.bin.none { it.id.endsWith("/1005") })
        // protected after binning: it comes out of the bin by itself, and the gate would have refused it anyway
        m.protect(m.lib.bin.first(), true); assertEquals(298, m.lib.bin.size) }

    /** Closed partway: the list was written down, some files had gone, and nobody was left to say so. */
    private fun cut(kind: JobKind, first: Set<Long>, more: () -> Unit): Model { val files = m.lib.files.filter { it.source == Source.FILE }; m.db.startJob(kind, 1, 500, if (kind == JobKind.RESTORE) ShakyMedia.files.values.filter { it.source == Source.FILE } else files); if (first.isNotEmpty()) { val job = m.db.unfinishedJob()!!; m.db.jobDone(job.id, first.map { "content://media/external_primary/file/$it" }) }; more(); m.db.flush(); m.db.close(); m = Model(app); until("looked into") { m.ready && m.busy == null }; return m }
    @Test fun `a move cut short is accounted for file by file`() { game(300); binGame(300); cut(JobKind.TRASH, (1000L..1099).toSet()) { ShakyMedia.trashed += 1000L..1149; ShakyMedia.files.remove(1200L) }; val r = m.report!!
        assertTrue(r.cutShort); assertEquals(150, r.moved.size); assertEquals(149, r.untouched); assertEquals(listOf("p200.dat"), r.failed.map { it.file.name }); assertNull(m.db.unfinishedJob()); assertEquals("the rest still wait in the bin", 150, m.lib.bin.size); assertTrue(m.lib.files.none { it.id.endsWith("/1120") }); assertTrue(m.db.trashedIds().any { it.endsWith("/1120") })
        m.db.close(); m = Model(app); until("ready") { m.ready }; assertNull("told once", m.report) }
    @Test fun `putting back, cut short`() { game(300); binGame(300); m.moveBin(m.overview!!.review, Way.UNASKED, true); until("moved") { m.report != null && m.busy == null }; cut(JobKind.RESTORE, emptySet()) { ShakyMedia.trashed.removeAll(1000L..1039) }; assertEquals(40, m.report!!.restored.size); assertEquals(260, m.report!!.untouched); assertEquals(260, m.db.also { it.flush() }.trashedIds().size) }
    @Test fun `if Android can't say, it isn't guessed, and is asked again next time`() { game(300); binGame(300); cut(JobKind.TRASH, emptySet()) { ShakyMedia.mood = ShakyMedia.Mood.SILENT }; assertNull(m.report); assertNotNull(m.db.unfinishedJob()); ShakyMedia.mood = ShakyMedia.Mood.FINE; m.db.close(); m = Model(app); until("ready") { m.ready }; assertEquals(300, m.report!!.untouched) }
    @Test fun `opening and unbundling crates`() { game(730); m.set(m.settings.copy(crate = 500)); assertTrue(m.start(Mode.BIG)); val c = m.current!!.tiles.first { it.isCrate }; assertTrue(m.openCrate(c)); assertEquals(730, m.current!!.tiles.count { it.wave == Wave.OPENED }); val was = m.current!!.tiles; m.leaveFloor(); m.db.flush(); assertEquals(was, m.db.tiles(m.sessions[Mode.BIG]!!.id))
        assertTrue(m.start(Mode.QUICK)); val q = m.current!!.tiles.single { it.isCrate }; m.openCrate(q); assertEquals(Mode.FOLDER, m.current!!.mode); assertEquals(listOf("Download/Old Game"), m.current!!.scope); assertEquals(730, m.current!!.tiles.size)
        m.resume(Mode.QUICK); m.unbundle(q); assertTrue(m.current!!.tiles.none { it.isCrate }); assertEquals(setOf("Download/Old Game"), m.loose); m.leaveFloor(); m.start(Mode.QUICK); assertTrue(m.current!!.tiles.none { it.isCrate }) }
}
