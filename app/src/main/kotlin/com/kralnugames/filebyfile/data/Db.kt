package com.kralnugames.filebyfile.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.kralnugames.filebyfile.core.*
import java.util.concurrent.Executors

data class CachedAnalysis(val quick: String?, val a: Analysis, val looked: Boolean)
data class SavedSession(val id: Long, val mode: Mode, val started: Long, val ended: Long?, val includeRecent: Boolean, val before: String, val scope: List<String> = emptyList())
data class TrashEvent(val at: Long, val session: Long, val count: Int, val size: Long, val permanent: Boolean)
data class HistoryRow(val session: SavedSession, val kept: Int, val binned: Int, val later: Int, val trashed: Int, val trashedSize: Long, val usedThen: Long)

/** A file that went to the trash: its address then, and where it lived, because Android can give it a new address. */
data class TrashNote(val id: String, val size: Long, val at: Long, val name: String?, val folder: String?)

/** A lot of files on their way somewhere. Written down before the first one moves, so a move cut short can be accounted for file by file. */
enum class JobKind { TRASH, DELETE, RESTORE }
data class MoveJob(val id: Long, val kind: JobKind, val session: Long, val freeBefore: Long, /** True once a file has been seen to arrive. */ val files: List<Pair<FileItem, Boolean>>)

/** Everything the app remembers, on this phone only. All writes go through one queue, in order. */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "filebyfile.db", null, 3), DecisionStore {
    private val queue = Executors.newSingleThreadExecutor { Thread(it, "db") }
    init { setWriteAheadLoggingEnabled(true) }

    override fun onCreate(d: SQLiteDatabase) = listOf(
        "CREATE TABLE file(id TEXT PRIMARY KEY, source INT, type INT, name TEXT, folder TEXT, size INT, modified INT, added INT, taken INT, mime TEXT, w INT, h INT, fav INT, key TEXT)",
        "CREATE TABLE analysis(stamp TEXT PRIMARY KEY, quick TEXT, sha TEXT, across INT, down INT, rgb INT, detail INT, sharp REAL, looked INT)",
        "CREATE TABLE decision(id TEXT PRIMARY KEY, pile INT, at INT, stamp TEXT, session INT, deferred INT)",
        "CREATE TABLE undo(seq INT, label TEXT, id TEXT, pile INT, at INT, stamp TEXT, session INT, deferred INT)",
        "CREATE INDEX undo_seq ON undo(seq)",
        "CREATE TABLE protect(id TEXT PRIMARY KEY, stamp TEXT, state INT)",
        "CREATE TABLE choice(sha TEXT PRIMARY KEY, id TEXT)",
        "CREATE TABLE session(id INTEGER PRIMARY KEY, mode INT, started INT, ended INT, recent INT, before TEXT, used INT, scope TEXT)",
        "CREATE TABLE tile(session INT, seq INT, wave INT, ids TEXT, keeper TEXT, slot INT, folder TEXT, PRIMARY KEY(session, seq))",
        "CREATE TABLE tally(session INT, pile INT, id TEXT, PRIMARY KEY(session, id))",
        "CREATE TABLE trashed(id TEXT PRIMARY KEY, size INT, at INT, name TEXT, folder TEXT)",
        "CREATE TABLE event(at INT, session INT, count INT, size INT, permanent INT)",
    ).plus(NEW_IN_3).forEach(d::execSQL)
    override fun onUpgrade(d: SQLiteDatabase, from: Int, to: Int) { if (from < 2) listOf("name", "folder").forEach { d.execSQL("ALTER TABLE trashed ADD COLUMN $it TEXT") }
        if (from < 3) (listOf("ALTER TABLE session ADD COLUMN scope TEXT", "ALTER TABLE tile ADD COLUMN folder TEXT") + NEW_IN_3).forEach(d::execSQL) }

    private fun write(block: SQLiteDatabase.() -> Unit) { queue.execute { writableDatabase.run { beginTransaction(); try { block(); setTransactionSuccessful() } finally { endTransaction() } } } }
    /** Waits for everything queued so far to reach the disk. */
    fun flush() { queue.submit {}.get() }
    private fun <T> rows(sql: String, vararg args: String, f: Cursor.() -> T): List<T> = readableDatabase.rawQuery(sql, args).use { c -> ArrayList<T>(c.count).apply { while (c.moveToNext()) add(c.f()) } }
    private fun Cursor.str(i: Int): String? = if (isNull(i)) null else getString(i)
    private fun Cursor.lng(i: Int): Long? = if (isNull(i)) null else getLong(i)
    private fun values(vararg p: Pair<String, Any?>) = ContentValues(p.size).apply { p.forEach { (k, v) -> when (v) { null -> putNull(k); is String -> put(k, v); is Long -> put(k, v); is Int -> put(k, v); is Double -> put(k, v); is Boolean -> put(k, if (v) 1 else 0) } } }
    private fun SQLiteDatabase.put(table: String, vararg p: Pair<String, Any?>) { insertWithOnConflict(table, null, values(*p), SQLiteDatabase.CONFLICT_REPLACE) }

    // ---- index ----
    fun saveFiles(files: List<FileItem>) = write {
        delete("file", null, null)
        files.forEach { f -> put("file", "id" to f.id, "source" to f.source.ordinal, "type" to f.type.ordinal, "name" to f.name, "folder" to f.folder, "size" to f.size, "modified" to f.modified, "added" to f.added, "taken" to f.taken, "mime" to f.mime, "w" to f.width, "h" to f.height, "fav" to f.favourite, "key" to f.key) }
    }
    fun files() = rows("SELECT id,source,type,name,folder,size,modified,added,taken,mime,w,h,fav,key FROM file") {
        FileItem(getString(0), Source.entries[getInt(1)], FileType.entries[getInt(2)], getString(3), getString(4), getLong(5), getLong(6), getLong(7), lng(8), getString(9), getInt(10), getInt(11), getInt(12) == 1, str(13)) }

    fun saveAnalysis(stamp: String, c: CachedAnalysis) = write { put("analysis", "stamp" to stamp, "quick" to c.quick, "sha" to c.a.sha256, "across" to c.a.look?.across, "down" to c.a.look?.down, "rgb" to c.a.look?.rgb, "detail" to c.a.look?.detail, "sharp" to c.a.sharpness, "looked" to c.looked) }
    fun analysis(): Map<String, CachedAnalysis> = rows("SELECT stamp,quick,sha,across,down,rgb,detail,sharp,looked FROM analysis") {
        getString(0) to CachedAnalysis(str(1), Analysis(str(2), lng(3)?.let { LookHash(it, getLong(4), getInt(5), getInt(6)) }, if (isNull(7)) null else getDouble(7)), getInt(8) == 1) }.toMap()

    // ---- decisions ----
    private fun decision(c: Cursor, i: Int) = if (c.isNull(i)) null else Decision(Pile.entries[c.getInt(i)], c.getLong(i + 1), c.getString(i + 2), c.getLong(i + 3), c.getInt(i + 4))
    private fun cols(d: Decision?) = arrayOf<Pair<String, Any?>>("pile" to d?.pile?.ordinal, "at" to d?.at, "stamp" to d?.stamp, "session" to d?.session, "deferred" to d?.deferred)
    private fun SQLiteDatabase.putDecisions(m: Map<String, Decision?>) = m.forEach { (id, d) ->
        if (d == null) { untally(id); delete("decision", "id=?", arrayOf(id)) }
        else { put("decision", "id" to id, *cols(d)); put("tally", "session" to d.session, "pile" to d.pile.ordinal, "id" to id) }
    }
    /** Takes a file's current decision out of its session's counts. */
    private fun SQLiteDatabase.untally(id: String) = execSQL("DELETE FROM tally WHERE id=? AND session=(SELECT session FROM decision WHERE id=?)", arrayOf(id, id))
    fun decisions(): Map<String, Decision> = rows("SELECT id,pile,at,stamp,session,deferred FROM decision ORDER BY at") { getString(0) to decision(this, 1)!! }.toMap()
    fun journal(): List<UndoStep> = rows("SELECT seq,label,id,pile,at,stamp,session,deferred FROM undo ORDER BY seq") { Triple(getLong(0), getString(1), getString(2) to decision(this, 3)) }
        .groupBy { it.first }.map { (s, l) -> UndoStep(s, l[0].second, l.associate { it.third }) }
    override fun save(changed: Map<String, Decision?>, journal: UndoStep) = write { putDecisions(changed); journal.before.forEach { (id, d) -> insert("undo", null, values("seq" to journal.seq, "label" to journal.label, "id" to id, *cols(d))) } }
    override fun undone(restored: Map<String, Decision?>, step: UndoStep) = write { restored.keys.forEach { untally(it) }; putDecisions(restored); delete("undo", "seq=?", arrayOf("${step.seq}")) }
    override fun forget(ids: Collection<String>) = write { ids.forEach { delete("decision", "id=?", arrayOf(it)) } }
    override fun clearJournal() = write { delete("undo", null, null) }

    // ---- protection and chosen copies ----
    fun protect(f: FileItem, on: Boolean) = write { put("protect", "id" to f.id, "stamp" to f.stamp, "state" to if (on) 1 else -1) }
    fun protection() = rows("SELECT id,stamp,state FROM protect") { Triple(getString(0), getString(1), getInt(2)) }
    fun choose(sha: String, id: String) = write { put("choice", "sha" to sha, "id" to id) }
    fun choices() = rows("SELECT sha,id FROM choice") { getString(0) to getString(1) }.toMap()

    // ---- sessions ----
    fun startSession(s: SavedSession, tiles: List<Tile>, used: Long) = write {
        execSQL("UPDATE session SET ended=? WHERE ended IS NULL AND mode=?", arrayOf<Any>(s.started, s.mode.ordinal)); listOf("tile", "crate").forEach { execSQL("DELETE FROM $it WHERE session IN (SELECT id FROM session WHERE ended IS NOT NULL)") }
        put("session", "id" to s.id, "mode" to s.mode.ordinal, "started" to s.started, "ended" to null, "recent" to s.includeRecent, "before" to s.before, "used" to used, "scope" to s.scope.joinToString("\n")); saveTiles(this, s.id, tiles, true)
    }
    /** A crate can hold tens of thousands of files, more than fits in one row, so its list is kept in parts and only written when it's [new]. */
    private fun saveTiles(d: SQLiteDatabase, s: Long, tiles: List<Tile>, new: Boolean) = tiles.forEach { t ->
        d.put("tile", "session" to s, "seq" to t.seq, "wave" to t.wave.ordinal, "ids" to if (t.isCrate) "" else t.ids.joinToString("\n"), "keeper" to t.keeper, "slot" to t.slot, "folder" to t.folder)
        if (new && t.isCrate) t.ids.chunked(1000).forEachIndexed { i, l -> d.put("crate", "session" to s, "seq" to t.seq, "part" to i, "ids" to l.joinToString("\n")) } }
    /** One tile out, others in its place. */
    fun swapTile(s: Long, seq: Int, tiles: List<Tile>) = write { listOf("tile", "crate").forEach { delete(it, "session=? AND seq=?", arrayOf("$s", "$seq")) }; saveTiles(this, s, tiles, true) }
    fun moveTiles(s: Long, tiles: List<Tile>) { if (tiles.isNotEmpty()) write { saveTiles(this, s, tiles, false) } }
    fun setBefore(s: Long, before: String) = write { execSQL("UPDATE session SET before=? WHERE id=?", arrayOf<Any>(before, s)) }
    fun endSession(s: Long, at: Long) = write { execSQL("UPDATE session SET ended=? WHERE id=?", arrayOf<Any>(at, s)); listOf("tile", "crate").forEach { delete(it, "session=?", arrayOf("$s")) } }
    fun tiles(s: Long): List<Tile> { val inside = HashMap<Int, ArrayList<String>>(); rows("SELECT seq,ids FROM crate WHERE session=? ORDER BY seq,part", "$s") { inside.getOrPut(getInt(0)) { ArrayList() } += getString(1).split('\n') }
        return rows("SELECT seq,wave,ids,keeper,slot,folder FROM tile WHERE session=? ORDER BY seq", "$s") { Tile(getInt(0), Wave.entries[getInt(1)], str(5)?.let { inside[getInt(0)].orEmpty() } ?: getString(2).split('\n'), str(3), getInt(4), str(5)) } }
    private fun Cursor.session() = SavedSession(getLong(0), Mode.entries[getInt(1)], getLong(2), lng(3), getInt(4) == 1, getString(5), str(6)?.takeIf { it.isNotEmpty() || mode() == Mode.FOLDER }?.split('\n').orEmpty())
    private fun Cursor.mode() = Mode.entries[getInt(1)]
    fun openSessions() = rows("SELECT id,mode,started,ended,recent,before,scope FROM session WHERE ended IS NULL ORDER BY id") { session() }
    fun lastSessionId() = rows("SELECT IFNULL(MAX(id),0) FROM session") { getLong(0) }.first()
    fun history() = rows("""SELECT s.id,s.mode,s.started,s.ended,s.recent,s.before,s.scope,
        (SELECT COUNT(*) FROM tally t WHERE t.session=s.id AND pile=0),(SELECT COUNT(*) FROM tally t WHERE t.session=s.id AND pile=1),(SELECT COUNT(*) FROM tally t WHERE t.session=s.id AND pile=2),
        (SELECT IFNULL(SUM(count),0) FROM event e WHERE e.session=s.id),(SELECT IFNULL(SUM(size),0) FROM event e WHERE e.session=s.id),s.used FROM session s ORDER BY s.id DESC LIMIT 100""") {
        HistoryRow(session(), getInt(7), getInt(8), getInt(9), getInt(10), getLong(11), getLong(12)) }

    // ---- trash log ----
    fun logTrash(e: TrashEvent, files: List<FileItem>) = write { put("event", "at" to e.at, "session" to e.session, "count" to e.count, "size" to e.size, "permanent" to e.permanent); if (!e.permanent) files.forEach { trashedRow(it, e.at) } }
    private fun SQLiteDatabase.trashedRow(f: FileItem, at: Long) = put("trashed", "id" to f.id, "size" to f.size, "at" to at, "name" to f.name, "folder" to f.folder)
    fun trashedIds() = rows("SELECT id FROM trashed ORDER BY at DESC, size DESC") { getString(0) }
    /** Everything put in the trash and not yet seen to come out. Name and folder are empty for ones from before they were kept. */
    fun trashed() = rows("SELECT id,size,at,name,folder FROM trashed ORDER BY at DESC, size DESC") { TrashNote(getString(0), getLong(1), getLong(2), str(3), str(4)) }
    fun retrash(old: TrashNote, now: FileItem) = write { delete("trashed", "id=?", arrayOf(old.id)); trashedRow(now, old.at) }
    fun untrash(ids: Collection<String>) = write { ids.forEach { delete("trashed", "id=?", arrayOf(it)) } }

    // ---- moves under way ----
    /** Returns once the whole list is safely on the disk. Nothing may move before that. */
    fun startJob(kind: JobKind, session: Long, freeBefore: Long, files: List<FileItem>): Long { val id = System.currentTimeMillis()
        write { put("job", "id" to id, "kind" to kind.ordinal, "session" to session, "free" to freeBefore); files.forEach { f -> put("jobfile", "job" to id, "id" to f.id, "source" to f.source.ordinal, "type" to f.type.ordinal, "name" to f.name, "folder" to f.folder, "size" to f.size, "modified" to f.modified, "done" to 0) } }
        flush(); return id }
    fun jobDone(job: Long, ids: Collection<String>) = write { ids.forEach { execSQL("UPDATE jobfile SET done=1 WHERE job=? AND id=?", arrayOf<Any>(job, it)) } }
    fun endJob(job: Long) = write { delete("job", "id=?", arrayOf("$job")); delete("jobfile", "job=?", arrayOf("$job")) }
    fun unfinishedJob(): MoveJob? = rows("SELECT id,kind,session,free FROM job ORDER BY id LIMIT 1") { MoveJob(getLong(0), JobKind.entries[getInt(1)], getLong(2), getLong(3), emptyList()) }.firstOrNull()?.let { j ->
        j.copy(files = rows("SELECT id,source,type,name,folder,size,modified,done FROM jobfile WHERE job=?", "${j.id}") { FileItem(getString(0), Source.entries[getInt(1)], FileType.entries[getInt(2)], getString(3), getString(4), getLong(5), getLong(6)) to (getInt(7) == 1) }) }

    // ---- starting over. None of this touches a real file. ----
    fun resetDecisions() = write { listOf("decision", "undo", "tile", "crate", "choice").forEach { delete(it, null, null) }; execSQL("UPDATE session SET ended=started WHERE ended IS NULL") }
    fun wipe() = write { listOf("file", "analysis", "decision", "undo", "protect", "choice", "session", "tile", "crate", "tally", "trashed", "event", "job", "jobfile").forEach { delete(it, null, null) } }

    private companion object { val NEW_IN_3 = listOf("CREATE TABLE crate(session INT, seq INT, part INT, ids TEXT, PRIMARY KEY(session, seq, part))", "CREATE TABLE job(id INTEGER PRIMARY KEY, kind INT, session INT, free INT)",
        "CREATE TABLE jobfile(job INT, id TEXT, source INT, type INT, name TEXT, folder TEXT, size INT, modified INT, done INT, PRIMARY KEY(job, id))") }
}
