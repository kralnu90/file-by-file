package com.kralnugames.filebyfile

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import com.kralnugames.filebyfile.core.*
import com.kralnugames.filebyfile.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

/** Installing over an older version keeps everything it remembered. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpgradeTest {
    @Test fun `what v0_2_0 saved survives`() {
        val app = RuntimeEnvironment.getApplication(); Db(app).run { writableDatabase; close() }
        // Turn it back into the database v0.2.0 made.
        old(app) {
            execSQL("DROP TABLE trashed"); execSQL("CREATE TABLE trashed(id TEXT PRIMARY KEY, size INT, at INT)"); execSQL("INSERT INTO trashed VALUES('content://media/external_primary/images/media/7', 123, 456)")
            execSQL("INSERT INTO protect VALUES('a', 'primary/dcim/a.jpg|1|2', 1)"); version = 1 }
        val db = Db(app); val t = db.trashed().single(); assertEquals(123L, t.size); assertNull(t.name); assertEquals(listOf(t.id), db.trashedIds()); assertEquals("a", db.protection().single().first); assertEquals(3, db.readableDatabase.version); db.close()
    }
    /** Undoes what version 3 added, then whatever [more] says. */
    private fun old(app: Application, more: SQLiteDatabase.() -> Unit) = SQLiteDatabase.openDatabase(app.getDatabasePath("filebyfile.db").path, null, SQLiteDatabase.OPEN_READWRITE).run {
        listOf("crate", "job", "jobfile", "session", "tile").forEach { execSQL("DROP TABLE $it") }; execSQL("CREATE TABLE session(id INTEGER PRIMARY KEY, mode INT, started INT, ended INT, recent INT, before TEXT, used INT)"); execSQL("CREATE TABLE tile(session INT, seq INT, wave INT, ids TEXT, keeper TEXT, slot INT, PRIMARY KEY(session, seq))"); more(); close() }
    @Test fun `a tidy begun in v0_4_0 carries on`() {
        val app = RuntimeEnvironment.getApplication(); Db(app).run { writableDatabase; close() }
        old(app) { execSQL("INSERT INTO session VALUES(5, 1, 100, NULL, 1, '3,p,60', 999)"); execSQL("INSERT INTO tile VALUES(5, 0, 1, 'a\nb', 'a', 7)"); execSQL("INSERT INTO tile VALUES(5, 1, 5, 'c', NULL, -1)"); execSQL("INSERT INTO decision VALUES('c', 1, 5, 's', 5, 0)"); version = 2 }
        val db = Db(app); val s = db.openSessions().single(); assertEquals(Mode.BIG, s.mode); assertTrue(s.includeRecent && s.scope.isEmpty() && s.before == "3,p,60"); assertEquals(listOf(Tile(0, Wave.DUPLICATES, listOf("a", "b"), "a", 7), Tile(1, Wave.REST, listOf("c"))), db.tiles(5)); assertEquals(1, db.decisions().size); assertEquals(1, db.history().single().let { it.session.id - 4 }); assertNull(db.unfinishedJob()); db.close()
    }
    @Test fun `a crate of thirty thousand files is remembered`() {
        val db = Db(RuntimeEnvironment.getApplication()); val ids = (1..30_000).map { "content://media/external_primary/file/${1_000_000_000L + it}" }; val c = Tile(0, Wave.FOLDERS, ids, folder = "Download/Old Game", slot = 3); val one = Tile(1, Wave.CONTENTS, listOf("x"))
        db.startSession(SavedSession(9, Mode.FOLDER, 1, null, true, "", listOf("Download/Old Game", "Music")), listOf(c, one), 1); db.moveTiles(9, listOf(c.copy(slot = 8))); db.flush()
        assertEquals(listOf(c.copy(slot = 8), one), db.tiles(9)); assertEquals(listOf("Download/Old Game", "Music"), db.openSessions().single().scope)
        db.swapTile(9, 0, listOf(Tile(-1, Wave.OPENED, listOf("y")))); db.flush(); assertEquals(listOf(-1, 1), db.tiles(9).map { it.seq }); db.endSession(9, 2); db.flush(); assertTrue(db.tiles(9).isEmpty()); db.close()
    }
}
