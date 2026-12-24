package com.kralnugames.filebyfile.core

/**
 * Works out where a file physically lives, so a photo seen both by the gallery scan and inside a picked folder counts once.
 * Without this the two views would look like "exact duplicates" and binning the "copy" would delete the only one.
 */
object PathKey {
    /** Android's shared storage ignores upper/lower case, so keys do too. */
    fun of(volume: String, folder: String, name: String): String {
        val v = when (volume.lowercase()) { "external_primary", "external", "primary" -> "primary"; else -> volume.lowercase() }
        return (listOf(v) + folder.split('/').filter { it.isNotEmpty() } + name).joinToString("/").lowercase()
    }

    /** "primary:Documents/Bills/a.pdf" -> folder "Documents/Bills", name "a.pdf". Null if it isn't on a plain storage volume. */
    fun fromDocId(docId: String): Triple<String, String, String>? {
        val volume = docId.substringBefore(':', "")
        val path = docId.substringAfter(':', "").trim('/')
        if (volume.isEmpty() || path.isEmpty() || volume in setOf("msf", "raw", "msd", "image", "video", "audio", "document")) return null
        if (volume == "home") return fromDocId("primary:Documents/$path") // some phones give the Documents folder its own name
        return Triple(volume, path.substringBeforeLast('/', ""), path.substringAfterLast('/'))
    }

    /** "raw:/storage/emulated/0/Download/a.pdf", as the Downloads provider sometimes gives. */
    fun fromRawDocId(docId: String): Triple<String, String, String>? {
        val p = docId.removePrefix("raw:")
        val rel = Regex("^/storage/emulated/\\d+/(.+)$").find(p)?.groupValues?.get(1) ?: return null
        return Triple("primary", rel.substringBeforeLast('/', ""), rel.substringAfterLast('/'))
    }

    /**
     * Things all-files access would show that nobody should be asked to tidy: hidden files, anything under Android/, and app backups
     * and databases (a chat backup looks like clutter and isn't). They're left out altogether, so they can't be binned by mistake.
     */
    fun leaveAlone(folder: String, name: String): Boolean {
        val p = folder.split('/').filter { it.isNotEmpty() }
        return name.startsWith(".") || p.any { it.startsWith(".") || it.lowercase() in APP_FOLDERS } || p.firstOrNull().equals("Android", true) ||
            APP_ENDINGS.any { name.endsWith(it, true) } || Regex("(?i)\\.crypt\\d*$").containsMatchIn(name)
    }
    private val APP_FOLDERS = setOf("backup", "backups", "database", "databases")
    private val APP_ENDINGS = listOf(".db", ".db-wal", ".db-shm", ".db-journal", ".sqlite", ".sqlite3", ".kdbx", ".bak")

    /** One entry per physical file. A view that leads to the trash wins over one that would mean deleting for good. */
    fun mergeViews(files: List<FileItem>): List<FileItem> {
        val seen = HashSet<String>()
        return files.sortedBy { when (it.source) { Source.MEDIA -> 0; Source.FILE -> 1; Source.DOC -> 2 } }.filter { it.key == null || seen.add(it.key) }
    }
}
