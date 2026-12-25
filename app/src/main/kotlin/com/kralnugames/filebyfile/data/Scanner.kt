package com.kralnugames.filebyfile.data

import android.Manifest.permission.*
import android.app.usage.StorageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import com.kralnugames.filebyfile.core.*

enum class Access { ALL, SOME, NONE }
data class Sight(val photos: Access, val videos: Access, val audio: Access, val folders: List<Grant>, val everything: Boolean = false) {
    val anything get() = everything || photos != Access.NONE || videos != Access.NONE || audio != Access.NONE || folders.isNotEmpty()
    val partial get() = photos == Access.SOME || videos == Access.SOME
}
data class Grant(val uri: Uri, val label: String, val isFolder: Boolean)

/** Android's file service didn't answer. That means "don't know", and must never be read as "no such file". */
class NoAnswer(cause: Throwable? = null) : java.io.IOException("Android's file service didn't answer", cause)

/** Asks Android something a few times over, because its media service can fall over and come back within a second or two. */
fun <T : Any> askAndroid(tries: Int = 4, wait: Long = 500, ask: () -> T?): T {
    var why: Throwable? = null
    repeat(tries) { i ->
        if (i > 0) Thread.sleep(wait * i)
        try { ask()?.let { return it } } catch (e: SecurityException) { throw e } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: RuntimeException) { why = e }
    }
    throw NoAnswer(why)
}

/** Reads the list of files Android lets the app see. Never opens, changes or removes one. */
class Scanner(private val ctx: Context) {
    private val cr = ctx.contentResolver
    private fun has(p: String) = ctx.checkSelfPermission(p) == PERMISSION_GRANTED

    fun sight(): Sight {
        val folders = cr.persistedUriPermissions.filter { it.isReadPermission }.map { g -> Grant(g.uri, label(g.uri), DocumentsContract.isTreeUri(g.uri)) }.sortedBy { !it.isFolder }
        if (everything()) return Sight(Access.ALL, Access.ALL, Access.ALL, folders, true)
        if (Build.VERSION.SDK_INT < 33) { val a = if (has(READ_EXTERNAL_STORAGE)) Access.ALL else Access.NONE; return Sight(a, a, a, folders) }
        val some = Build.VERSION.SDK_INT >= 34 && has(READ_MEDIA_VISUAL_USER_SELECTED)
        fun a(p: String) = if (has(p)) Access.ALL else if (some) Access.SOME else Access.NONE
        return Sight(a(READ_MEDIA_IMAGES), a(READ_MEDIA_VIDEO), if (has(READ_MEDIA_AUDIO)) Access.ALL else Access.NONE, folders)
    }
    private fun label(u: Uri): String {
        val id = if (DocumentsContract.isTreeUri(u)) DocumentsContract.getTreeDocumentId(u) else DocumentsContract.getDocumentId(u)
        return id.substringAfter(':').ifEmpty { id }.let { if (it.all(Char::isDigit)) "Picked file" else it.removePrefix("/storage/emulated/0/") }
    }

    fun totals(): StorageTotals { val s = ctx.getSystemService(StorageStatsManager::class.java); return StorageTotals(s.getTotalBytes(StorageManager.UUID_DEFAULT), s.getFreeBytes(StorageManager.UUID_DEFAULT)) }
    /** Moves on whenever Android's media list changes, so an unchanged phone doesn't need another scan. */
    fun generation(): String = try { "${MediaStore.getVersion(ctx)}/${MediaStore.getGeneration(ctx, VOLUME)}" } catch (e: Exception) { "?" }

    /** [onFound] is called as files turn up. Throws if the caller cancels from inside it. */
    fun media(onFound: (List<FileItem>) -> Unit): List<FileItem> {
        val s = sight(); val types = buildList {
            if (s.photos != Access.NONE) add(FileColumns.MEDIA_TYPE_IMAGE); if (s.videos != Access.NONE) add(FileColumns.MEDIA_TYPE_VIDEO); if (s.audio != Access.NONE) add(FileColumns.MEDIA_TYPE_AUDIO) }
        if (types.isEmpty()) return emptyList()
        // Folders are in Android's list too, but have no type of their own.
        val where = "${FileColumns.MEDIA_TYPE} IN (${types.joinToString(",")})" + if (s.everything) " OR ${FileColumns.MIME_TYPE} IS NOT NULL" else ""
        fun List<FileItem>.tidyable() = filter { it.source != Source.FILE || !PathKey.leaveAlone(it.folder, it.name) }
        return query(where, MediaStore.MATCH_EXCLUDE) { l -> l.tidyable().let { if (it.isNotEmpty()) onFound(it) } }.tidyable()
    }

    /** The current truth about particular files, straight from Android. Missing entries are gone, trashed or out of sight. */
    fun fresh(files: Collection<FileItem>, /** How many have been asked about so far. */ asked: (Int) -> Unit = {}): Map<String, FileItem> {
        val out = HashMap<String, FileItem>(); var n = 0
        files.filter { it.source != Source.DOC }.map { ContentUris.parseId(Uri.parse(it.id)) }.chunked(500).forEach { l -> query("${FileColumns._ID} IN (${l.joinToString(",")})", MediaStore.MATCH_EXCLUDE) {}.forEach { out[it.id] = it }; n += l.size; asked(n) }
        files.filter { it.source == Source.DOC }.forEach { f -> doc(Uri.parse(f.id))?.let { out[f.id] = it }; n++; if (n % 100 == 0) asked(n) }
        return out
    }
    /** Without all-files access Android won't talk about these at all, which isn't the same as them being gone. */
    fun canAsk(id: String) = everything() || !id.startsWith(FILES)
    /** Which of these are in Android's trash right now, with the time Android will clear each one. */
    fun inTrash(ids: Collection<String>): Map<String, Pair<FileItem, Long>> = HashMap<String, Pair<FileItem, Long>>().apply {
        ids.filter { it.startsWith("content://media/") }.map { ContentUris.parseId(Uri.parse(it)) }.chunked(500).forEach { l ->
            query("${FileColumns._ID} IN (${l.joinToString(",")})", MediaStore.MATCH_ONLY, each = { f, c -> put(f.id, f to c.getLong(c.getColumnIndexOrThrow(FileColumns.DATE_EXPIRES)) * 1000) }) {} }
    }

    /**
     * Finds files by where they live, for when Android has given them a new address (it does when it rebuilds its list).
     * Same folder, name and size, or it isn't the same file. The answer goes by the old address.
     */
    fun byPlace(notes: Collection<TrashNote>, trashed: Boolean): Map<String, Pair<FileItem, Long>> = HashMap<String, Pair<FileItem, Long>>().apply {
        notes.filter { it.name != null && it.folder != null }.groupBy { it.folder!! }.forEach { (folder, l) ->
            val there = HashMap<Pair<String, Long>, Pair<FileItem, Long>>()
            query("${FileColumns.RELATIVE_PATH} = '${(folder + "/").replace("'", "''")}'", if (trashed) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE, each = { f, c -> there[f.name to f.size] = f to c.getLong(c.getColumnIndexOrThrow(FileColumns.DATE_EXPIRES)) * 1000 }) {}
            l.forEach { n -> there[n.name!! to n.size]?.let { put(n.id, it) } }
        }
    }
    /** Which of these are in the trash, whatever Android calls them now. Keyed by the address they had. */
    fun findInTrash(files: List<FileItem>): Map<String, FileItem> { val t = inTrash(files.map { it.id }); return t.mapValues { it.value.first } + byPlace(files.filter { it.id !in t }.map(::note), true).mapValues { it.value.first } }
    /** Which of these are back in place. */
    fun findInPlace(files: List<FileItem>): Set<String> { val t = fresh(files).keys; return t + byPlace(files.filter { it.id !in t }.map(::note), false).keys }
    private fun note(f: FileItem) = TrashNote(f.id, f.size, 0, f.name, f.folder)

    private fun query(where: String, trashed: Int, onFound: (List<FileItem>) -> Unit) = query(where, trashed, { _, _ -> }, onFound)
    private fun query(where: String, trashed: Int, each: (FileItem, Cursor) -> Unit, onFound: (List<FileItem>) -> Unit): List<FileItem> = askAndroid {
        val args = Bundle().apply { putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, where); putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, trashed) }
        val out = ArrayList<FileItem>(); val all = everything()
        cr.query(MediaStore.Files.getContentUri(VOLUME), COLS, args, null)?.let { it.use { c ->
            var from = 0
            while (c.moveToNext()) {
                val type = when (c.getInt(1)) { FileColumns.MEDIA_TYPE_IMAGE -> FileType.IMAGE; FileColumns.MEDIA_TYPE_VIDEO -> FileType.VIDEO; FileColumns.MEDIA_TYPE_AUDIO -> FileType.AUDIO; else -> if (!all) continue else null }
                val base = when (type) { null -> MediaStore.Files.getContentUri(VOLUME); FileType.IMAGE -> MediaStore.Images.Media.getContentUri(VOLUME); FileType.VIDEO -> MediaStore.Video.Media.getContentUri(VOLUME); else -> MediaStore.Audio.Media.getContentUri(VOLUME) }
                val name = c.getString(2) ?: "unnamed"; val folder = c.getString(3).orEmpty().trim('/')
                val f = FileItem(ContentUris.withAppendedId(base, c.getLong(0)).toString(), if (type == null) Source.FILE else Source.MEDIA, type ?: typeOf(c.getString(8).orEmpty()), name, folder, c.getLong(4), c.getLong(5) * 1000, c.getLong(6) * 1000, c.getLong(7).takeIf { it > 0 },
                    c.getString(8).orEmpty(), c.getInt(9), c.getInt(10), c.getInt(11) == 1, PathKey.of("primary", folder, name))
                out += f; each(f, c)
                if (out.size - from >= 100) { onFound(out.subList(from, out.size).toList()); from = out.size }
            }
            if (out.size > from) onFound(out.subList(from, out.size).toList())
            out
        } }
    }

    /** Everything inside the folders and files picked by hand. */
    fun documents(onFound: (List<FileItem>) -> Unit): List<FileItem> {
        val out = ArrayList<FileItem>()
        for (g in sight().folders) try {
            if (!g.isFolder) { (try { doc(g.uri) } catch (e: NoAnswer) { null })?.let { out += it; onFound(listOf(it)) }; continue }
            val dirs = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(g.uri)))
            while (dirs.isNotEmpty()) {
                val here = ArrayList<FileItem>()
                cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(g.uri, dirs.removeFirst()), DOC_COLS, null, null, null)?.use { c ->
                    while (c.moveToNext()) if (c.getString(2) == Document.MIME_TYPE_DIR) dirs += c.getString(0) else here += item(DocumentsContract.buildDocumentUriUsingTree(g.uri, c.getString(0)), c)
                }
                if (here.isNotEmpty()) { out += here; onFound(here) }
            }
        } catch (e: SecurityException) { /* the folder was moved or access was withdrawn: simply not visible */ } catch (e: IllegalArgumentException) { /* the folder is gone */ }
        return out
    }
    /** Null means it isn't there: the documents service throws for a missing file, and gives no cursor at all only when it has died. */
    private fun doc(u: Uri): FileItem? = try { (cr.query(u, DOC_COLS, null, null, null) ?: throw NoAnswer()).use { if (it.moveToFirst()) item(u, it) else null } } catch (e: NoAnswer) { throw e } catch (e: Exception) { null }
    private fun item(u: Uri, c: Cursor): FileItem {
        val id = c.getString(0); val shown = c.getString(1) ?: "unnamed"; val mime = c.getString(2).orEmpty()
        val place = if (u.authority == EXTERNAL) PathKey.fromDocId(id) else if (id.startsWith("raw:")) PathKey.fromRawDocId(id) else null
        val type = typeOf(mime)
        return FileItem(u.toString(), Source.DOC, type, place?.third ?: shown, place?.second ?: "Download", if (c.isNull(3)) 0 else c.getLong(3), if (c.isNull(4)) 0 else c.getLong(4), mime = mime, key = place?.let { PathKey.of(it.first, it.second, it.third) })
    }

    private fun typeOf(mime: String) = when { mime.startsWith("image/") -> FileType.IMAGE; mime.startsWith("video/") -> FileType.VIDEO; mime.startsWith("audio/") -> FileType.AUDIO; mime.startsWith("text/") || mime.startsWith("application/") && mime != "application/octet-stream" -> FileType.DOCUMENT; else -> FileType.OTHER }

    companion object {
        const val VOLUME = MediaStore.VOLUME_EXTERNAL_PRIMARY
        internal const val FILES = "content://media/$VOLUME/file/"
        /** All-files access. Tests swap this out. */
        internal var everything: () -> Boolean = { android.os.Environment.isExternalStorageManager() }
        const val EXTERNAL = "com.android.externalstorage.documents"
        const val DOWNLOADS = "com.android.providers.downloads.documents"
        private val COLS = arrayOf(FileColumns._ID, FileColumns.MEDIA_TYPE, FileColumns.DISPLAY_NAME, FileColumns.RELATIVE_PATH, FileColumns.SIZE, FileColumns.DATE_MODIFIED, FileColumns.DATE_ADDED, FileColumns.DATE_TAKEN, FileColumns.MIME_TYPE, FileColumns.WIDTH, FileColumns.HEIGHT, FileColumns.IS_FAVORITE, FileColumns.DATE_EXPIRES)
        private val DOC_COLS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)

        /** Only this phone's own storage. Cloud drives and SD cards are politely refused. */
        fun refusal(u: Uri): String? {
            val tree = DocumentsContract.isTreeUri(u); val id = if (tree) DocumentsContract.getTreeDocumentId(u) else DocumentsContract.getDocumentId(u)
            return when {
                u.authority == EXTERNAL && (id.startsWith("primary:") || id.startsWith("home:")) -> null
                u.authority == EXTERNAL -> "That's on a memory card. This version only tidies the phone's own storage."
                !tree && u.authority == DOWNLOADS && (id.startsWith("raw:") || id.startsWith("msf:")) -> null
                else -> "That isn't stored on this phone, so tidying it wouldn't free any space here."
            }
        }
    }
}
