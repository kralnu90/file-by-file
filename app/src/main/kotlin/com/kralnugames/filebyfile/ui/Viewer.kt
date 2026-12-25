package com.kralnugames.filebyfile.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import com.kralnugames.filebyfile.*
import com.kralnugames.filebyfile.core.*
import com.kralnugames.filebyfile.data.Show
import com.kralnugames.filebyfile.data.Viewing
import kotlinx.coroutines.*
import kotlin.math.*

/** One thing to look at. [copies] is more than one when it stands for a stack of identical files. */
class Peek(val file: FileItem, val key: String, val copies: Int = 1)

/**
 * The full-screen preview. [items] is every file in the tidy or bucket it was opened from, so a swipe goes to the next one.
 * Choosing a pile only says so: [to] does it, and nothing here can move a real file.
 */
@Composable fun Viewer(items: List<Peek>, start: Int, close: () -> Unit, to: ((Peek, Pile) -> Unit)?) {
    if (items.isEmpty()) { LaunchedEffect(Unit) { close() }; return }
    val m = LocalModel.current; val ctx = LocalContext.current; val pager = rememberPagerState(start) { items.size }
    var bars by remember { mutableStateOf(true) }; var info by remember { mutableStateOf(false) }; var zoomed by remember { mutableStateOf(false) }; var sideways by remember { mutableStateOf(false) }
    BackHandler(onBack = close)
    // With very large text four buttons don't fit side by side, so they go two and two.
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current; val tight = cfg.screenWidthDp / cfg.fontScale < 280
    // The rest of the app stays upright. In here the phone may be turned, because most videos and many photos are wide.
    val act = ctx as? Activity
    DisposableEffect(sideways) { act?.requestedOrientation = if (sideways) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_USER; onDispose { } }
    DisposableEffect(Unit) { onDispose { act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT } }
    val now = items[pager.currentPage.coerceIn(items.indices)]; val f = now.file; val lib = m.lib; val prot = lib.isProtected(f); val pile = lib.pileOf(f.id).takeIf { !lib.isUndecided(f) }
    Column(Modifier.fillMaxSize().background(c(DARK)).pointerInput(Unit) { }.semantics { paneTitle = "Full screen preview" }.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        if (bars) Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(8.dp, 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Btn("Back", click = close)
            if (tight) Spacer(Modifier.weight(1f)) else Column(Modifier.weight(1f)) { Place(pager.currentPage + 1, items.size); T(f.name, 13, 0xFFD9C7E8, lines = 1) }
            if (f.type == FileType.IMAGE || f.type == FileType.VIDEO) Btn("", "again", say = if (sideways) "Turn back upright" else "Turn sideways") { sideways = !sideways }
            Btn("Info", size = 16) { info = true }
        }
        if (bars && tight) Column(Modifier.padding(10.dp, 0.dp)) { Place(pager.currentPage + 1, items.size) }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !zoomed, key = { items[it].key }) { n ->
            val it = items[n].file; val here = pager.settledPage == n; val tap = { bars = !bars }; val zoom = { z: Boolean -> if (pager.currentPage == n) zoomed = z }
            when (Viewing.how(it)) { Show.PICTURE -> PhotoPane(it, tap, zoom); Show.PLAY -> PlayerPane(it, here, tap); Show.PDF -> PdfPane(it, tap, zoom); Show.TEXT -> TextPane(it); Show.NOTHING -> NoPane(it) }
        }
        if (bars) Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp, 5.dp, 8.dp, 8.dp), Arrangement.spacedBy(6.dp)) {
            val warn = when { prot -> "Protected. It stays off the floor and out of the bin."; f.source == Source.DOC && to != null -> "This folder has no trash. Binning it means deleting for good, and you'll be asked separately."
                f.mayBelongToAnApp && to != null -> "An app may have put this here. If you don't recognise it, keep it."; now.copies > 1 && to != null -> "${now.copies} identical copies. Bin keeps one of them."; else -> null }
            if (warn != null) T(warn, 15, SUN)
            val buttons = buildList<@Composable (Modifier) -> Unit> {
                if (to != null && !prot) for (p in Pile.entries) add { mod -> val on = p == pile; Btn(p.name.lowercase().replaceFirstChar(Char::uppercase), when (p) { Pile.KEEP -> "heart"; Pile.BIN -> "bin"; Pile.LATER -> "clock" }, mod.semantics { selected = on }, fill = if (on) SUN else CREAM, size = 15, column = !tight) { to(now, p) } }
                add { mod -> Btn(if (prot) "Unprotect" else "Protect", "shield", mod, size = if (prot || to == null) 16 else if (tight) 12 else 13, column = !prot && to != null && !tight) { m.protect(f, !prot); close() } } }
            buttons.chunked(if (tight) 2 else 4).forEach { l -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(6.dp)) { l.forEach { it(Modifier.weight(1f).fillMaxHeight()) } } }
        }
    }
    if (info) InfoSheet(f) { info = false }
}
@Composable private fun Place(at: Int, of: Int) = T("${"%,d".format(at)} of ${"%,d".format(of)}", 18, CREAM, lines = 1, modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
private const val DARK = 0xFF1B1226

@Composable fun Loading() = Box(Modifier.background(c(INK)).padding(2.dp).background(c(CREAM)).padding(10.dp, 5.dp)) { T("Loading…", 16) }

@Composable private fun PhotoPane(f: FileItem, tap: () -> Unit, zoom: (Boolean) -> Unit) {
    val m = LocalModel.current; var tried by remember(f.stamp) { mutableStateOf(false) }; var slow by remember(f.stamp) { mutableStateOf(false) }
    val full by produceState<Bitmap?>(null, f.stamp) { val s = launch { delay(300); slow = true }; value = m.viewing.photo(f); s.cancel(); tried = true }
    val b = full
    if (b != null) ZoomBox(b.width, b.height, tap, zoom) { Image(remember(b) { b.asImageBitmap() }, "Picture, ${f.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium) }
    else if (tried) NoPane(f, "This picture couldn't be opened. It may be damaged.")
    else Box(Modifier.fillMaxSize(), Alignment.Center) { Thumb(f, Modifier.fillMaxSize(), 640, true, DARK); if (slow) Loading() }
}

@Composable private fun PdfPane(f: FileItem, tap: () -> Unit, zoom: (Boolean) -> Unit) {
    val m = LocalModel.current; var pdf by remember(f.stamp) { mutableStateOf<Viewing.Pdf?>(null) }; var tried by remember(f.stamp) { mutableStateOf(false) }; var n by remember(f.stamp) { mutableIntStateOf(0) }; var wide by remember { mutableIntStateOf(0) }
    DisposableEffect(f.stamp) { val job = m.scope.launch { val p = m.viewing.pdf(f); if (isActive) { pdf = p; tried = true } else p?.close() }; onDispose { job.cancel(); pdf?.close(); pdf = null } }
    if (tried && pdf == null) { NoPane(f, "This PDF couldn't be opened here. It may be damaged, or locked with a password."); return }
    Column(Modifier.fillMaxSize().onSizeChanged { wide = min(it.width, it.height) }) {
        val p = pdf; val pic by produceState<Bitmap?>(null, p, n, wide > 0) { if (p != null && wide > 0) value = p.page(n, wide * 2) }; val b = pic
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { if (b == null) Loading() else key(n) { ZoomBox(b.width, b.height, tap, zoom) { Image(remember(b) { b.asImageBitmap() }, "Page ${n + 1} of ${f.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium) } } }
        if (p != null && p.pages > 1) Row(Modifier.fillMaxWidth().padding(8.dp, 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Btn("Page back", size = 15, on = n > 0) { zoom(false); n-- }; T("Page ${n + 1} of ${p.pages}", 15, CREAM, androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f)); Btn("Next page", size = 15, on = n < p.pages - 1) { zoom(false); n++ } }
    }
}

@Composable private fun TextPane(f: FileItem) {
    val m = LocalModel.current; var tried by remember(f.stamp) { mutableStateOf(false) }; val words by produceState<Pair<String, Boolean>?>(null, f.stamp) { value = m.viewing.text(f); tried = true }; val w = words
    if (w == null) { if (tried) NoPane(f, "This couldn't be read as text.") else Box(Modifier.fillMaxSize(), Alignment.Center) { Loading() }; return }
    // In the phone's own lettering, not the pixel font, because it may be in any language.
    Column(Modifier.fillMaxSize().background(c(0xFFFFFBF0)).verticalScroll(rememberScrollState()).padding(14.dp)) { val long = remember(w) { w.first.chunked(4000) }
        SelectionContainer { Column { long.forEach { BasicText(it, style = TextStyle(color = c(INK), fontSize = 16.sp, lineHeight = 23.sp)) } } }; if (w.second) T("…and more. This is just the beginning of it.", 16, 0xFF5B4660) }
}

/** For kinds of file that can't be shown. Says so, and is the one place that points at another app. */
@Composable fun NoPane(f: FileItem, why: String = if (f.size == 0L) "This file is empty. There's nothing in it to see." else "File by File can't show what's inside this kind of file.") = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Pic(Art.tile(f.look(), 44, false, f.ext()).px, null, 3.dp); T(f.name, 19, CREAM, androidx.compose.ui.text.style.TextAlign.Center); T("${Fmt.size(f.size)} · ${day(f.date)}\n${f.folder.ifEmpty { "main storage" }}", 16, 0xFFD9C7E8, androidx.compose.ui.text.style.TextAlign.Center); T(why, 17, CREAM, androidx.compose.ui.text.style.TextAlign.Center)
    if (f.size > 0) OpenElsewhere(f, Modifier.widthIn(max = 300.dp)) }
@Composable private fun OpenElsewhere(f: FileItem, modifier: Modifier) { val m = LocalModel.current; val ctx = LocalContext.current
    Btn("Open in another app", "eye", modifier, size = 16) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(f.id), f.mime.ifEmpty { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } catch (e: Exception) { m.message = "No app on this phone can open that." } } }

@Composable private fun InfoSheet(f: FileItem, close: () -> Unit) {
    val m = LocalModel.current; val lib = m.lib; val prot = lib.isProtected(f); val copies = remember(lib, f) { lib.analysis[f.id]?.sha256?.let { h -> lib.files.count { it.size == f.size && lib.analysis[it.id]?.sha256 == h } } ?: 1 }; val d = lib.decisions[f.id]?.deferred ?: 0
    Sheet(f.look().title, close) {
        T(f.name, 19); T("${Fmt.size(f.size)} · ${Fmt.pct(f.size, m.totals.used)} of used space", 17)
        T("From ${day(f.date)} (${ago(f.date)})\nIn ${f.folder.ifEmpty { "main storage" }}${if (f.mime.isNotEmpty()) "\nType: ${f.mime}" else ""}${if (f.pixels > 0) "\n${f.width} × ${f.height}" else ""}", 16, 0xFF5B4660)
        T(if (copies > 1) "There are $copies identical copies of this." else if (f.id in lib.analysis && lib.analysis[f.id]?.sha256 != null) "No identical copies." else if (m.scan.unsure) "Not finished checking for copies yet." else "No identical copies found.", 16)
        if (d > 0) T("Put aside for later ${Fmt.count(d, "time")}.", 16)
        if (f.favourite) T("A favourite in your gallery${if (prot) ", so it's protected." else ", but you unprotected it."}", 16) else if (prot) T("Protected. It stays off the floor and out of the bin.", 16)
        if (f.source == Source.DOC) T("This is in a folder you shared. Those have no trash, so binning it means deleting for good, and you'll be asked separately.", 16, 0xFFA02A42)
        if (f.mayBelongToAnApp) T("This isn't in Download or Documents, so an app may have put it there. If you don't recognise it, keep it.", 16, 0xFFA02A42)
        OpenElsewhere(f, Modifier.fillMaxWidth())
    }
}

/** Pinch to zoom, drag to move about, double-tap to zoom in or back out. [w] and [h] are the picture's own size. */
@Composable fun ZoomBox(w: Int, h: Int, tap: () -> Unit, zoomed: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val calm = LocalModel.current.settings.calm; val scope = rememberCoroutineScope(); var box by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }; var at by remember { mutableStateOf(Offset.Zero) }; var moving by remember { mutableStateOf<Job?>(null) }; val onTap by rememberUpdatedState(tap); val tell by rememberUpdatedState(zoomed)
    fun fit() = min(box.width / w.toFloat(), box.height / h.toFloat())
    /** Far enough in to see each dot of the picture three dots wide. */
    fun most() = max(4f, 3 / fit().coerceAtLeast(.0001f)).coerceAtMost(40f)
    fun held(o: Offset, k: Float): Offset { val x = max(0f, (w * fit() * k - box.width) / 2); val y = max(0f, (h * fit() * k - box.height) / 2); return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y)) }
    /** Keeps whatever is under the fingers under the fingers. */
    fun put(k: Float, about: Offset, pan: Offset = Offset.Zero) { val n = k.coerceIn(1f, most()); val p = about - Offset(box.width / 2f, box.height / 2f); val o = p - (p - at) * (n / scale) + pan; scale = n; at = held(o, n); tell(n > 1.01f) }
    fun jump(k: Float, about: Offset) { moving?.cancel(); if (calm) put(k, about) else moving = scope.launch { val a = scale; animate(0f, 1f, animationSpec = tween(200)) { t, _ -> put(a + (k - a) * t, about) } } }
    fun double(p: Offset) = jump(if (scale > 1.05f) 1f else max(2.5f, max(box.width / (w * fit()), box.height / (h * fit()))).coerceAtMost(most()), p)
    LaunchedEffect(box) { if (box.width > 0) { at = held(at, scale) } }
    val middle = { Offset(box.width / 2f, box.height / 2f) }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { box = it }
        .pointerInput(w, h) { detectTapGestures(onDoubleTap = { double(it) }, onTap = { onTap() }) }
        .pointerInput(w, h) { awaitEachGesture {
            awaitFirstDown(false); var slop = 0f
            do { val e = awaitPointerEvent(); val two = e.changes.count { it.pressed } > 1
                if (e.changes.any { it.isConsumed }) break
                if (two || scale > 1.01f) { val z = if (two) e.calculateZoom() else 1f; val pan = e.calculatePan(); slop += pan.getDistance() + abs(1 - z) * 300
                    if (slop > viewConfiguration.touchSlop) { moving?.cancel(); put(scale * z, e.calculateCentroid(false).takeIf { it != Offset.Unspecified } ?: middle(), pan); e.changes.forEach { if (it.positionChanged()) it.consume() } } else if (two) e.changes.forEach { if (it.positionChanged()) it.consume() } }
            } while (e.changes.any { it.pressed }) } }
        .semantics { stateDescription = if (scale > 1.01f) "Zoomed in" else "Whole picture"; customActions = listOf(CustomAccessibilityAction("Zoom in") { jump(scale * 2, middle()); true }, CustomAccessibilityAction("Zoom out") { jump(1f, middle()); true }) }) {
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = at.x; translationY = at.y }) { content() } }
}
