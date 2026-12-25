package com.kralnugames.filebyfile.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.kralnugames.filebyfile.*
import com.kralnugames.filebyfile.R
import com.kralnugames.filebyfile.core.*
import com.kralnugames.filebyfile.data.*

@Composable fun Screens(r: Route) {
    val m = LocalModel.current
    Box(Modifier.fillMaxSize().background(c(0xFF3A2850))) {
        when (r) {
            Route.HOME -> Home(); Route.FLOOR -> FloorScreen(); Route.END -> End(); Route.SPACE -> Space(); Route.BUCKETS -> BucketList(); Route.BUCKET -> BucketScreen(); Route.BIN -> BinScreen(); Route.REPORT -> Report()
            Route.TRASH -> TrashScreen(); Route.HISTORY -> History(); Route.SETTINGS -> SettingsScreen(); Route.SIGHT -> SightScreen(); Route.PROTECTED -> ProtectedScreen()
            Route.APPS -> AppsScreen(); Route.MORE -> More(); Route.HOW -> How(); Route.NEWS -> News(); Route.CREDITS -> Credits(); Route.PRIVACY -> Privacy(); Route.ABOUT -> About(); Route.FOLDERS -> FoldersScreen()
        }
        if (r != Route.FLOOR) m.message?.let { t -> LaunchedEffect(t) { kotlinx.coroutines.delay(5000); if (m.message == t) m.message = null }
            Row(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(10.dp).widthIn(max = 460.dp).fillMaxWidth().block(SUN).padding(14.dp, 11.dp, 14.dp, 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { T(t, 17, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }); if (m.canUndo && r != Route.HOME) Btn("Undo", size = 16) { m.undo() } } }
        val moving = m.moving; if (moving != null) MovingScreen(moving) else m.busy?.let { b -> Box(Modifier.fillMaxSize().background(Color(0xB32B1D3A)).clickable(remember { MutableInteractionSource() }, null) {}, Alignment.Center) { Card(Modifier.padding(24.dp).widthIn(max = 360.dp)) { T(b, 20, align = TextAlign.Center, modifier = Modifier.fillMaxWidth()) } } }
    }
}

// ---------------------------------------------------------------- home
@Composable private fun Home() {
    val m = LocalModel.current; val nav = LocalNav.current; val scan = m.scan; val o = m.overview; val lib = m.lib
    var bigSheet by remember { mutableStateOf(false) }; var askLook by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (m.current != null) m.leaveFloor() }
    LaunchedEffect(m.report) { if (m.report != null) nav.go(Route.REPORT) } // only ever here when a move was cut short last time
    val found = scan.found.values.sum(); val listing = scan.stage == Stage.LISTING
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val aw = (maxWidth.value / 2).toInt() + 1; val ah = (maxHeight.value / 2).toInt() + 1; val wall = (ah * .34f).toInt()
        val room = remember(aw, ah) { Art.room(aw, ah, 60, wall, ah - 4, 3) }; Pic(room)
        // The mess, one scruffy tile at a time as files turn up.
        val mess = if (listing) minOf(26, found / 6 + if (found > 0) 3 else 0) else if (lib.files.isEmpty()) 0 else 26
        val cats = remember(lib, scan.found) { (if (listing) scan.found.keys.toList() else lib.files.map { it.category }.distinct()).ifEmpty { listOf(Category.PHOTOS) } }
        repeat(mess) { i -> val look = when (cats[i % cats.size]) { Category.PHOTOS -> Look.PHOTO; Category.VIDEOS -> if (i % 9 == 1) Look.BOULDER else Look.VIDEO; Category.SCREENSHOTS -> Look.SCREENSHOT; Category.AUDIO -> Look.AUDIO; else -> Look.BOX }; val a = Art.tile(look, if (look == Look.BOULDER) 46 else 26 + i % 3 * 3, true); val (x, y, r) = Floor.place(i * 2 + 1)
            Pic(a.px, modifier = Modifier.offset(maxWidth * x - a.px.w.dp, (wall * 2 + 20).dp + (maxHeight - (wall * 2 + 60).dp) * y - a.px.h.dp).graphicsLayer { rotationZ = r }) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xD93A2850), .3f to Color(0x553A2850), .55f to Color(0x773A2850), 1f to Color(0xF23A2850))))
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) { val logo = ((maxWidth - 136.dp) / Art.logo.w).coerceIn(1.dp, 1.6.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(14.dp, 8.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) { Spacer(Modifier.width(50.dp)); Pic(Art.logo, "File by File", logo, Modifier.semantics { heading() }); Btn("", "help", say = "How it works") { nav.go(Route.HOW) } }
            Column(Modifier.widthIn(max = 460.dp), Arrangement.spacedBy(9.dp), Alignment.CenterHorizontally) {
                val pct = Fmt.pct(m.totals.used, m.totals.total); val n = if (m.totals.total > 0) (m.totals.used * 100 / m.totals.total).toInt() else 0
                Card { Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(contentAlignment = Alignment.Center) { val ring = remember(n) { Art.ring(n) }; Pic(ring, "Storage $pct used", 1.5.dp); T(pct, 23) }
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { T("Your phone is $pct full", 19); T("${Fmt.size(m.totals.used)} used, ${Fmt.size(m.totals.free)} free, of ${Fmt.size(m.totals.total)}", 16, 0xFF5B4660)
                        val top = o?.buckets?.firstOrNull { it.size > 0 }; if (top != null) T("${top.title}: ${Fmt.size(top.size)}", 16, 0xFFA02A42) } }
                    ScanStrip()
                }
                if (!m.sight.anything) { Card(fill = SUN) { T("Let's see what's on the floor", 21); T("File by File needs to see your photos and videos before it can help. Nothing leaves this phone.", 16); Btn("Choose what it can see", "eye", Modifier.fillMaxWidth()) { nav.go(Route.SIGHT) } } }
                else {
                    val bin = o?.review?.files.orEmpty(); if (bin.isNotEmpty() || lib.bin.isNotEmpty()) Btn("Bin pile waiting: ${Fmt.count(lib.bin.size)} · ${Fmt.size(lib.bin.sumOf { it.size })}", "bin", Modifier.fillMaxWidth(), fill = 0xFFFFB9A8, size = 17) { nav.go(Route.BIN) }
                    val q = m.sessions[Mode.QUICK]; val b = m.sessions[Mode.BIG]; val ok = m.ready && !listing && lib.files.isNotEmpty()
                    Btn(if (q != null) "Carry on Quick Tidy · ${q.progress(lib)}%" else "Quick Tidy", "play", Modifier.fillMaxWidth(), true, on = ok, size = if (q != null) 21 else 27) { if (q != null) { m.resume(Mode.QUICK); nav.go(Route.FLOOR) } else if (m.start(Mode.QUICK)) nav.go(Route.FLOOR) }
                    val f = m.sessions[Mode.FOLDER]; Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
                    Btn(if (b != null) "Carry on Big Mess · ${b.progress(lib)}%" else "Big Mess", "bucket", Modifier.weight(1f).fillMaxHeight(), on = ok, size = if (b != null) 17 else 19) { if (b != null) { m.resume(Mode.BIG); nav.go(Route.FLOOR) } else bigSheet = true }
                    Btn(if (f != null) "Clean a folder · ${f.progress(lib)}%" else "Clean a folder", "folder", Modifier.weight(1f).fillMaxHeight(), on = ok, size = if (f != null) 17 else 19) { nav.go(Route.FOLDERS) } }
                }
                BoxWithConstraints { val across = if (maxWidth / androidx.compose.ui.platform.LocalDensity.current.fontScale < 330.dp) 3 else 5   // five labels won't fit a small phone with large text
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { listOf(Triple("Space", "chart", Route.SPACE), Triple("Buckets", "bucket", Route.BUCKETS), Triple("Apps", "apps", Route.APPS), Triple("Settings", "gear", Route.SETTINGS), Triple("More", "more", Route.MORE)).chunked(across).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { (l, i, r) -> Btn(l, i, Modifier.weight(1f), column = true, size = 13) { nav.go(r) } } } } } }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { val h = m.history.firstOrNull { it.kept + it.binned + it.later > 0 }; T(if (h == null) "" else "Last time: ${h.kept} kept, ${h.binned} binned, ${h.later} later", 14, CREAM, modifier = Modifier.weight(1f)); T("v${BuildConfig.VERSION_NAME}", 14, CREAM) }
            }
        } }
    }
    if (bigSheet) { var recent by remember { mutableStateOf(false) }; val n = remember(lib, recent) { lib.files.count { lib.isSortable(it, recent) } }
        Sheet("Big Mess", { bigSheet = false }) { T("The whole floor: ${Fmt.count(n)}, in waves. Folders full of small files first, one crate each, then duplicates, screenshots, old downloads, big videos, and everything else. Stop whenever you like; it remembers.", 18)
            Toggle("Include the last ${m.settings.recentDays} days", "Off keeps your newest files out of it.", recent) { recent = it }
            if (m.scan.hashesLeft > 0) T("Still checking for duplicates (${m.scan.hashesLeft} to go). Start now and any found later stay as single files.", 16, 0xFFA02A42)
            Btn("Start", "play", Modifier.fillMaxWidth(), true, on = n > 0) { bigSheet = false; if (m.start(Mode.BIG, recent)) nav.go(Route.FLOOR) } } }
}

/** What the scan is doing, in one line, with a pause and a stop. */
@Composable private fun ScanStrip() {
    val m = LocalModel.current; val s = m.scan; if (!m.sight.anything) return
    val left = listOfNotNull(if (s.hashesLeft > 0) "${s.hashesLeft} not checked for duplicates" else null, if (s.looksLeft > 0) "${s.looksLeft} not checked for lookalikes or blur" else null).joinToString(", ")
    when {
        s.stage == Stage.LISTING -> { T("Looking around… ${Fmt.count(s.found.values.sum())} so far", 17); T(s.found.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.key.label} ${it.value}" }, 14, 0xFF5B4660); Btn("Stop", size = 16) { m.stopScan() } }
        s.stage != Stage.IDLE -> { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { T((s.resting ?: if (s.stage == Stage.HASHING) "Checking for duplicates" else "Looking for lookalikes") + if (s.total > 0) " · ${s.done * 100 / s.total}%" else "", 15, modifier = Modifier.weight(1f)); Btn("", if (s.paused) "play" else "pause", say = if (s.paused) "Carry on checking" else "Pause checking") { m.pauseScan(!s.paused) }; Btn("Stop", size = 16) { m.stopScan() } }; Bar(if (s.total > 0) s.done * 1000 / s.total else 0, LEAF) }
        s.stopped -> { T(if (s.at == 0L) "Not scanned yet." else "Stopped early. ${left.ifEmpty { "The list of files may be incomplete" }}.", 15, 0xFFA02A42); Btn("Carry on scanning", "again", size = 16) { m.startScan() } }
    }
}

// ---------------------------------------------------------------- space
@Composable private fun Space() {
    val m = LocalModel.current; val nav = LocalNav.current; val o = m.overview; LaunchedEffect(Unit) { m.refreshApps() }
    Page("Where the space goes") {
        if (o == null) { T("Nothing scanned yet."); if (m.sight.anything) Btn("Scan now", "again") { m.startScan() } else Btn("Choose what it can see", "eye") { nav.go(Route.SIGHT) }; return@Page }
        val t = o.totals; Card { T("${Fmt.pct(t.used, t.total)} full", 28); Bar((t.used * 1000 / t.total.coerceAtLeast(1)).toInt(), if (t.used * 10 >= t.total * 9) RED else LEAF); T("${Fmt.size(t.used)} used and ${Fmt.size(t.free)} free, of ${Fmt.size(t.total)}.", 17) }
        if (m.sight.partial) Card(fill = 0xFFFFD9CC) { T("You've shared only some photos and videos, so these numbers only cover the ones File by File can see.", 17); Btn("Change that", "eye", size = 16) { nav.go(Route.SIGHT) } }
        val max = o.buckets.filter { it.files.isNotEmpty() }.take(3); if (max.isNotEmpty()) { H("Biggest wins"); max.forEach { BucketRow(it) } }
        H("What's using it"); T("Percentages are shares of used space, and add up to 100.", 15, 0xFF5B4660)
        Card { val cols = mapOf(Category.PHOTOS to BLUE, Category.VIDEOS to RED, Category.SCREENSHOTS to 0xFF86BDFF, Category.DOWNLOADS to SUN, Category.DOCUMENTS to WOOD, Category.AUDIO to 0xFFE67F92, Category.OTHER to GREEN)
            o.categories.sortedByDescending { if (it.category == null) -1 else it.size }.forEach { s -> ShareRow(s.label, s.size, if (s.category == null) null else s.count, Fmt.tenths(s.tenths, s.size), s.tenths, s.category?.let { cols[it] } ?: 0xFF9C8FA8) }
            T("\"Not visible\" is apps, Android itself, and files you haven't shared or that Android won't show. File by File can't look in there, so it says so.", 15, 0xFF5B4660)
            if (!m.sight.everything) Btn("See more files", "eye", Modifier.fillMaxWidth(), size = 16) { nav.go(Route.SIGHT) } }
        val all = m.measured; if (all != null) { H("Inside \"not visible\""); Card { T("Android's own totals. File by File knows how big these are, but not what's in them.", 15, 0xFF5B4660)
            Breakdown.unseen(o.lib.files, t, all).forEach { (u, size) -> ShareRow(u.label, size, null, Fmt.pct(size, t.used), if (t.used > 0) (size * 1000 / t.used).toInt() else 0, when (u) { Unseen.YOUR_APPS -> RED; Unseen.OTHER_APPS -> 0xFF86BDFF; Unseen.FILES -> SUN; Unseen.ANDROID -> 0xFF9C8FA8 }) }
            T(if (m.sight.everything) "\"Files it can't see\" is mostly the trash, hidden files and app backups, which File by File leaves alone on purpose." else "\"Files it can't see\" can be PDFs and zips in Download, anything in the trash, and files other apps left lying about. All files access brings most of them into view.", 15, 0xFF5B4660)
            Btn("Your apps", "apps", Modifier.fillMaxWidth(), size = 16) { nav.go(Route.APPS) } } }
        else { if (!m.canMeasure) UsageCard("What's in the part it can't see?", "It would let File by File show how much is apps, how much is files it can't see, and how much is Android."); Btn("Your apps", "apps", size = 16) { nav.go(Route.APPS) } }
        H("Which folders"); Card { if (o.folders.isEmpty()) T("Nothing visible yet."); o.folders.take(14).forEach { ShareRow(it.label, it.size, it.count, Fmt.pct(it.size, t.used), it.tenths, WOOD) }; if (o.folders.size > 14) T("…and ${o.folders.size - 14} smaller ones.", 15, 0xFF5B4660) }
        Card { T("Last scan: ${ago(m.scan.at)}", 17); ScanStrip(); if (m.scan.stage == Stage.IDLE) Btn("Scan again", "again", size = 17) { m.startScan() }; Btn("What File by File can see", "eye", size = 17) { nav.go(Route.SIGHT) } }
    }
}
@Composable private fun ShareRow(l: String, size: Long, n: Int?, pct: String, tenths: Int, col: Long) = Column(Modifier.semantics(true) {}, Arrangement.spacedBy(3.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { T(l, 18, modifier = Modifier.weight(1f)); T(pct, 18) }; Bar(tenths, col); T(Fmt.size(size) + if (n != null) " · ${Fmt.count(n)}" else "", 15, 0xFF5B4660) }

// ---------------------------------------------------------------- end of a tidy
@Composable private fun End() {
    val m = LocalModel.current; val nav = LocalNav.current; val s = m.current ?: run { LaunchedEffect(Unit) { nav.home() }; return }; val lib = m.lib
    val mine = lib.decisions.values.filter { it.session == s.id }; val left = remember(m.floorTick) { s.open(lib).size }; val bin = lib.bin; val row = m.history.firstOrNull { it.session.id == s.id }
    val before = remember { FloorPicture.draw(FloorPicture.parse(m.befores[s.id].orEmpty()), 0) }; val after = remember(m.floorTick) { FloorPicture.draw(if (left == 0) emptyList() else FloorPicture.parse(FloorPicture.of(s, lib)), if (left == 0) 10 else s.progress(lib) / 10) }
    LaunchedEffect(Unit) { m.sound.play(Fx.DONE); m.refreshHistory() }
    fun leave() { if (s.mode == Mode.QUICK) m.end(s); m.leaveFloor(); nav.home() }
    androidx.activity.compose.BackHandler { leave() }
    Page(if (left == 0) "All clear!" else if (s.mode == Mode.QUICK) "Nice tidying" else "Saved for next time", ::leave) {
        BeforeAfter(before, after)
        val trashed = row?.trashed ?: 0; val kept = mine.count { it.pile == Pile.KEEP }; val later = mine.count { it.pile == Pile.LATER }
        Card { T("$kept kept · ${mine.count { it.pile == Pile.BIN } + trashed} binned · $later for later", 21); if (left > 0) T(if (s.mode == Mode.QUICK) "$left left where they were." else "${Fmt.count(left, "tile")} still on the floor. ${if (s.mode == Mode.FOLDER) "Clean a folder" else s.mode.label} picks up right here.", 16, 0xFF5B4660); if (trashed > 0) T("${Fmt.count(trashed)} (${Fmt.size(row!!.trashedSize)}) already moved to the trash.", 16, 0xFF5B4660) }
        if (bin.isNotEmpty()) Card(fill = SUN) { T("Bin pile: ${sizeLine(bin.size, bin.sumOf { it.size }, m.totals.used)}", 19); T("Nothing has moved yet. Check the pile, then send it to the trash.", 16); Btn("Review and trash", "bin", Modifier.fillMaxWidth(), fill = CREAM, size = 21) { nav.go(Route.BIN) } }
        if (left > 0) Btn("Back to the floor", "play", Modifier.fillMaxWidth()) { nav.swap(Route.FLOOR) }
        Btn("Home", "home", Modifier.fillMaxWidth()) { leave() }
    }
}
/** Handle at the left shows Before, at the right shows After, matching the labels. */
@Composable fun BeforeAfter(before: Px, after: Px) {
    var at by remember { mutableFloatStateOf(0f) }; LaunchedEffect(Unit) { val a = androidx.compose.animation.core.Animatable(0f); a.animateTo(1f, androidx.compose.animation.core.tween(1500, 500)) { at = value } }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(.86f).aspectRatio(before.w / before.h.toFloat()).drawBehind { drawRect(c(INK), Offset(-9f, -9f), Size(size.width + 18f, size.height + 18f)) }.pointerInput(Unit) { detectHorizontalDragGestures { ch, _ -> at = (ch.position.x / size.width).coerceIn(0f, 1f); ch.consume() } }.pointerInput(Unit) { detectTapGestures { at = if (at > .5f) 0f else 1f } }
            .semantics { contentDescription = if (at > .5f) "The floor after tidying" else "The floor before tidying"; progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f); setProgress { v -> at = v; true } }) {
            Image(before.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
            Canvas(Modifier.fillMaxSize()) { val x = size.width * at; clipRect(0f, 0f, x, size.height) { drawImage(after.image, IntOffset.Zero, IntSize(after.w, after.h), IntOffset.Zero, IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None) }; if (at > .005f && at < .995f) { drawRect(c(INK), Offset(x - 6.dp.toPx(), 0f), Size(12.dp.toPx(), size.height)); drawRect(c(SUN), Offset(x - 3.dp.toPx(), 0f), Size(6.dp.toPx(), size.height)) } }
        }
        Row(Modifier.fillMaxWidth(.86f), Arrangement.SpaceBetween) { Btn("Before", fill = if (at < .5f) SUN else CREAM, size = 16) { at = 0f }; Btn("After", fill = if (at >= .5f) SUN else CREAM, size = 16) { at = 1f } }
    }
}

// ---------------------------------------------------------------- what it can see
@Composable private fun SightScreen() {
    val m = LocalModel.current; val ctx = LocalContext.current; val s = m.sight; val prefs = remember { ctx.getSharedPreferences("asked", 0) }
    var asking by remember { mutableStateOf("") }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { prefs.edit().putBoolean(asking, true).apply(); m.permissionsChanged() }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { u -> m.addDocuments(listOf(u)) } }
    val docs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { m.addDocuments(it) }
    fun ask(kind: String, vararg p: String) {
        val act = ctx as android.app.Activity
        // Android stops showing its question after two refusals. Then the only honest route is the settings page, opened by the person.
        if (prefs.getBoolean(kind, false) && p.none { act.shouldShowRequestPermissionRationale(it) } && p.none { it.endsWith("USER_SELECTED") && ctx.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }) ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        else { asking = kind; perm.launch(arrayOf(*p)) }
    }
    val new = Build.VERSION.SDK_INT >= 33; val old = "android.permission.READ_EXTERNAL_STORAGE"; val sel = if (Build.VERSION.SDK_INT >= 34) arrayOf("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") else emptyArray()
    fun word(a: Access) = when (a) { Access.ALL -> "Can see all"; Access.SOME -> "Can see only the ones you picked"; Access.NONE -> "Can't see any" }
    Page("What File by File can see") {
        T("You choose. Everything here can be changed or taken back at any time.", 17)
        if (new) {
            // Android shows one question for both, so asking for one alone would quietly leave the other out.
            val both = if (s.photos == s.videos) s.photos else Access.SOME
            Access("photo", "Photos and videos", if (s.photos == s.videos) word(both) else "Can see ${if (s.photos == Access.ALL) "photos but not all videos" else "videos but not all photos"}",
                "Photos: so File by File can find duplicate photos and show your real pictures on the floor.\nVideos: so it can find the big videos eating your storage.\nAndroid asks about both together.", both) { ask("media", "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", *sel) }
            Access("note", "Audio", word(s.audio), "So it can count music, recordings and voice notes, and let you sort them.", s.audio) { ask("audio", "android.permission.READ_MEDIA_AUDIO") }
        } else Access("photo", "Photos, videos and audio", word(s.photos), "So File by File can find duplicate photos, show your real pictures on the floor, and find the big videos eating your storage. This version of Android asks about all three at once.", s.photos) { ask("media", old) }
        fun settings(vararg a: Intent) { for (i in a) try { ctx.startActivity(i); return } catch (e: Exception) { }; m.message = "This phone won't open that page from here." }
        val page = { settings(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")), Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        Card { Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Ic("eye"); T("All files", 20, modifier = Modifier.weight(1f)); if (s.everything) Ic("tick", col = GREEN) }
            T("Optional. Adds PDFs, zips, installers and everything else in shared storage, including the whole Download folder, so you can find and bin those too.", 16)
            T("It's a big permission: it lets File by File read, change and delete any of those files. It still moves nothing until you've checked the bin, and they go to Android's trash. Hidden files, app backups and other apps' own folders are left alone.", 16, 0xFF5B4660)
            T(if (s.everything) "On" else "Off", 16, if (s.everything) 0xFF22704F else 0xFFA02A42)
            Btn(if (s.everything) "Turn it off in Android's settings" else "Open that setting", "eye", Modifier.fillMaxWidth(), click = page) }
        if (!s.everything || s.folders.isNotEmpty()) Card { Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Ic("folder"); T("Folders and documents", 20) }
            T("Pick a folder and File by File can tidy inside it. It cannot see folders you don't pick.", 16); if (s.everything) T("All files is on, so you don't need these.", 16, 0xFF22704F)
            s.folders.take(12).forEach { g -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { T(g.label, 16, 0xFF5B4660, modifier = Modifier.weight(1f), lines = 2); Btn("Stop sharing", size = 14) { m.dropGrant(g) } } }; if (s.folders.size > 12) T("…and ${s.folders.size - 12} more.", 15, 0xFF5B4660)
            Btn("Pick a folder", "folder", Modifier.fillMaxWidth()) { tree.launch(android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")) }
            T("Android won't let any app open the whole Download folder. You can still pick files inside it: hold one, then Select all.", 16)
            Btn("Pick files from Download", "bucket", Modifier.fillMaxWidth()) { docs.launch(arrayOf("*/*")) }
            T("Files shared this way have no trash. Binning them means deleting for good, so you're always asked separately.", 15, 0xFFA02A42) }
        H("Blind spots"); Card { listOfNotNull(if (s.photos != Access.ALL) "Photos you haven't shared" else null, if (s.videos != Access.ALL) "Videos you haven't shared" else null, if (s.audio != Access.ALL) "Audio" else null, if (s.everything) "Hidden files, app backups and other apps' own folders, left alone on purpose" else "PDFs, zips and other documents, unless you pick them or their folder", "Other apps' private data and caches", "Android itself", "Memory cards and cloud drives", "Anything already in the trash").forEach { T("• $it", 16) }; T("These all count under \"Not visible to File by File\" on the Space page.", 15, 0xFF5B4660) }
    }
}
@Composable private fun Access(icon: String, name: String, state: String, why: String, a: Access, ask: () -> Unit) = Card { Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Ic(icon); T(name, 20, modifier = Modifier.weight(1f)); if (a == Access.ALL) Ic("tick", col = GREEN) }; T(why, 16); T(state, 16, if (a == Access.ALL) 0xFF22704F else 0xFFA02A42); if (a != Access.ALL) Btn(if (a == Access.SOME) "Share more" else "Allow", "eye", Modifier.fillMaxWidth(), click = ask) }

// ---------------------------------------------------------------- settings and the rest
@Composable private fun SettingsScreen() {
    val m = LocalModel.current; val nav = LocalNav.current; val s = m.settings; var sure by remember { mutableStateOf("") }
    Page("Settings") {
        Card { Choice("A file is old after", "Old files get dusty and turn up in the old buckets.", listOf(91 to "3 mo", 182 to "6 mo", 365 to "1 yr", 730 to "2 yrs"), s.oldDays) { m.set(s.copy(oldDays = it)) }
            Choice("Leave new files alone for", "Never suggested for the bin until they're older than this.", listOf(7 to "7 days", 30 to "30 days", 90 to "90 days"), s.recentDays) { m.set(s.copy(recentDays = it)) } }
        Card { Choice("Effects volume", "Clicks, thunks and fanfares. There's no music.", listOf(0 to "Off", 1 to "Quiet", 2 to "Medium", 3 to "Loud"), s.volume) { m.set(s.copy(volume = it)); m.sound.play(Fx.KEEP) }; Toggle("Vibration", null, s.vibrate) { m.set(s.copy(vibrate = it)) }; Toggle("Reduced motion", "No flying tiles or bouncing lids.", s.calm) { m.set(s.copy(calm = it)) }
            Choice("Tile size", null, listOf(0 to "Small", 1 to "Medium", 2 to "Large"), s.tileSize) { m.set(s.copy(tileSize = it)) } }
        Card { Choice("Bundle a folder into one crate when it holds", "More files than this, most of them under ${Fmt.size(CrateRule.SMALL)}. Then it's one decision, not hundreds. Camera and chat folders are never bundled.", listOf(200 to "200", 500 to "500", 1000 to "1,000", 0 to "Never"), s.crate) { m.set(s.copy(crate = it)) }
            if (m.loose.isNotEmpty()) Btn("Bundle ${Fmt.count(m.loose.size, "folder")} you'd ruled out again", "again", Modifier.fillMaxWidth(), size = 16) { m.rebundle() }
            Toggle("Keep the screen on", "While a big lot of files is moving.", s.awake) { m.set(s.copy(awake = it)) } }
        Card { Btn("Protected files", "shield", Modifier.fillMaxWidth()) { nav.go(Route.PROTECTED) }; Btn("What File by File can see", "eye", Modifier.fillMaxWidth()) { nav.go(Route.SIGHT) } }
        Card { T("Starting over", 20); T("Neither of these touches a real file.", 16, 0xFF5B4660); Btn("Reset all decisions", "again", Modifier.fillMaxWidth()) { sure = "reset" }; Btn("Forget everything", "bin", Modifier.fillMaxWidth(), fill = 0xFFFFB9A8) { sure = "wipe" } }
    }
    if (sure == "reset") Sheet("Reset all decisions?", { sure = "" }) { T("Every Keep, Bin and Later is forgotten and unfinished tidies end. Protected files stay protected."); Btn("Reset them", modifier = Modifier.fillMaxWidth(), fill = 0xFFFFB9A8) { sure = ""; m.resetDecisions(); nav.home() } }
    if (sure == "wipe") Sheet("Forget everything?", { sure = "" }) { T("Clears the scan, every decision, the protected list, your history and the list of what File by File put in the trash. The files themselves aren't touched."); Btn("Forget it all", modifier = Modifier.fillMaxWidth(), fill = 0xFFFFB9A8) { sure = ""; m.wipe(); nav.home() } }
}
@Composable private fun More() { val nav = LocalNav.current; val ctx = LocalContext.current; val m = LocalModel.current; fun open(i: Intent) = try { ctx.startActivity(i) } catch (e: Exception) { m.message = "No app on this phone can open that." }
    Page("More") {
        @Composable fun two(a: @Composable (Modifier) -> Unit, b: @Composable (Modifier) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { a(Modifier.weight(1f)); b(Modifier.weight(1f)) }
        two({ Btn("In the trash", "bin", it, column = true) { nav.go(Route.TRASH) } }, { Btn("History", "clock", it, column = true) { nav.go(Route.HISTORY) } })
        two({ Btn("How it works", "help", it, column = true) { nav.go(Route.HOW) } }, { Btn("About", "news", it, column = true) { nav.go(Route.ABOUT) } })
        two({ Btn("Review", "mail", it, column = true) { open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:hello@kralnugames.com?subject=" + Uri.encode("File by File v${BuildConfig.VERSION_NAME}")))) } }, { Btn("Support", "heart", it, column = true) { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://ko-fi.com/kralnu90"))) } })
        T("Enjoying a clean floor? You can support Kralnu Games on Ko-fi. Only if you fancy it.", 16, 0xFF5B4660); T("Version v${BuildConfig.VERSION_NAME}", 16) } }
@Composable private fun About() { val nav = LocalNav.current; Page("About") {
    Btn("What's New", "news", Modifier.fillMaxWidth()) { nav.go(Route.NEWS) }; Btn("Credits", "people", Modifier.fillMaxWidth()) { nav.go(Route.CREDITS) }; Btn("Privacy", "shield", Modifier.fillMaxWidth()) { nav.go(Route.PRIVACY) }
    T("File by File v${BuildConfig.VERSION_NAME}, by Kralnu Games.", 16, 0xFF5B4660) } }
@Composable private fun How() = Page("How it works") {
    @Composable fun step(p: Px, t: String, s: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.width(100.dp), Alignment.Center) { Pic(p) }; Column(Modifier.weight(1f)) { T(t, 20); T(s, 16, 0xFF5B4660) } }
    T("Your floor is covered in files. Real ones, from this phone.", 19)
    step(Art.tile(Look.PHOTO, 36, true).px, "Pick one up", "Tap a tile then tap a pile, or drag it there. Drag across the rug to grab a patch. Hold a tile to see it full size: pinch to zoom, swipe for the next one.")
    step(Art.crate, "Keep", "Off the floor and remembered. It won't bother you again."); step(Art.bin, "Bin", "Onto the bin pile. Nothing is deleted. You check the whole pile first, then Android asks once more."); step(Art.tray, "Later", "Not today. It comes back next time with a little clock.")
    step(Art.tile(Look.BOULDER, 48, false).px, "Bigger is bigger", "Huge videos are boulders. Dust means you haven't touched it for months.")
    Card { T("Quick Tidy", 20); T("About fifty files, five minutes, one cup of tea.", 16); T("Big Mess", 20); T("Everything, in waves. Stop any time and it's exactly as you left it.", 16); T("Clean a folder", 20); T("You choose the folders, and age doesn't matter.", 16) }
    step(Art.tile(Look.CRATE, 44, false, "GAMES").px, "One crate, one choice", "A folder full of small files is one crate. Keep it, bin it, or look inside to sort it file by file.")
    Card { T("Your apps", 20); T("The Apps page lists what you installed, never what came with the phone. Uninstalling has no trash and takes the app's own data with it, so it asks you first, then Android asks about each one.", 16) }
    Card { T("What happens to binned files", 20); T("Photos, videos and audio go to Android's trash. They stay there for about 30 days, still taking up space, and you can put them back. The space returns when the trash empties.", 16); T("With all files access, PDFs, zips and the rest go to Android's trash too. Android doesn't ask about those, so File by File does.", 16); T("Without it, files in folders you picked have no trash, so they get their own separate question.", 16) } }
@Composable private fun News() = Page("What's New") { Card { T("v0.5.0", 22); listOf("Watch a big move happen: how many files have really moved, how big they are, and what's going on. If it gets cut short, the next opening tells you what moved and what didn't.", "Clean a folder: choose the folders you want tidied, however new or old.", "A folder full of small files is now one crate. Keep it, bin it, or open it and sort inside.", "Quick Tidy goes for what's worth your time. Tiny files take five places at most.").forEach { T("• $it", 17) } }; Card { T("v0.4.0", 22); listOf("See files properly. Hold a tile, or tap Look, to fill the screen: pinch to zoom, play videos and audio, read PDFs and text, and swipe to the next one.", "Smoother. Less work behind every move, this test build runs at full speed, and it no longer lists every file again each time you open it.", "Effects volume: off, quiet, medium or loud.", "A tidier More page, and clearer wording when All files is on.").forEach { T("• $it", 17) } }; Card { T("v0.3.0", 22); listOf("Fewer blind spots: see what the \"not visible\" part of your storage is made of.", "All files access, if you want it: tidy PDFs, zips and the whole Download folder. They go to the trash and can be put back.").forEach { T("• $it", 17) } }; Card { T("v0.2.0", 22); listOf("Your apps: see what you've installed, how big each one is and when you last opened it.", "Uninstall several in one go. System apps are left where they belong.").forEach { T("• $it", 17) } }; Card { T("v0.1.0", 22); listOf("The first floor. Scan your phone and see where the space goes.", "Quick Tidy and Big Mess.", "Keep, Bin and Later piles, with undo.", "Finds exact duplicates, lookalikes, old screenshots, big videos and more.", "Nothing goes until you've checked it. Photos, videos and audio go to Android's trash, not straight out the door.").forEach { T("• $it", 17) } } }
@Composable private fun Credits() = Page("Credits") { Image(androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.kralnu_logo), "Kralnu Games", Modifier.size(150.dp).align(Alignment.CenterHorizontally), filterQuality = FilterQuality.None)
    T("Ideas, design and testing by Kris. Built with Claude, an AI by Anthropic. Produced with Muse, an AI by Meta.", 19); Card { T("Kralnu Games", 21); T("kralnugames.com\nhello@kralnugames.com", 17) }
    T("All pixel art, sounds and the Brick Pixel font are home-made.", 16); Card { T("Made with", 19); T("Jetpack Compose, AndroidX and Android Open Source Project libraries, © Google and contributors.\nKotlin and Kotlin Coroutines, © JetBrains and contributors.\nAll under the Apache License 2.0:\napache.org/licenses/LICENSE-2.0", 16) } }
@Composable private fun Privacy() { val nav = LocalNav.current; Page("Privacy") {
    Card { T("Nothing leaves this phone", 21); T("File by File has no internet permission, so it couldn't send your files, their names or your choices anywhere even if it wanted to. No accounts, no ads, no tracking.", 17) }
    Card { T("What it reads", 20); T("The photos, videos, audio and folders you allow: their names, sizes, dates and folders. To find duplicates, lookalikes and blur it also reads the files themselves, here on the phone.", 17); T("On the Apps page: which apps you installed and how big they are. If you switch on Usage access, also their full size, when you last opened them, and Android's totals for all apps and files. It never sees what's inside them, and none of it is saved.", 17) }
    Card { T("What it can't see", 20); T("Other apps' private data, and anything you've said no to. If you switch on All files, it can see everything in shared storage, but leaves hidden files, app backups and other apps' own folders out of its lists.", 17) }
    Card { T("What it remembers", 20); T("A list of file details, fingerprints, your Keep, Bin and Later choices, protected files and a short history. It's kept in the app's private storage and left out of phone backups. Uninstalling removes it.", 17) }
    Card { T("Wiping it", 20); T("\"Forget everything\" in Settings clears all of that without touching a single real file.", 17); Btn("Open Settings", "gear") { nav.go(Route.SETTINGS) } }
    T("Opening Review or Support hands you over to your email app or browser.", 15, 0xFF5B4660) } }
@Composable private fun History() { val m = LocalModel.current; LaunchedEffect(Unit) { m.refreshHistory() }; val h = m.history.filter { it.kept + it.binned + it.later + it.trashed > 0 }
    Page("History") { if (h.isEmpty()) T("No tidies yet. The first one's the best one."); h.forEach { r -> Card { T("${r.session.mode.label} · ${day(r.session.started)}", 19); if (r.session.scope.isNotEmpty()) T(Folders.title(r.session.scope), 17); T("${r.kept} kept, ${r.binned} binned, ${r.later} later", 17); T(if (r.trashed == 0) "Nothing moved to the trash." else "${Fmt.count(r.trashed)} trashed or deleted, ${Fmt.size(r.trashedSize)} (${Fmt.pct(r.trashedSize, r.usedThen)} of what was used).", 16, 0xFF5B4660) } } } }
