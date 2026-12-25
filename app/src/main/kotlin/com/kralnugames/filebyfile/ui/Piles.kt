package com.kralnugames.filebyfile.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.kralnugames.filebyfile.*
import com.kralnugames.filebyfile.core.*

private val GREY = 0xFF5B4660
private fun icon(k: BucketKind) = when (k) { BucketKind.EXACT, BucketKind.SIMILAR, BucketKind.BLURRY -> "photo"; BucketKind.SCREENSHOTS -> "news"; BucketKind.VIDEOS -> "play"; BucketKind.DOWNLOADS -> "bucket"; BucketKind.DOCUMENTS -> "folder"; BucketKind.TINY -> "more" }

@Composable fun BucketRow(b: Bucket) { val nav = LocalNav.current; val m = LocalModel.current; val used = m.totals.used
    Row(Modifier.fillMaxWidth().block(if (b.files.isEmpty()) 0xFFEFE0CF else CREAM).clickable(b.files.isNotEmpty(), role = Role.Button) { nav.go(Route.BUCKET, b.id) }.padding(13.dp, 12.dp, 13.dp, 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Ic(icon(b.kind)); Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T(b.title, 19); T(if (b.files.isEmpty()) (if (b.kind == BucketKind.EXACT && m.scan.unsure) "Not finished checking yet." else b.emptyText) else sizeLine(b.files.size, b.size, used), 16, GREY) } } }

@Composable fun BucketList() { val m = LocalModel.current; val o = m.overview; val nav = LocalNav.current
    Page("Buckets") { if (o == null || !m.sight.anything) { T("Nothing to sort into buckets yet. Let File by File see some files first."); Btn("What it can see", "eye") { nav.go(Route.SIGHT) }; return@Page }
        T("Biggest first. A file can be in more than one bucket. Protected files, favourites and anything from the last ${m.settings.recentDays} days are left out.", 16, GREY)
        if (m.scan.hashesLeft > 0) T("${m.scan.hashesLeft} files haven't been checked for duplicates yet, so there may be more.", 16, 0xFFA02A42)
        if (m.scan.looksLeft > 0) T("${m.scan.looksLeft} photos haven't been checked for lookalikes or blur yet.", 16, 0xFFA02A42)
        val new = remember(o) { Buckets.leftOut(o.lib) }; if (new > 0) Card(fill = SUN) { T("${Fmt.count(new)} left out for being new", 19); T("They changed or arrived in the last ${m.settings.recentDays} days. On a newly set-up phone, everything copied across counts as new. You can shorten that in Settings.", 16); Btn("Open Settings", "gear", size = 16) { nav.go(Route.SETTINGS) } }
        o.buckets.forEach { BucketRow(it) } } }

@Composable private fun Cell(f: FileItem, ticked: Boolean?, note: String? = null, noteCol: Long = GREY, action: Pair<String, () -> Unit>? = null, look: () -> Unit, tap: () -> Unit) =
    Column(Modifier.fillMaxWidth().block(if (ticked == true) 0xFFFFC9B8 else CREAM).combinedClickable(role = Role.Checkbox, onLongClickLabel = "Look closer", onLongClick = look, onClick = tap).semantics { if (ticked != null) toggleableState = androidx.compose.ui.state.ToggleableState(ticked) }.padding(6.dp, 6.dp, 6.dp, 10.dp), Arrangement.spacedBy(3.dp)) {
        Box { Thumb(f, Modifier.fillMaxWidth().aspectRatio(1f)); if (ticked != null) Box(Modifier.align(Alignment.TopEnd).padding(3.dp).background(c(INK)).padding(2.dp).background(c(if (ticked) SUN else CREAM)).size(26.dp), Alignment.Center) { if (ticked) Ic("tick", 20.dp) } }
        T(f.name, 13, lines = 1); T("${Fmt.size(f.size)} · ${day(f.date)}", 13, GREY, lines = 2); if (note != null) T(note, 13, noteCol); if (action != null) Box(Modifier.fillMaxWidth().block(CREAM, edge = 2.dp).clickable(role = Role.Button, onClick = action.second).heightIn(min = 44.dp).padding(3.dp, 6.dp), Alignment.Center) { T(action.first, 13) } }

@Composable fun BucketScreen() {
    val m = LocalModel.current; val nav = LocalNav.current; val b = m.overview?.buckets?.firstOrNull { it.id == nav.arg } ?: return; val used = m.totals.used; val lib = m.lib
    var ticks by remember(b.id) { mutableStateOf(b.preselect) }; var look by remember { mutableStateOf<FileItem?>(null) }; val shown = remember(b) { when (b.kind) { BucketKind.EXACT -> b.exact.flatMap { it.files }; BucketKind.SIMILAR -> b.similar.flatMap { it.files }; else -> b.files }.distinctBy { it.id } }; var sure by remember { mutableStateOf<Pile?>(null) }; var one by remember { mutableStateOf<FileItem?>(null) }
    val all = b.files; val ids = remember(b) { all.mapTo(HashSet()) { it.id } }
    // If the kept copy changes, the ticks follow: the new keeper is never ticked and the old one becomes an extra.
    LaunchedEffect(b) { if (b.kind == BucketKind.EXACT) { val gone = ticks - ids; if (gone.isNotEmpty()) ticks = (ticks intersect ids) + b.exact.filter { g -> g.files.any { it.id in gone } }.flatMap { g -> g.extras.map { it.id } } } else ticks = ticks intersect ids }
    val sel = remember(b, ticks) { all.filter { it.id in ticks } }; val selSize = remember(sel) { sel.sumOf { it.size } }
    fun flip(f: FileItem) { if (f.id in ids) { ticks = if (f.id in ticks) ticks - f.id else ticks + f.id; m.sound.play(Fx.TAP) } }
    /** [l] is the ticked files, or the one being looked at, in which case the ticks stay as they are. */
    fun go(p: Pile, l: List<FileItem> = sel) { sure = null; one = null; val done = m.decide(l.associateWith { p }, "${b.title} to ${p.name.lowercase()}"); m.sound.play(if (p == Pile.BIN) Fx.THUNK else Fx.KEEP); m.message = when (p) { Pile.BIN -> "${Fmt.count(done.size)} on the bin pile. Nothing deleted yet."; Pile.KEEP -> "${Fmt.count(done.size)} kept."; Pile.LATER -> "${Fmt.count(done.size)} put aside for next time." }; ticks = if (l === sel) emptySet() else ticks - l.map { it.id }.toSet() }
    Page(b.title, scroll = false, foot = {
        T(if (sel.isEmpty()) "Nothing ticked" else sizeLine(sel.size, selSize, used), 18)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Bin", "bin", Modifier.weight(1.3f), on = sel.isNotEmpty(), fill = SUN) { sure = Pile.BIN }; Btn("Keep", modifier = Modifier.weight(1f), on = sel.isNotEmpty()) { go(Pile.KEEP) }; Btn("Later", modifier = Modifier.weight(1f), on = sel.isNotEmpty()) { go(Pile.LATER) } }
    }) {
        LazyVerticalGrid(GridCells.Adaptive(106.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("top", { GridItemSpan(maxLineSpan) }) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { T(if (all.isEmpty()) b.emptyText else b.hint, 17, GREY); if (all.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Tick all ${all.size}", modifier = Modifier.weight(1f), size = 16) { ticks = ids }; Btn("Tick none", modifier = Modifier.weight(1f), size = 16) { ticks = emptySet() } }; T("Tap to tick or untick. Hold to look closer.", 15, GREY) } }
            when (b.kind) {
                BucketKind.EXACT -> b.exact.forEach { g ->
                    item("h${g.sha256}", { GridItemSpan(maxLineSpan) }) { Column(Modifier.padding(top = 8.dp)) { T("${g.files.size} identical copies · ${Fmt.size(g.reclaimable)} back", 18); T(g.reason.text, 16, 0xFF22704F) } }
                    items(g.files, { it.id }, contentType = { "file" }) { f -> val extra = f.id in ids; Cell(f, if (extra) f.id in ticks else null, if (f.id == g.keeper.id) "Staying" else if (!extra) "Left alone" else f.folder, if (f.id == g.keeper.id) 0xFF22704F else GREY, if (extra) "Keep this one" to { m.chooseCopy(g.sha256, f) } else null, { look = f }) { flip(f) } } }
                BucketKind.SIMILAR -> b.similar.forEachIndexed { i, g ->
                    item("s${g.files[0].id}", { GridItemSpan(maxLineSpan) }) { Column(Modifier.padding(top = 8.dp)) { T("These ${g.files.size} look similar", 18); if (g.files.all { it.id in ticks }) T("Every photo in this group is ticked. Sure you don't want one?", 16, 0xFFA02A42) else { val best = g.files[0]; if (best.pixels > g.files[1].pixels) T("The first one is the biggest picture.", 16, GREY) } } }
                    items(g.files, { "$i${it.id}" }, contentType = { "file" }) { f -> Cell(f, f.id in ticks, if (f.pixels > 0) "${f.width} × ${f.height}" else null, look = { look = f }) { flip(f) } } }
                else -> items(all, { it.id }, contentType = { "file" }) { f -> Cell(f, f.id in ticks, if (b.kind == BucketKind.BLURRY) "might be blurry" else f.folder, look = { look = f }) { flip(f) } }
            }
        }
    }
    look?.let { f -> Viewing(shown, f, { look = null }) { x, p -> look = null
        if (p == Pile.BIN && b.kind == BucketKind.EXACT && x.id !in ids) m.message = "That's the copy that's staying. To bin it, choose \"Keep this one\" on another copy first."
        else if (p == Pile.BIN) one = x else go(p, listOf(x)) } }
    if (sure != null || one != null) Sheet(if (one != null) "Put this on the bin pile?" else "Put these on the bin pile?", { sure = null; one = null }) { val sel = one?.let { listOf(it) } ?: sel; val selSize = sel.sumOf { it.size }
        val docs = sel.filter { it.source == Source.DOC }
        T(sizeLine(sel.size, selSize, used), 21); T(if (docs.isEmpty()) "These go to trash first, not permanent deletion. You'll check the whole pile once more before anything moves." else if (docs.size == sel.size) "These are in folders you shared, which have no trash. You'll be asked separately before anything is deleted for good." else "${sel.size - docs.size} go to trash first, not permanent deletion. ${docs.size} are in folders with no trash and get their own separate question.", 17)
        Btn("Yes, bin ${sel.size}", "bin", Modifier.fillMaxWidth(), true) { go(Pile.BIN, sel) }; Btn("Not yet", modifier = Modifier.fillMaxWidth()) { sure = null; one = null } }
}

// ---------------------------------------------------------------- the bin, reviewed
@Composable fun BinScreen() {
    val m = LocalModel.current; val nav = LocalNav.current; val lib = m.lib; val r = remember(lib) { TrashGate.review(lib) }; val used = m.totals.used
    var look by remember { mutableStateOf<FileItem?>(null) }; var forever by remember { mutableStateOf(false) }; var unasked by remember { mutableStateOf(false) }; var opened by remember { mutableStateOf(emptySet<String>()) }
    /** Which folder line each file is under, for folders that would otherwise fill the page. */
    val under = remember(r) { val no = r.blocked.toSet(); HashMap<String, String>().apply { Crates.find(r.files.filter { it !in no }, CrateRule.REVIEW).forEach { (d, l) -> l.forEach { put(it.id, d) } } } }; val recent = remember(r) { r.recent.toSet() }
    LaunchedEffect(m.report) { if (m.report != null) nav.swap(Route.REPORT) }
    val takeOut = { f: FileItem -> m.decide(mapOf(f to null), "took ${f.name} out of the bin"); m.message = "Taken out of the bin."; Unit }
    Page("Check the bin", scroll = false, foot = {
        if (r.blocked.isNotEmpty()) T("Take out or unprotect ${Fmt.count(r.blocked.size, "protected file")} before anything can move.", 17, 0xFFA02A42)
        if (r.media.isNotEmpty()) { Btn("Move ${Fmt.count(r.media.size)} to trash", "bin", Modifier.fillMaxWidth(), true, size = 21, on = r.blocked.isEmpty()) { m.moveBin(r, Way.ASKED, false) }; T("Android will ask you to confirm${if (r.media.size > TrashPlan.BATCH) ", once for every ${"%,d".format(TrashPlan.BATCH)}" else ""}.", 15, GREY) }
        if (r.unasked.isNotEmpty()) Btn("Move ${Fmt.count(r.unasked.size, "other file")} to trash…", "bin", Modifier.fillMaxWidth(), on = r.blocked.isEmpty()) { unasked = true }
        if (r.permanent.isNotEmpty()) Btn("Delete ${r.permanent.size} for good…", modifier = Modifier.fillMaxWidth(), fill = 0xFFFFB9A8, on = r.blocked.isEmpty()) { forever = true }
        if (r.files.isEmpty()) Btn("Back", modifier = Modifier.fillMaxWidth()) { nav.back() }
    }) {
        LazyVerticalGrid(GridCells.Adaptive(106.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            fun wide(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }
            fun files(tag: String, all: List<FileItem>, note: ((FileItem) -> String?)? = null) {
                val l = all.filter { it.id !in under }; all.filter { it.id in under }.groupBy { under.getValue(it.id) }.forEach { (d, inside) -> val k = tag + d; val new = inside.count { it in recent }; val apps = inside.any { it.mayBelongToAnApp }
                    wide("f$k") { FolderLine(d, inside, k in opened, listOfNotNull(if (new > 0) "${Fmt.count(new)} new" else null, if (apps) "maybe an app's: $d" else null).joinToString(" · ").ifEmpty { null }, { opened = if (k in opened) opened - k else opened + k }, "Take out" to { m.decide(inside.associateWith { null }, "took ${d.substringAfterLast('/')} out of the bin"); m.message = "Taken out of the bin." }) }
                    if (k in opened) items(inside, { tag + it.id }, contentType = { "file" }) { f -> Cell(f, null, note?.invoke(f), 0xFFA02A42, "Take out" to { takeOut(f) }, { look = f }) { look = f } } }
                items(l, { tag + it.id }) { f -> Cell(f, null, note?.invoke(f), 0xFFA02A42, "Take out" to { takeOut(f) }, { look = f }) { look = f } } }
            wide("sum") { if (r.files.isEmpty()) T("The bin's empty. Nothing waiting, nothing deleted.", 19) else Card { T(sizeLine(r.files.size, r.size, used), 21); val t = r.media + r.unasked; if (t.isNotEmpty()) T("${Fmt.count(t.size)} (${Fmt.size(t.sumOf { it.size })}) go to Android's trash, where you can still get them back for about 30 days. The space returns when the trash empties.", 16)
                if (r.largest.isNotEmpty()) T("Biggest: " + r.largest.joinToString(", ") { "${it.name} (${Fmt.size(it.size)})" }, 15, GREY) } }
            if (r.blocked.isNotEmpty()) { wide("b") { H("Protected, so blocked") }; files("b", r.blocked) { "Protected" } }
            if (r.lastCopies.isNotEmpty()) wide("l") { Card(fill = 0xFFFFD9CC) { T("Every copy is in here", 19); T("For ${r.lastCopies.map { it.name }.distinct().take(3).joinToString(", ")}${if (r.lastCopies.size > 3) " and more" else ""}, all the identical copies are on the bin pile. Take one out if you want to keep it.", 16) } }
            if (r.recent.isNotEmpty()) wide("n") { Card(fill = 0xFFFFD9CC) { T("${Fmt.count(r.recent.size, "file")} from the last ${m.settings.recentDays} days", 19); T("Marked \"new\" below. Just checking you meant it.", 16) } }
            val stop = r.blocked.toSet(); val rest = r.media.filter { it !in stop }; val new = recent; if (rest.isNotEmpty()) { wide("m") { H("Going to the trash") }; files("m", rest) { if (it in new) "new" else null } }
            val other = r.unasked.filter { it !in stop }; if (other.isNotEmpty()) { wide("o") { Column { H("Other files, going to the trash"); T("Android doesn't ask about these, so File by File asks you itself.", 16, GREY) } }; files("o", other) { if (it.mayBelongToAnApp) "maybe an app's: ${it.folder.ifEmpty { "main storage" }}" else if (it in new) "new" else null } }
            val docs = r.permanent.filter { it !in stop }; if (docs.isNotEmpty()) { wide("d") { Column { H("Permanent delete"); T("These are in folders you shared. Android has no trash for them, so they can't be brought back.", 16, 0xFFA02A42) } }; files("d", docs) { "permanent delete" } }
        }
    }
    look?.let { f -> Viewing(r.blocked + (r.media + r.unasked + r.permanent).filter { it !in r.blocked }, f, { look = null }) { x, p -> look = null; if (p != Pile.BIN) { m.decide(mapOf(x to p), "took ${x.name} out of the bin"); m.message = if (p == Pile.KEEP) "Out of the bin and kept." else "Out of the bin, put aside for later." } } }
    if (unasked) { var yes by remember { mutableStateOf(false) }; val apps = r.unasked.count { it.mayBelongToAnApp }; Sheet("Move these to the trash?", { unasked = false }) {
        T("${Fmt.count(r.unasked.size)}, ${Fmt.size(r.unasked.sumOf { it.size })}. You can put them back for about 30 days, from \"In the trash\" here.", 19); r.unasked.take(8).forEach { T("• ${it.name}", 16, GREY, lines = 1) }; if (r.unasked.size > 8) T("…and ${r.unasked.size - 8} more.", 16, GREY)
        if (apps > 0) T("${Fmt.count(apps)} outside Download and Documents. An app might need ${if (apps == 1) "it" else "them"}, so only go on if you know what ${if (apps == 1) "it is" else "they are"}.", 16, 0xFFA02A42)
        T("Android won't ask again for these. This is the last question.", 16); Toggle("I've checked them", null, yes) { yes = it }
        Btn("Move ${"%,d".format(r.unasked.size)} to trash", "bin", Modifier.fillMaxWidth(), true, on = yes) { unasked = false; m.moveBin(r, Way.UNASKED, yes) }; Btn("No, leave them", modifier = Modifier.fillMaxWidth()) { unasked = false } } }
    if (forever) { var yes by remember { mutableStateOf(false) }; Sheet("Delete for good?", { forever = false }) {
        T("${Fmt.count(r.permanent.size)}, ${Fmt.size(r.permanent.sumOf { it.size })}. These don't go to the trash. There's no undo.", 19); r.permanent.take(8).forEach { T("• ${it.name}", 16, GREY, lines = 1) }; if (r.permanent.size > 8) T("…and ${r.permanent.size - 8} more.", 16, GREY)
        Toggle("I understand they can't be recovered", null, yes) { yes = it }
        Btn("Delete ${r.permanent.size} for good", modifier = Modifier.fillMaxWidth(), fill = 0xFFFFB9A8, on = yes) { forever = false; m.moveBin(r, Way.FOR_GOOD, yes) }; Btn("No, leave them", modifier = Modifier.fillMaxWidth()) { forever = false } } }
}

@Composable fun Report() {
    val m = LocalModel.current; val nav = LocalNav.current; val r = remember { m.report } ?: run { LaunchedEffect(Unit) { nav.back() }; return }; LaunchedEffect(Unit) { m.report = null }
    val gone = r.moved.size + r.deleted.size + r.restored.size; val time = r.took / 1000; val size = r.moved.sumOf { it.size }; val more = m.lib.bin.size
    Page(if (r.cutShort) "Where it got to" else if (gone == 0) "Nothing moved" else "Done", { nav.back() }) {
        if (r.cutShort) T("File by File was closed partway through a big move last time. It has now checked every file on the list.", 19)
        if (r.restored.isNotEmpty()) Card(fill = LEAF) { T("${Fmt.count(r.restored.size)} put back", 24); T("${Fmt.size(r.restored.sumOf { it.size })}, back where they were. Checked with Android, one by one.", 16) }
        if (r.saidNo) T("You said no to Android, so ${if (gone == 0) "every file is" else "the rest are"} exactly where ${if (gone == 0) "it was" else "they were"}.", 19)
        if (r.moved.isNotEmpty()) Card(fill = LEAF) { T("${Fmt.count(r.moved.size)} moved to trash", 24); T("Checked with Android, one by one.${if (time >= 5) " It took ${if (time < 90) "$time seconds" else "${(time + 30) / 60} minutes"}." else ""}", 16)
            T("${Fmt.size(size)} is in the trash, ${Fmt.pct(size, m.totals.used)} of used space. It still takes up room until the trash empties, about 30 days from now.", 17) }
        if (r.deleted.isNotEmpty()) Card(fill = LEAF) { T("${Fmt.count(r.deleted.size)} deleted for good", 22); T("Free space went from ${Fmt.size(r.freeBefore)} to ${Fmt.size(r.freeAfter)}, measured.", 17) }
        if (r.untouched > 0) Card(fill = SUN) { T("${Fmt.count(r.untouched)} not moved", 20); T(if (r.cutShort) "Still where they were when it was cut short." else "It stopped before getting to these, so they're exactly where they were.", 16) }
        if (r.failed.isNotEmpty()) Card(fill = 0xFFFFD9CC) { T(if (r.cutShort) "${Fmt.count(r.failed.size)} not accounted for" else "${Fmt.count(r.failed.size)} could not be moved", 20); r.failed.groupBy { it.why }.forEach { (why, l) -> T("$why (${l.size})", 16); l.take(4).forEach { T("• ${it.file.name}", 15, GREY, lines = 1) } } }
        if (r.moved.isNotEmpty()) Card { T("Want the space back now?", 19); T("Android has no shared \"open trash\" button. Your gallery or files app usually has a Trash or Bin page where you can empty it. File by File only ever moves things in, or puts them back.", 16); Btn("See what's in the trash", "bin", Modifier.fillMaxWidth()) { nav.go(Route.TRASH) } }
        if (more > 0) Btn("Bin pile: $more still waiting", "bin", Modifier.fillMaxWidth()) { nav.swap(Route.BIN) }
        Btn(if (m.current != null) "Carry on" else "Home", if (m.current != null) "play" else "home", Modifier.fillMaxWidth(), true) { if (m.current != null) nav.back() else nav.home() }
    }
}

@Composable fun TrashScreen() {
    val m = LocalModel.current; val nav = LocalNav.current; LaunchedEffect(Unit) { m.refreshTrash() }; LaunchedEffect(m.report) { if (m.report != null) nav.go(Route.REPORT) }; var ticks by remember { mutableStateOf(emptySet<String>()) }; val t = m.trash; val sel = remember(t, ticks) { t.filter { it.first.id in ticks }.map { it.first } }; var opened by remember { mutableStateOf(emptySet<String>()) }
    val under = remember(t) { Crates.find(t.map { it.first }, CrateRule.REVIEW) }; val single = remember(t, under) { val u = under.values.flatMapTo(HashSet()) { l -> l.map { it.id } }; t.filter { it.first.id !in u } }; val until = remember(t) { t.associate { it.first.id to it.second } }
    Page("In the trash", scroll = false, foot = if (t.isEmpty()) null else ({ T(if (sel.isEmpty()) "Tick any you want back" else "${Fmt.count(sel.size)} · ${Fmt.size(sel.sumOf { it.size })}", 17); Btn("Put ${if (sel.isEmpty()) "them" else "%,d".format(sel.size)} back", "undo", Modifier.fillMaxWidth(), on = sel.isNotEmpty(), fill = LEAF) { m.restore(sel); ticks = emptySet() } })) {
        LazyVerticalGrid(GridCells.Adaptive(106.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("top", { GridItemSpan(maxLineSpan) }) { T(if (t.isEmpty()) "Nothing File by File trashed is still in Android's trash." else "${Fmt.count(t.size)}, ${Fmt.size(t.sumOf { it.first.size })}, put here by File by File and still taking up space. To empty the trash now, use your gallery or files app.", 17) }
            fun cells(l: List<FileItem>) = items(l, { it.id }, contentType = { "file" }) { f -> val end = until[f.id] ?: 0; val d = ((end - System.currentTimeMillis()) / DAY_MS).toInt().coerceAtLeast(0); Cell(f, f.id in ticks, if (end > 0) "Goes in ${Fmt.count(d, "day")}" else null, look = {}) { ticks = if (f.id in ticks) ticks - f.id else ticks + f.id } }
            if (t.size > 1) item("all", { GridItemSpan(maxLineSpan) }) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Tick all ${"%,d".format(t.size)}", modifier = Modifier.weight(1f), size = 16) { ticks = t.mapTo(HashSet()) { it.first.id } }; Btn("Tick none", modifier = Modifier.weight(1f), size = 16) { ticks = emptySet() } } }
            under.forEach { (d, l) -> val on = l.all { it.id in ticks }; item("f$d", { GridItemSpan(maxLineSpan) }) { FolderLine(d, l, d in opened, null, { opened = if (d in opened) opened - d else opened + d }, (if (on) "Untick folder" else "Tick folder") to { ticks = if (on) ticks - l.mapTo(HashSet()) { it.id } else ticks + l.map { it.id } }, on) }; if (d in opened) cells(l) }
            cells(single.map { it.first }) } }
}

@Composable fun ProtectedScreen() {
    val m = LocalModel.current; val lib = m.lib; val p = remember(lib) { lib.files.filter { lib.isProtected(it) }.sortedByDescending { it.date } }; var look by remember { mutableStateOf<FileItem?>(null) }
    Page("Protected files", scroll = false) { LazyVerticalGrid(GridCells.Adaptive(106.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("top", { GridItemSpan(maxLineSpan) }) { T(if (p.isEmpty()) "Nothing protected yet. Hold any tile and choose Protect. Gallery favourites are protected from the start, if your gallery shares them with Android." else "${Fmt.count(p.size)} that will never turn up on the floor or in a bucket.", 17) }
        items(p, { it.id }) { f -> Cell(f, null, if (f.favourite) "Favourite" else null, action = "Unprotect" to { m.protect(f, false) }, look = { look = f }) { look = f } } } }
    look?.let { f -> Viewing(p, f, { look = null }, null) }
}

/** The full-size preview for a page of files. The list is fixed when it opens, so "12 of 50" means the same thing until it closes. */
@Composable private fun Viewing(all: List<FileItem>, at: FileItem, close: () -> Unit, to: ((FileItem, Pile) -> Unit)?) {
    val l = remember(at) { all.map { Peek(it, it.id) } }
    Viewer(l, l.indexOfFirst { it.key == at.id }.coerceAtLeast(0), close, to?.let { t -> { k, p -> t(k.file, p) } })
}
