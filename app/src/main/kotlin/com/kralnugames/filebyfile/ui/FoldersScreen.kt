package com.kralnugames.filebyfile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.kralnugames.filebyfile.*
import com.kralnugames.filebyfile.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SOFT = 0xFF5B4660
private const val WARNING = 0xFFA02A42
private fun span(a: Long, b: Long) = if (b <= 0) "no dates" else if (day(a) == day(b)) day(a) else "${day(a)} to ${day(b)}"

enum class FolderSort(val label: String) { SIZE("Size"), COUNT("Files"), NAME("Name") }

/** Pick folders to tidy, whatever their age. Opening one shows the folders inside it; ticking one takes everything inside it too. */
@Composable fun FoldersScreen() {
    val m = LocalModel.current; val nav = LocalNav.current; val lib = m.lib; val used = m.totals.used; val files = lib.files
    var ticks by remember { mutableStateOf(emptySet<String>()) }; var at by remember { mutableStateOf("") }; var by by remember { mutableStateOf(FolderSort.SIZE) }
    val tree by produceState<Folders?>(null, files) { value = withContext(Dispatchers.Default) { Folders(files) } }
    val guarded by produceState<Folders?>(null, lib) { value = withContext(Dispatchers.Default) { Folders(files.filter { lib.isProtected(it) }) } }
    val crated by produceState(emptyList<FolderInfo>(), files, m.rule) { value = withContext(Dispatchers.Default) { val t = Folders(files); Crates.find(files, m.rule).keys.mapNotNull { t[it] }.sortedByDescending { it.count }.take(3) } }
    fun over(p: String) = ticks.firstOrNull { it.isNotEmpty() && p.startsWith("$it/") }
    fun flip(p: String) { ticks = if (p in ticks) ticks - p else ticks.filter { it.isEmpty() || p.isEmpty() || !it.startsWith("$p/") }.toSet() + p; m.sound.play(Fx.TAP) }
    fun up() { at = at.substringBeforeLast('/', "") }
    BackHandler(at.isNotEmpty()) { up() }
    val picked = remember(ticks, tree) { ticks.mapNotNull { tree?.get(it) } }
    Page("Clean a folder", { if (at.isNotEmpty()) up() else nav.back() }, scroll = false, foot = {
        T(if (picked.isEmpty()) "Tick one or more folders" else "${Fmt.count(picked.size, "folder")} · ${sizeLine(picked.sumOf { it.count }, picked.sumOf { it.size }, used)}", 17)
        val old = m.sessions[Mode.FOLDER]; if (old != null && picked.isNotEmpty()) T("This takes over from the folder tidy you've got going. The choices you made there are kept.", 15, SOFT)
        Btn("Tidy ${if (picked.size > 1) "these" else "this"}", "play", Modifier.fillMaxWidth(), true, on = picked.isNotEmpty()) { if (m.startFolders(picked.map { it.path })) nav.swap(Route.FLOOR) }
    }) {
        val t = tree; val rows = remember(t, at, by) { t?.inside(at).orEmpty().let { l -> when (by) { FolderSort.SIZE -> l.sortedByDescending { it.size }; FolderSort.COUNT -> l.sortedByDescending { it.count }; FolderSort.NAME -> l.sortedBy { it.name.lowercase() } } } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item("top") { Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (at.isEmpty()) {
                    m.sessions[Mode.FOLDER]?.let { s -> Btn("Carry on: ${Folders.title(s.scope)} · ${s.progress(lib)}%", "play", Modifier.fillMaxWidth(), fill = SUN) { m.resume(Mode.FOLDER); nav.swap(Route.FLOOR) } }
                    T(if (t == null) "Looking…" else if (files.isEmpty()) "No folders to show yet." else "Pick what to tidy. New files count here too, not just old ones. Protected files always stay.", 17)
                    if (!m.sight.everything) Card { T("Only photos, videos, audio and folders you've shared are listed. Switch on All files to see the rest.", 16); Btn("See more files", "eye", size = 16) { nav.go(Route.SIGHT) } }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Btn("Up", "undo", size = 16) { up() }; Column(Modifier.weight(1f)) { T("Inside ${at.substringAfterLast('/')}", 18, lines = 2); val loose = t?.get(at)?.loose ?: 0; if (loose > 0) T("Plus ${Fmt.count(loose)} not in any folder in here. Tick the whole folder to reach ${if (loose == 1) "it" else "them"}.", 15, SOFT) } }
                if (rows.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { FolderSort.entries.forEach { s -> Btn(s.label, modifier = Modifier.weight(1f).semantics { selected = s == by }, fill = if (s == by) LEAF else CREAM, size = 14) { by = s } } }
            } }
            if (at.isEmpty() && crated.isNotEmpty()) { item("ch") { H("Full of small files") }; items(crated, { "c" + it.path }) { f -> FolderRow(f, used, f.path in ticks, over(f.path), guarded?.get(f.path)?.count ?: 0, f.path, { flip(f.path) }, null) }; item("ah") { H("All folders") } }
            items(rows, { it.path }) { f -> FolderRow(f, used, f.path in ticks, over(f.path), guarded?.get(f.path)?.count ?: 0, null, { flip(f.path) }, if (f.inside.isEmpty() || f.path.isEmpty()) null else ({ at = f.path })) }
        }
    }
}
@Composable private fun FolderRow(f: FolderInfo, used: Long, on: Boolean, within: String?, guarded: Int, where: String?, flip: () -> Unit, open: (() -> Unit)?) = Column(Modifier.fillMaxWidth().block(if (on || within != null) LEAF else CREAM).padding(10.dp, 9.dp, 9.dp, 13.dp), Arrangement.spacedBy(6.dp)) {
    Row(Modifier.fillMaxWidth().clickable(within == null, role = Role.Checkbox, onClick = flip).semantics(true) { toggleableState = androidx.compose.ui.state.ToggleableState(on || within != null) }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.background(c(INK)).padding(2.dp).background(c(if (on || within != null) SUN else 0xFFFFFFFF)).size(28.dp), Alignment.Center) { if (on || within != null) Ic("tick", 20.dp) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T(f.name, 19, lines = 2); if (where != null && '/' in where) T("in ${where.substringBeforeLast('/')}", 14, SOFT, lines = 1); T(sizeLine(f.count, f.size, used), 16); T("${span(f.oldest, f.newest)} · ${f.mix}", 14, SOFT)
            if (guarded > 0) T("${Fmt.count(guarded, "protected file")}, staying put", 14, 0xFF22704F); if (within != null) T("Included with ${within.substringAfterLast('/')}", 14, 0xFF22704F) }
    }
    if (open != null) Btn("Look inside: ${Fmt.count(f.inside.size, "folder")}", "folder", size = 15, click = open)
}

/** One crate, up close: what's in it, and the four things you can do with it. */
@Composable fun CrateSheet(t: Tile, s: Session, close: () -> Unit, to: (Pile, Boolean) -> Unit) {
    val m = LocalModel.current; val lib = m.lib; val path = t.folder ?: return; val open = remember(lib, t) { s.openFiles(t, lib) }; if (open.isEmpty()) { LaunchedEffect(Unit) { close() }; return }
    val info = remember(open) { Folders(open)[path]!! }; val guarded = remember(lib, t) { s.guarded(t, lib) }; val name = path.substringAfterLast('/'); val used = m.totals.used
    val rest = remember(lib, t) { val mine = open.mapTo(HashSet()) { it.id }; lib.files.filter { it.id !in mine && Folders.holds(path, it) && !lib.isProtected(it) } }; val new = rest.count { lib.isUndecided(it) && lib.isRecent(it) }; val sorted = rest.count { !lib.isUndecided(it) }
    val big = remember(open) { open.sortedByDescending { it.size }.take(4) }; var see by remember { mutableStateOf<Int?>(null) }
    Sheet(name, close) {
        T(sizeLine(open.size, info.size, used), 20); T("${span(info.oldest, info.newest)}\n${info.mix}\n$path", 15, SOFT)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { big.forEachIndexed { i, f -> Column(Modifier.weight(1f).clickable(role = Role.Button) { see = i }, Arrangement.spacedBy(2.dp)) { Thumb(f, Modifier.fillMaxWidth().aspectRatio(1f)); T(Fmt.size(f.size), 13, SOFT, lines = 1) } } }
        T("The biggest things inside. It's one crate because it holds ${m.rule.words}.", 15, SOFT)
        if (new > 0) T("${Fmt.count(new, "new file")} in here too, so something may still be using this folder. New files aren't part of this tidy.", 16, WARNING)
        if (sorted > 0) T("${Fmt.count(sorted)} in here ${if (sorted == 1) "is" else "are"} already sorted.", 15, SOFT)
        if (open.any { it.mayBelongToAnApp }) T("It isn't in Download or Documents, so an app or game may need it. If it's one you still use, keep it.", 16, WARNING)
        if (guarded.isEmpty()) Btn("Bin whole folder", "bin", Modifier.fillMaxWidth(), true, size = 22) { to(Pile.BIN, false) }
        else Card(fill = 0xFFFFD9CC) { T("${Fmt.count(guarded.size, "protected file")} in here", 19); T("${guarded.take(3).joinToString(", ") { it.name }}${if (guarded.size > 3) " and more" else ""}. So the whole folder can't be binned. ${if (guarded.size == 1) "It stays" else "They stay"}, whatever you choose.", 16); Btn("Bin the other ${Fmt.count(open.size)}", "bin", Modifier.fillMaxWidth()) { to(Pile.BIN, true) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Keep whole folder", modifier = Modifier.weight(1.5f)) { to(Pile.KEEP, false) }; Btn("Later", modifier = Modifier.weight(1f)) { to(Pile.LATER, false) } }
        Btn("Open to sort inside", "folder", Modifier.fillMaxWidth()) { close(); m.sound.play(Fx.FAN); m.openCrate(t) }
        if (s.mode == Mode.QUICK) T("Opening it starts a tidy of just this folder." + (m.sessions[Mode.FOLDER]?.let { " It takes over from ${Folders.title(it.scope)}, and keeps the choices you made there." } ?: ""), 15, SOFT)
        T("Binning puts it on the bin pile. You still check the pile before anything moves. The empty folder itself stays, and so does anything hidden in it.", 15, SOFT)
        Btn("Don't bundle this folder again", modifier = Modifier.fillMaxWidth(), size = 15) { close(); m.unbundle(t) }
    }
    see?.let { n -> Viewer(big.map { Peek(it, it.id) }, n, { see = null }, null) }
}

/** A folder on the bin or trash page: one line, with everything in it a tap away. */
@Composable fun FolderLine(path: String, files: List<FileItem>, open: Boolean, note: String?, flip: () -> Unit, action: Pair<String, () -> Unit>, ticked: Boolean = false) { val i = remember(files) { Folders(files)[path] } ?: return
    Column(Modifier.fillMaxWidth().block(if (ticked) 0xFFFFC9B8 else CREAM).padding(11.dp, 10.dp, 11.dp, 14.dp), Arrangement.spacedBy(7.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Pic(remember { Art.tile(Look.CRATE, 26, false).px }); Column(Modifier.weight(1f)) { T(i.name, 19, lines = 2); T("${Fmt.count(i.count)} · ${Fmt.size(i.size)}", 16); T("${span(i.oldest, i.newest)} · ${i.mix}", 14, SOFT); if (note != null) T(note, 14, WARNING) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn(if (open) "Hide the files" else "Show all ${"%,d".format(i.count)}", modifier = Modifier.weight(1f), size = 15, click = flip); Btn(action.first, modifier = Modifier.weight(1f), size = 15, click = action.second) }
    } }

/** Covers everything while a lot of files are on the move. The count only goes up for files that have been looked for and found in their new place. */
@Composable fun MovingScreen(v: Moving) {
    val m = LocalModel.current; val view = LocalView.current; BackHandler { }
    DisposableEffect(m.settings.awake) { view.keepScreenOn = m.settings.awake; onDispose { view.keepScreenOn = false } }
    val app = v.phase == Phase.UNINSTALLING; val what = if (app) "app" else "file"; val early = v.phase == Phase.CHECKING || v.phase == Phase.RECOVERING; val pct = if (v.of == 0) 0 else (v.n * 100L / v.of).toInt()
    Column(Modifier.fillMaxSize().background(c(PAPER)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Spacer(Modifier.height(20.dp)); Pic(if (v.verb == "put back") Art.crateFull else Art.bin, null, 3.dp)
        T(v.phase.label, 25, align = TextAlign.Center, modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
        T("$pct%", 54); Bar((v.n * 1000L / v.of.coerceAtLeast(1)).toInt(), LEAF, Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo(pct / 100f, 0f..1f) })
        T(if (early) "${"%,d".format(v.n)} of ${Fmt.count(v.of)} checked" else "${"%,d".format(v.n)} of ${Fmt.count(v.of, what)} ${v.verb}", 21, align = TextAlign.Center)
        T(if (v.phase == Phase.CHECKING) "Nothing has moved yet." else if (early) "" else "${Fmt.size(v.bytes)} of ${Fmt.size(v.all)} so far", 18, SOFT)
        v.part?.let { (a, b) -> T("Part $a of $b", 19) }
        if (v.phase == Phase.ASKING || v.phase == Phase.VERIFYING) T("Android takes up to ${"%,d".format(TrashPlan.BATCH)} files at a time, does them in one go, and doesn't say how far it's got. So this count goes up after each part, once File by File has looked for every file.", 16, SOFT)
        else if (!early && !app) T("Each file is counted once it's been seen in its new place.", 16, SOFT)
        if (!early && v.phase != Phase.FINISHING) Btn(if (v.stopping) "Stopping after this lot…" else "Stop after this lot", "pause", Modifier.fillMaxWidth(), on = !v.stopping) { m.stopMoving() }
        if (!app) Card { T(if (m.settings.awake) "The screen stays on while this runs." else "Best to keep the screen on while this runs.", 16); T("You can leave, but Android may pause it until you come back. If it gets cut short, File by File checks every file next time and tells you what moved and what didn't.", 16, SOFT) }
    }
}
