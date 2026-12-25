package com.kralnugames.filebyfile.core

/**
 * A folder with everything inside it, however deep. [loose] is how many files sit directly in it. [inside] are the folders one step down that hold something.
 * The empty path is the phone's main storage, and only ever means the files lying loose in it, never the whole phone.
 */
class FolderInfo(val path: String, val count: Int, val size: Long, val oldest: Long, val newest: Long, val small: Int, val loose: Int, val types: Map<FileType, Int>, val inside: List<String>) {
    val name: String get() = path.substringAfterLast('/').ifEmpty { "Loose in main storage" }
    /** "81% pictures, 12% audio, 7% other". The commonest few, rounded. */
    val mix: String get() {
        val l = types.entries.sortedByDescending { it.value }; if (l.isEmpty()) return "nothing"; if (l.size == 1) return "all ${word(l[0].key)}"
        val top = l.take(if (l.size > 3) 2 else 3); val rest = l.drop(top.size).sumOf { it.value }
        val parts = top.map { word(it.key) to it.value } + if (rest > 0) listOf("a mix of others" to rest) else emptyList()
        val pct = Fmt.shares(parts.map { it.second.toLong() })
        return parts.mapIndexed { i, p -> "${if (pct[i] < 10) "under 1" else "${Math.round(pct[i] / 10.0)}"}% ${p.first}" }.joinToString(", ")
    }
    private fun word(t: FileType) = when (t) { FileType.IMAGE -> "pictures"; FileType.VIDEO -> "videos"; FileType.AUDIO -> "audio"; FileType.DOCUMENT -> "documents"; FileType.OTHER -> "other files" }
}

/** Every folder that holds a visible file, with its totals. */
class Folders(files: Collection<FileItem>) {
    private class Node { var count = 0; var size = 0L; var oldest = Long.MAX_VALUE; var newest = 0L; var small = 0; var loose = 0; val types = java.util.EnumMap<FileType, Int>(FileType::class.java); val inside = LinkedHashSet<String>() }
    private val nodes = HashMap<String, Node>()
    private val made = HashMap<String, FolderInfo>()
    init {
        files.groupBy { it.folder.trim('/') }.forEach { (folder, l) ->
            val here = Node(); l.forEach { f -> here.count++; here.size += f.size; if (f.size < CrateRule.SMALL) here.small++; here.types.merge(f.type, 1, Int::plus); if (f.date > 0) { here.oldest = minOf(here.oldest, f.date); here.newest = maxOf(here.newest, f.date) } }
            nodes.getOrPut(folder) { Node() }.loose += l.size
            var p = folder; var below: String? = null
            while (true) {
                val n = nodes.getOrPut(p) { Node() }; below?.let { n.inside += it }
                if (p.isNotEmpty() || folder.isEmpty()) { n.count += here.count; n.size += here.size; n.small += here.small; n.oldest = minOf(n.oldest, here.oldest); n.newest = maxOf(n.newest, here.newest); here.types.forEach { (k, v) -> n.types.merge(k, v, Int::plus) } }
                if (p.isEmpty()) break
                below = p; p = p.substringBeforeLast('/', "")
            }
        }
    }
    operator fun get(path: String): FolderInfo? = nodes[path]?.let { n -> made.getOrPut(path) { FolderInfo(path, n.count, n.size, if (n.newest == 0L) 0 else n.oldest, n.newest, n.small, n.loose, n.types, n.inside.toList()) } }
    /** The folders one step inside [path]. At the top, files lying loose get a line of their own. */
    fun inside(path: String): List<FolderInfo> = this[path]?.let { me -> me.inside.mapNotNull { this[it] } + if (path.isEmpty() && me.count > 0) listOf(me) else emptyList() }.orEmpty()

    companion object {
        fun holds(path: String, f: FileItem): Boolean { val d = f.folder.trim('/'); return if (path.isEmpty()) d.isEmpty() else d.startsWith(path) && (d.length == path.length || d[path.length] == '/') }
        /** Without folders that are already inside another one on the list. */
        fun outermost(paths: Collection<String>): List<String> = paths.distinct().filter { p -> p.isEmpty() || paths.none { it != p && it.isNotEmpty() && p.startsWith("$it/") } }.sorted()
        fun files(paths: Collection<String>, files: Collection<FileItem>): List<FileItem> = files.filter { f -> paths.any { holds(it, f) } }
        fun title(paths: List<String>): String = paths.firstOrNull()?.let { p -> p.substringAfterLast('/').ifEmpty { "Loose in main storage" } + if (paths.size > 1) " and ${paths.size - 1} more" else "" }.orEmpty()
    }
}

/** When a folder is offered as one crate: it holds more than [over] files and most of them are small. Zero means never. [skip] are folders the person asked not to have bundled. */
data class CrateRule(val over: Int = 500, val skip: Set<String> = emptySet()) {
    val words get() = "over ${Fmt.count(over)}, most of them under ${Fmt.size(SMALL)}"
    companion object {
        /** A file smaller than this gives back next to nothing on its own. */
        const val SMALL = 100_000L
        /** On the review page and in the trash, where a line can be opened to see every file in it. */
        val REVIEW = CrateRule(100)
    }
}

object Crates {
    /** Shelves everything lands on. They aren't one thing, so look inside them instead. */
    private val SHELVES = setOf("", "download", "documents", "dcim", "pictures", "movies", "music", "recordings", "podcasts", "audiobooks", "ringtones", "alarms", "notifications")
    private val PERSONAL = listOf("camera", "screenshots", "whatsapp", "telegram", "signal", "viber", "messenger")
    /** Camera and chat folders are full of people's own pictures, small or not, so they're never one lump. */
    fun personal(path: String) = path.lowercase().split('/').let { p -> p[0] == "dcim" || p.any { d -> PERSONAL.any { d.startsWith(it) } } }

    /** The outermost folders that fit the [rule], and the files that go in each. Looks in [from] and below; [open] leaves [from] itself out because it has just been opened. */
    fun find(files: List<FileItem>, rule: CrateRule, from: String = "", open: Boolean = false): Map<String, List<FileItem>> {
        if (rule.over <= 0 || files.size <= rule.over) return emptyMap()
        val tree = Folders(files); val found = LinkedHashSet<String>()
        fun visit(start: String) {
            var p = start; var me = tree[p] ?: return
            // Down through folders that hold nothing but one other folder, so the crate gets the name that means something. Not inside an opened one, where the outer name says more.
            while (!open && p.isNotEmpty() && me.loose == 0 && me.inside.size == 1) { p = me.inside[0]; me = tree[p] ?: return }
            if (personal(p)) return
            if (p.lowercase() !in SHELVES && p !in rule.skip && me.count > rule.over && me.small * 2 > me.count) found += p else me.inside.forEach(::visit)
        }
        if (open || from.isEmpty()) tree[from]?.inside?.forEach(::visit) else visit(from)
        if (found.isEmpty()) return emptyMap()
        val home = HashMap<String, String?>() // folder -> its crate, worked out once per folder and not once per file
        fun crateOf(d: String): String? = home.getOrPut(d) { var q = d; while (q.isNotEmpty() && q !in found) q = q.substringBeforeLast('/', ""); q.ifEmpty { null } }
        val out = LinkedHashMap<String, ArrayList<FileItem>>(); found.forEach { out[it] = ArrayList() }
        files.forEach { f -> crateOf(f.folder.trim('/'))?.let { out.getValue(it) += f } }
        return out
    }
}
