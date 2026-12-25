package com.kralnugames.filebyfile.core

const val DAY_MS = 86_400_000L
const val MB = 1_000_000L
const val GB = 1_000_000_000L

/**
 * How a file is reached. MEDIA goes to Android's trash and Android asks first. DOC (a picked folder or file) can only be deleted for good.
 * FILE is anything else, seen only with all-files access: it goes to Android's trash too, but Android doesn't ask, so the app must.
 * Saved by position, so only ever add to the end.
 */
enum class Source { MEDIA, DOC, FILE }

enum class FileType { IMAGE, VIDEO, AUDIO, DOCUMENT, OTHER }

/** Each file belongs to exactly one category, so the breakdown always adds up. */
enum class Category(val label: String) {
    PHOTOS("Photos"), VIDEOS("Videos"), SCREENSHOTS("Screenshots"), DOWNLOADS("Downloads"),
    DOCUMENTS("Documents"), AUDIO("Audio"), OTHER("Other visible files")
}

/**
 * One real file.
 * [id] is its content address. [key] is where it physically lives ("primary/dcim/camera/a.jpg", lower case), which is how the
 * same file seen through two doors is recognised as one file. A file whose real place is unknown has a null key and is never
 * treated as a duplicate of anything.
 */
data class FileItem(
    val id: String,
    val source: Source,
    val type: FileType,
    val name: String,
    val folder: String,
    val size: Long,
    val modified: Long,
    val added: Long = modified,
    val taken: Long? = null,
    val mime: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val favourite: Boolean = false,
    val key: String? = null,
) {
    val category: Category get() = when {
        inFolder("download") -> Category.DOWNLOADS
        source == Source.DOC || type == FileType.DOCUMENT -> Category.DOCUMENTS
        isScreenshot -> Category.SCREENSHOTS
        type == FileType.IMAGE -> Category.PHOTOS
        type == FileType.VIDEO -> Category.VIDEOS
        type == FileType.AUDIO -> Category.AUDIO
        else -> Category.OTHER
    }
    val isScreenshot: Boolean get() = type == FileType.IMAGE &&
        (folder.split('/').any { it.equals("screenshots", true) || it.equals("screenshot", true) } || name.startsWith("screenshot", true))
    /** Not in a place people put things themselves, so an app may well be relying on it. */
    val mayBelongToAnApp: Boolean get() = source == Source.FILE && !inFolder("Download") && !inFolder("Documents")
    val isCameraOriginal: Boolean get() = folder.startsWith("DCIM", true) && !isScreenshot
    /** When the thing was made. */
    val date: Long get() = taken?.takeIf { it > 0 } ?: modified
    /** The latest sign of life. Used for the "leave my recent files alone" window. */
    val lastTouched: Long get() = maxOf(modified, added, taken ?: 0)
    val pixels: Long get() = width.toLong() * height
    /** Changes if the file's place or contents change. Decisions are only honoured while this still matches. */
    val stamp: String = "${key ?: id}|$size|$modified"
    val isBoulder: Boolean get() = type == FileType.VIDEO && size >= 500 * MB

    fun inFolder(top: String) = folder.equals(top, true) || folder.startsWith("$top/", true)
}

/** What was worked out by reading a file. Cached against [FileItem.stamp]. */
data class Analysis(val sha256: String? = null, val look: LookHash? = null, val sharpness: Double? = null)

enum class Pile { KEEP, BIN, LATER }

/** [deferred] counts how many times a file has gone to Later. */
data class Decision(val pile: Pile, val at: Long, val stamp: String, val session: Long, val deferred: Int = 0)

data class Rules(
    val oldDays: Int = 182,
    val recentDays: Int = 30,
) {
    fun isOld(f: FileItem, now: Long) = now - f.date >= oldDays * DAY_MS
    fun isRecent(f: FileItem, now: Long) = now - f.lastTouched < recentDays * DAY_MS
}

/** Everything known right now. A fresh one is made whenever something changes; nothing in here is edited in place. */
class Library(
    val files: List<FileItem>,
    val analysis: Map<String, Analysis> = emptyMap(),
    decisions: Map<String, Decision> = emptyMap(),
    val protectedIds: Set<String> = emptySet(),
    val unprotectedFavourites: Set<String> = emptySet(),
    val rules: Rules = Rules(),
    val session: Long = 0,
    val now: Long,
    index: Map<String, FileItem>? = null,
) {
    val byId: Map<String, FileItem> = index ?: files.associateBy { it.id }
    /** The same files with newer decisions. Cheap enough to do on every tap. */
    fun with(decisions: Map<String, Decision> = this.decisions, session: Long = this.session) =
        Library(files, analysis, decisions, protectedIds, unprotectedFavourites, rules, session, now, byId)
    /** The same, but knowing only about some of the files. */
    fun only(which: (FileItem) -> Boolean) = Library(files.filter(which), analysis, decisions, protectedIds, unprotectedFavourites, rules, session, now)
    /** Decisions whose file has moved, changed or gone are dropped here, so an old "bin" can never land on a different file. */
    val decisions: Map<String, Decision> = decisions.filter { (id, d) -> byId[id]?.stamp == d.stamp }

    fun pileOf(id: String): Pile? = decisions[id]?.pile
    /** Protected by hand, or a gallery favourite that hasn't been explicitly unprotected. */
    fun isProtected(f: FileItem) = f.id in protectedIds || (f.favourite && f.id !in unprotectedFavourites)
    fun isRecent(f: FileItem) = rules.isRecent(f, now)
    fun isOld(f: FileItem) = rules.isOld(f, now)
    /** Later files sit out the session they were put aside in, then come back. */
    fun isUndecided(f: FileItem): Boolean { val d = decisions[f.id] ?: return true; return d.pile == Pile.LATER && d.session != session }
    /** May this file be put in front of the player to sort? */
    fun isSortable(f: FileItem, includeRecent: Boolean = false) = !isProtected(f) && isUndecided(f) && (includeRecent || !isRecent(f))
    /** How many are binned and how big they are, without going through every file. */
    val binned: Pair<Int, Long> by lazy { var n = 0; var size = 0L; for ((id, d) in this.decisions) if (d.pile == Pile.BIN) { n++; size += byId.getValue(id).size }; n to size }
    val bin: List<FileItem> by lazy { files.filter { this.decisions[it.id]?.pile == Pile.BIN } }
}
