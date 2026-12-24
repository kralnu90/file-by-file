package com.kralnugames.filebyfile

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import com.kralnugames.filebyfile.data.Db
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
        SQLiteDatabase.openDatabase(app.getDatabasePath("filebyfile.db").path, null, SQLiteDatabase.OPEN_READWRITE).run {
            execSQL("DROP TABLE trashed"); execSQL("CREATE TABLE trashed(id TEXT PRIMARY KEY, size INT, at INT)"); execSQL("INSERT INTO trashed VALUES('content://media/external_primary/images/media/7', 123, 456)")
            execSQL("INSERT INTO protect VALUES('a', 'primary/dcim/a.jpg|1|2', 1)"); version = 1; close() }
        val db = Db(app); val t = db.trashed().single(); assertEquals(123L, t.size); assertNull(t.name); assertEquals(listOf(t.id), db.trashedIds()); assertEquals("a", db.protection().single().first); assertEquals(2, db.readableDatabase.version); db.close()
    }
}
