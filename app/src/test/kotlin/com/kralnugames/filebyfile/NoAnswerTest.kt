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
    companion object { @Volatile var mood = Mood.FINE; @Volatile var failuresLeft = 0; val files = HashMap<Long, FileItem>(); val trashed = HashSet<Long>() }
    override fun onCreate() = true
    override fun query(u: Uri, cols: Array<out String>?, args: Bundle?, c: android.os.CancellationSignal?): Cursor? {
        if (failuresLeft > 0) { failuresLeft--; throw IllegalStateException("fell over") }
        if (mood == Mood.THROWS) throw IllegalStateException("disk I/O error"); if (mood == Mood.SILENT) return null
        val where = args!!.getString(ContentResolver.QUERY_ARG_SQL_SELECTION)!!; val only = args.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) == MediaStore.MATCH_ONLY
        val ids = if (where.startsWith("_id IN")) where.substringAfter('(').substringBefore(')').split(',').map { it.toLong() } else files.keys.toList()
        return MatrixCursor(cols!!).apply { ids.filter { (it in trashed) == only }.mapNotNull { files[it] }.forEach { f -> addRow(arrayOf<Any?>(ContentUris.parseId(Uri.parse(f.id)), 1, f.name, f.folder + "/", f.size, f.modified / 1000, f.added / 1000, f.taken, f.mime, 0, 0, 0, if (only) 4_000_000_000L else null)) } }
    }
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun call(method: String, arg: String?, extras: Bundle?) = Bundle().apply { if (method.startsWith("create_")) putParcelable("result", PendingIntent.getActivity(context, 0, Intent("x"), PendingIntent.FLAG_IMMUTABLE)) else { putString("version", "1"); putString("android:query-arg-version", "1"); putLong("generation", 1) } }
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
    @Before fun start() {
        ShakyMedia.mood = ShakyMedia.Mood.FINE; ShakyMedia.failuresLeft = 0; ShakyMedia.trashed.clear(); ShakyMedia.files.clear(); list.forEachIndexed { i, f -> ShakyMedia.files[i + 1L] = f }
        Robolectric.setupContentProvider(ShakyMedia::class.java, "media")
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO")
        val db = Db(app); db.saveFiles(list); db.flush(); db.close(); app.getSharedPreferences("settings", 0).edit().putLong("scanAt", 1).commit()
        m = Model(app); until("ready") { m.overview != null }
    }
    private fun binAll() { m.decide(m.lib.files.associateWith { Pile.BIN }, "all"); until("bin pile") { m.overview!!.review.files.size == 3 } }
    /** Says yes to Android and lets [then] decide what the media service does next. */
    private fun yes(move: Boolean, then: () -> Unit) { m.ask = { if (move) ShakyMedia.trashed += setOf(1L, 2L, 3L) else ShakyMedia.trashed.clear(); then(); m.answered(true) } }
    private fun trashAll() { binAll(); yes(true) {}; m.moveBin(m.overview!!.review, false, false); until("report") { m.report != null }; until("trash list") { m.trash.size == 3 } }

    @Test fun `works when Android answers`() { trashAll(); assertEquals(3, m.report!!.moved.size); assertTrue(m.report!!.failed.isEmpty()); yes(false) {}; m.restore(m.trash.map { it.first }); until("put back") { m.message == "3 files put back." }; until("empty") { m.trash.isEmpty() } }
    @Test fun `a short wobble is ridden out`() { trashAll(); yes(false) { ShakyMedia.failuresLeft = 2 }; m.restore(m.trash.map { it.first }); until("put back") { m.message == "3 files put back." } }

    private fun noClaimOfRestore(mood: ShakyMedia.Mood) { trashAll(); val t = m.trash.map { it.first }; yes(false) { ShakyMedia.mood = mood }; m.restore(t); until("told") { m.message?.contains("stopped answering") == true && m.busy == null }
        assertEquals("still on the books", 3, m.db.also { it.flush() }.trashedIds().size) }
    @Test fun `restore says so when the service throws`() = noClaimOfRestore(ShakyMedia.Mood.THROWS)
    @Test fun `restore says so when the service is silent`() = noClaimOfRestore(ShakyMedia.Mood.SILENT)

    @Test fun `a file Android loses track of is not called put back`() { trashAll(); yes(false) { ShakyMedia.files.remove(2L) }; m.restore(m.trash.map { it.first }); until("told") { m.message?.startsWith("2 files put back. Android didn't confirm 1 file.") == true } }

    private fun noClaimOfTrash(mood: ShakyMedia.Mood) { binAll(); yes(true) { ShakyMedia.mood = mood }; m.moveBin(m.overview!!.review, false, false); until("report") { m.report != null && m.busy == null }
        assertEquals(0, m.report!!.moved.size); assertEquals(3, m.report!!.failed.size); assertTrue(m.report!!.failed.all { "couldn't be checked" in it.why }); assertEquals("nothing forgotten", 3, m.lib.files.size)
        until("scan gave up") { m.scan.stage == Stage.IDLE }; ShakyMedia.mood = ShakyMedia.Mood.FINE; m.startScan(); until("next scan sorts it out") { m.lib.files.isEmpty() && m.scan.stage == Stage.IDLE }; assertEquals(3, m.db.also { it.flush() }.trashedIds().size) }
    @Test fun `trashing says unsure when the service throws`() = noClaimOfTrash(ShakyMedia.Mood.THROWS)
    @Test fun `trashing says unsure when the service is silent`() = noClaimOfTrash(ShakyMedia.Mood.SILENT)

    @Test fun `nothing is asked for when files can't be checked first`() { binAll(); var asked = false; m.ask = { asked = true; m.answered(true) }; ShakyMedia.mood = ShakyMedia.Mood.SILENT; m.moveBin(m.overview!!.review, false, false); until("told") { m.message != null && m.busy == null }; assertFalse(asked); assertNull(m.report); assertEquals(3, m.lib.bin.size) }
    @Test fun `a failed scan keeps the list`() { ShakyMedia.mood = ShakyMedia.Mood.SILENT; m.startScan(); until("gave up") { m.scan.stopped }; assertEquals(3, m.lib.files.size) }
}
