package com.kralnugames.filebyfile.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.kralnugames.filebyfile.*
import com.kralnugames.filebyfile.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

/** Everything about one tile that doesn't move. */
private class Lay(val tile: Tile, val file: FileItem, val files: List<FileItem>, val art: TileArt, val centre: Offset, val w: Float, val h: Float, val turn: Float, val old: Boolean, val later: Int, /** For a crate, how many files are still to be sorted in it and how big they are. */ val count: Int = 1, val bytes: Long = 0) {
    val size get() = if (tile.isCrate) bytes else if (tile.isStack) files.filter { it.id != tile.keeper }.sumOf { it.size } else file.size
    val name get() = tile.folder?.substringAfterLast('/') ?: file.name
    fun hit(p: Offset, grow: Float) = abs(p.x - centre.x) <= w / 2 + grow && abs(p.y - centre.y) <= h / 2 + grow
    fun same(o: Lay) = tile == o.tile && file == o.file && files == o.files && art === o.art && centre == o.centre && old == o.old && later == o.later && count == o.count && bytes == o.bytes
    val spoken: String by lazy { if (tile.isCrate) "Folder $name, ${Fmt.count(count)}, ${Fmt.size(bytes)}" else if (tile.isStack) "Stack of ${files.size} identical copies of ${file.name}, ${Fmt.size(size)} to get back" else "${file.look().title}, ${file.name}, ${Fmt.size(file.size)}, ${ago(file.date)}" }
}
private class Flyer(val lay: Lay, val from: Offset, val pile: Pile, val first: Boolean, val delay: Int)

@Composable fun FloorScreen() {
    val m = LocalModel.current; val nav = LocalNav.current; val s = m.current ?: run { LaunchedEffect(Unit) { nav.home() }; return }
    key(s.id) { Floor1(s) } // opening a crate from a Quick Tidy lays a different floor
}
@Composable private fun Floor1(s: Session) {
    val m = LocalModel.current; val nav = LocalNav.current
    val view = LocalView.current; val density = LocalDensity.current; val calm = m.settings.calm
    fun buzz(k: Int) { if (m.settings.vibrate) view.performHapticFeedback(k) }
    val tick = m.floorTick; val lib = m.lib
    val wave = remember(tick) { s.wave(lib) }; val progress = remember(tick) { s.progress(lib) }; val review = remember(tick) { lib.binned }
    var picked by remember { mutableStateOf(emptySet<Int>()) }
    val dragging = remember { mutableStateOf(false) }; val drag = remember { mutableStateOf(Offset.Zero) }; var over by remember { mutableStateOf<Pile?>(null) }; val lasso = remember { mutableStateOf<Rect?>(null) }
    val flyers = remember { mutableStateListOf<Flyer>() }; val bumps = remember { mutableStateMapOf<Pile, Int>() }
    var menu by remember { mutableStateOf(false) }; var look by remember { mutableStateOf<Look1?>(null) }; val kept = remember { HashMap<Int, Lay>() }
    var banner by remember { mutableStateOf<Wave?>(null) }; var lastWave by remember { mutableStateOf<Wave?>(null) }; var opening by remember { mutableStateOf(true) }
    LaunchedEffect(wave) { if (wave == null) { kotlinx.coroutines.delay(if (calm) 200 else 800); nav.swap(Route.END) } else { if (s.mode != Mode.QUICK && wave != lastWave) { opening = lastWave == null; if (wave == Wave.OPENED) banner = null; if (wave != Wave.OPENED && (!opening || progress == 0)) { banner = wave; if (!opening) m.sound.play(Fx.WAVE); if (opening) { kotlinx.coroutines.delay(1600); banner = null } } }; lastWave = wave } }
    BackHandler { if (menu) menu = false else menu = true }

    BoxWithConstraints(Modifier.fillMaxSize().background(c(0xFF3A2850))) {
        val scopeDp = if (s.scope.isEmpty()) 0.dp else 54.dp * density.fontScale.coerceAtLeast(1f)
        val W = constraints.maxWidth.toFloat(); val H = constraints.maxHeight.toFloat(); val px = max(1, (2 * density.density).roundToInt())
        val top = with(density) { WindowInsets.safeDrawing.getTop(density) + (116.dp + scopeDp).toPx() }; val bottom = WindowInsets.safeDrawing.getBottom(density).toFloat()
        val pileDp = 126.dp + 44.dp * (density.fontScale - 1).coerceIn(0f, 1f); val pileH = with(density) { pileDp.toPx() }; val pileTop = H - bottom - pileH
        val aw = ceil(W / px).toInt(); val ah = ceil(H / px).toInt(); val wallY = ((top + with(density) { (if (H.toDp() < 600.dp) 6.dp else 62.dp).toPx() }) / px).toInt(); val rugEnd = (pileTop / px).toInt() + 1
        val step = progress / 10
        // The whole room is repainted for every tenth tidied. Only the first is worth waiting for; the rest are painted aside and swapped in.
        val paint = { n: Int -> Art.room(aw, ah, (top / px).toInt() - 14, wallY, rugEnd, n) }
        var painted by remember(aw, ah, wallY, rugEnd) { mutableStateOf(step to paint(step)) }; val room = painted.second
        LaunchedEffect(aw, ah, wallY, rugEnd, step) { if (painted.first != step) painted = step to withContext(Dispatchers.Default) { paint(step).also { it.image.prepareToDraw() } } }
        Image(room.image, null, Modifier.wrapContentSize(Alignment.TopStart, true).size(with(density) { (aw * px).toDp() }, with(density) { (ah * px).toDp() }), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)

        val rug = Rect(W * .015f, wallY * px + 12f * px, W * .985f, pileTop - 6 * px)
        // Fifty tiles on a small rug need to be smaller tiles.
        val room4 = sqrt(rug.width * max(1f, rug.height) / (density.density * density.density) / (400f * 540f)).coerceIn(.7f, 1.2f); val grow = listOf(.9f, 1f, 1.14f)[m.settings.tileSize] * room4
        val lays = remember(tick, W, H, grow) {
            s.onFloor(lib).mapNotNull { t ->
                if (t.isCrate) { var n = 0; var b = 0L; var f: FileItem? = null; for (id in t.ids) { val x = lib.byId[id] ?: continue; if (lib.isUndecided(x) && !lib.isProtected(x)) { n++; b += x.size; if (f == null) f = x } }; f ?: return@mapNotNull null
                    val a = Art.tile(Look.CRATE, (maxOf(Floor.tileDp(b), FloorPicture.CRATE_DP) * grow * density.density / px).roundToInt(), false, crateLabel(t.folder!!)); val (x, y, r) = Floor.place(t.slot); val w = a.px.w * px.toFloat(); val h = a.px.h * px.toFloat()
                    return@mapNotNull Lay(t, f, emptyList(), a, Offset(within(rug.left + x * rug.width, w / 2 + 4, W - w / 2 - 14 * density.density), within(rug.top + y * rug.height, rug.top + h / 2 - 2 * px, rug.bottom - h / 2 + 4 * px)), w, h, r * .3f, false, lib.decisions[f.id]?.deferred ?: 0, n, b).let { new -> kept[t.seq]?.takeIf { it.same(new) } ?: new.also { kept[t.seq] = it } } }
                val fs = t.ids.mapNotNull { lib.byId[it] }; val f = (t.keeper?.let { lib.byId[it] } ?: fs.firstOrNull()) ?: return@mapNotNull null
                val n = (Floor.tileDp(fs.maxOf { it.size }) * grow * density.density / px).roundToInt(); val old = lib.isOld(f); val a = Art.tile(f.look(), n, false, f.ext())
                val (x, y, r) = Floor.place(t.slot); val w = a.px.w * px.toFloat(); val h = a.px.h * px.toFloat()
                Lay(t, f, fs, a, Offset(within(rug.left + x * rug.width, w / 2 + 4, W - w / 2 - (if (t.isStack) 12 * density.density else 4f)), within(rug.top + y * rug.height, rug.top + h / 2 - 8 * px, rug.bottom - h / 2 + 4 * px)), w, h, r * .7f, old, lib.decisions[f.id]?.deferred ?: 0).let { new -> kept[t.seq]?.takeIf { it.same(new) } ?: new.also { kept[t.seq] = it } } // the same object for a tile that hasn't changed, so it isn't drawn again
            }.sortedByDescending { it.w * it.h } // big ones underneath, so a small file is never buried by a boulder
        }
        picked = picked.filterTo(HashSet()) { id -> lays.any { it.tile.seq == id } }.let { if (it.size == picked.size) picked else it }
        fun pileAt(p: Offset): Pile? = if (p.y < pileTop - 14 * density.density) null else Pile.entries[(p.x / (W / 3)).toInt().coerceIn(0, 2)]

        fun send(ids: Set<Int>, pile: Pile, moved: Offset = Offset.Zero, around: Boolean = false) {
            val named = lays.filter { it.tile.seq in ids }; if (named.isEmpty()) return
            // A crate with something protected in it doesn't go in the bin. Show what's in the way instead.
            val stuck = if (pile == Pile.BIN && !around) named.filter { it.tile.isCrate && s.guarded(it.tile, lib).isNotEmpty() } else emptyList(); stuck.firstOrNull()?.let { look = Look1(it.tile.seq); picked = emptySet() }; val l = named - stuck.toSet(); if (l.isEmpty()) return
            val want = LinkedHashMap<FileItem, Pile?>(); l.forEach { want.putAll(s.wishes(it.tile, pile, lib, around)) }
            val label = (if (l.size == 1) l[0].name else Fmt.count(l.size, "tile")) + " to ${pile.name.lowercase().replaceFirstChar(Char::uppercase)}"
            val done = m.decide(want, label); if (done.isEmpty()) { m.message = m.message ?: "The copy to keep has gone, so nothing was binned."; return }
            picked = emptySet(); buzz(HapticFeedbackConstants.CONTEXT_CLICK); l.singleOrNull { it.tile.isCrate }?.let { m.message = "${it.name}: ${Fmt.count(done.size)} ${when (pile) { Pile.KEEP -> "kept."; Pile.BIN -> "on the bin pile. Nothing deleted yet."; Pile.LATER -> "put aside for later." }}" }
            val fx = when (pile) { Pile.KEEP -> Fx.KEEP; Pile.BIN -> Fx.THUNK; Pile.LATER -> Fx.LATER }
            val fly = l.filter { x -> x.tile.ids.any { it in done } }
            if (calm) { m.sound.play(fx); bumps.merge(pile, 1, Int::plus) } else fly.take(MAX_FLYERS - flyers.size).forEachIndexed { i, x -> flyers += Flyer(x, x.centre + moved, pile, i == 0, i * 35) }.also { if (flyers.isEmpty()) m.sound.play(fx) }
        }
        val nowLays by rememberUpdatedState(lays); val nowSend by rememberUpdatedState<(Set<Int>, Pile, Offset) -> Unit> { a, b, o -> send(a, b, o) }
        fun lookAt(l: Lay) { if (l.tile.isStack || l.tile.isCrate) m.sound.play(Fx.FAN); look = Look1(l.tile.seq) }; val nowLook by rememberUpdatedState<(Lay) -> Unit> { lookAt(it) }
        val nowActs = remember { TileActs({ l -> val q = l.tile.seq; picked = if (q in picked) emptySet() else setOf(q) }, { nowLook(it) }, { l, p -> nowSend(setOf(l.tile.seq), p, Offset.Zero) }) }

        Box(Modifier.fillMaxSize().pointerInput(W, H) {
            awaitEachGesture {
                val down = awaitFirstDown(); val at = down.position; if (at.y > pileTop) return@awaitEachGesture
                val hit = nowLays.asReversed().let { l -> l.firstOrNull { it.hit(at, 0f) } ?: l.filter { it.hit(at, 8 * density.density) }.minByOrNull { (it.centre - at).getDistance() } }
                var moved = Offset.Zero; var state = 0 // 0 waiting, 1 dragging, 2 lasso, 3 held
                val limit = viewConfiguration.longPressTimeoutMillis; val began = down.uptimeMillis
                while (true) {
                    val e = if (state == 0 && hit != null) withTimeoutOrNull(max(1, limit - (currentEvent.changes.first().uptimeMillis - began))) { awaitPointerEvent() } else awaitPointerEvent()
                    if (e == null) { state = 3; buzz(HapticFeedbackConstants.LONG_PRESS); nowActs.look(hit!!); break }
                    val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) { ch.consume(); break }
                    moved = ch.position - at
                    if (state == 0 && moved.getDistance() > viewConfiguration.touchSlop) { if (hit != null) { state = 1; if (hit.tile.seq !in picked) picked = setOf(hit.tile.seq); dragging.value = true; m.sound.play(Fx.LIFT) } else state = 2 }
                    if (state == 1) { drag.value = moved; val o = pileAt(ch.position); if (o != over) { over = o; if (o != null) buzz(HapticFeedbackConstants.CLOCK_TICK) }; ch.consume() }
                    if (state == 2) { lasso.value = Rect(min(at.x, ch.position.x), min(at.y, ch.position.y), max(at.x, ch.position.x), max(at.y, ch.position.y)); ch.consume() }
                }
                when (state) {
                    0 -> if (hit != null) { picked = if (picked == setOf(hit.tile.seq)) emptySet() else setOf(hit.tile.seq); m.sound.play(if (picked.isEmpty()) Fx.TAP else Fx.LIFT); buzz(HapticFeedbackConstants.VIRTUAL_KEY) } else picked = emptySet()
                    1 -> { val to = over; dragging.value = false; over = null; drag.value = Offset.Zero; if (to != null) nowSend(picked, to, moved) else picked = emptySet() }
                    2 -> { val r = lasso.value?.inflate(18 * density.density); lasso.value = null; if (r != null) { picked = nowLays.filter { r.contains(it.centre) }.mapTo(HashSet()) { it.tile.seq }; if (picked.isNotEmpty()) m.sound.play(Fx.FAN) } }
                }
            }
        }) {
            lays.forEach { l -> key(l.tile.seq) { FloorTile(l, l.tile.seq in picked, dragging, drag, px, calm, nowActs) } }
            Canvas(Modifier.fillMaxSize()) { lasso.value?.let { r -> drawRect(Color(0x55F8C53A), r.topLeft, r.size); drawRect(c(INK), r.topLeft, r.size, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())))) } }
        }

        // ---- piles ----
        val counts = remember(tick) { val d = lib.decisions.values.filter { it.session == s.id }; Pile.entries.associateWith { p -> d.count { it.pile == p } } }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = with(density) { bottom.toDp() }).height(pileDp).zIndex(4f)) {
            Pile.entries.forEach { p ->
                val line = when (p) { Pile.KEEP -> Fmt.count(counts.getValue(p)); Pile.BIN -> if (review.first == 0) "Empty" else "${review.first} · ${Fmt.size(review.second)}"; Pile.LATER -> Fmt.count(counts.getValue(p)) }
                PileView(p, line, picked.isNotEmpty(), over == p, bumps[p] ?: 0, counts.getValue(p) > 0, Modifier.weight(1f)) { if (picked.isNotEmpty()) send(picked, p) else if (p == Pile.BIN && review.first > 0) nav.go(Route.BIN) else m.message = "Tap a file first, then a pile. Or drag it over." }
            }
        }
        Flying(flyers) { f -> FlyerView(f, px, Offset(W * (f.pile.ordinal * 2 + 1) / 6, pileTop + pileH * .3f)) { if (f.first) m.sound.play(when (f.pile) { Pile.KEEP -> Fx.KEEP; Pile.BIN -> Fx.THUNK; Pile.LATER -> Fx.LATER }); bumps.merge(f.pile, 1, Int::plus); flyers -= f } }

        // ---- top ----
        Column(Modifier.zIndex(6f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(8.dp, 6.dp), Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Btn("", "pause", say = "Menu") { menu = true }
                Box(Modifier.weight(1f).height(44.dp).drawBehind { val e = 3.dp.toPx(); drawRect(c(INK)); drawRect(c(0xFF7D5CAB), Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e)); drawRect(c(LEAF), Offset(e, e), Size((size.width - 2 * e) * progress / 100f, size.height - 2 * e)) }, Alignment.Center) { Box(Modifier.background(c(CREAM)).padding(8.dp, 3.dp)) { T("Floor tidy: $progress%", 18) } }
                Btn("", "undo", on = m.canUndo, say = "Undo") { m.undo() }
            }
            if (s.scope.isNotEmpty()) { val (n, b) = remember(lib.files, s.id) { val l = Folders.files(s.scope, lib.files); l.size to l.sumOf { it.size } }
                Row(Modifier.fillMaxWidth().height(scopeDp - 6.dp).background(c(INK)).padding(3.dp).background(c(LILAC)).padding(8.dp, 1.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ic("folder", 18.dp); Column(Modifier.weight(1f)) { T("Cleaning: ${Folders.title(s.scope)}", 14, lines = 1); T("${Fmt.count(n)} · ${Fmt.size(b)}", 14, lines = 1) } } }
            val one = lays.singleOrNull { it.tile.seq in picked }
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).block(if (picked.isNotEmpty()) SUN else CREAM).padding(11.dp, 6.dp, 8.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                val text = when { m.message != null -> m.message!!
                    one != null -> if (one.tile.isCrate) "${one.name}\nWhole folder: ${Fmt.count(one.count)} · ${Fmt.size(one.bytes)}" else if (one.tile.isStack) "${one.files.size} identical copies. Bin keeps one and gives back ${Fmt.size(one.size)}." else "${one.file.name}\n${Fmt.size(one.file.size)} · ${ago(one.file.date)}"
                    picked.isNotEmpty() -> "${picked.size} picked up · ${Fmt.size(lays.filter { it.tile.seq in picked }.sumOf { it.size })}. Tap a pile."
                    review.first > 0 -> "Bin pile: ${sizeLine(review.first, review.second, m.totals.used)}"
                    else -> "Tap a file, then a pile. Or drag it. Drag across the rug to grab a patch." }
                T(text, 16, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, lines = 2)
                if (one != null) Btn("Look", size = 16) { lookAt(one) }
            }
        }
        LaunchedEffect(m.message) { if (m.message != null) { kotlinx.coroutines.delay(2600); m.message = null } }

        banner?.let { w -> Box(Modifier.fillMaxSize().zIndex(8f).then(if (opening) Modifier else Modifier.background(Color(0x992B1D3A)).clickable(remember { MutableInteractionSource() }, null) {}), Alignment.Center) {
            Card(Modifier.widthIn(max = 380.dp).padding(18.dp)) {
                T("Now: ${w.label}", 27, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().semantics { heading() })
                T("${Fmt.count(remember(tick, w) { s.view(lib).open.count { it.wave == w } }, "tile")} in this wave.", 17, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                if (!opening) { Btn("Keep going", "play", Modifier.fillMaxWidth(), true) { banner = null }; if (review.first > 0) Btn("Review the bin (${review.first})", "bin", Modifier.fillMaxWidth()) { banner = null; nav.go(Route.BIN) }; Btn("Stop here for now", "home", Modifier.fillMaxWidth()) { nav.swap(Route.END) } }
            } } }
        if (menu) Box(Modifier.zIndex(9f)) { Sheet("Paused", { menu = false }) {
            Btn("Carry on", "play", Modifier.fillMaxWidth(), true) { menu = false }
            if (review.first > 0) Btn("Review the bin (${review.first})", "bin", Modifier.fillMaxWidth()) { menu = false; nav.go(Route.BIN) }
            Btn(if (s.mode == Mode.QUICK) "Finish this tidy" else "Finish for now", "tick", Modifier.fillMaxWidth()) { nav.swap(Route.END) }
            Btn("How it works", "help", Modifier.fillMaxWidth()) { nav.go(Route.HOW) }; Btn("Settings", "gear", Modifier.fillMaxWidth()) { nav.go(Route.SETTINGS) }
            T("Everything is saved as you go. Nothing has left your phone's storage.", 16, 0xFF5B4660) } }
        look?.let { l -> val t = s.tiles.firstOrNull { it.seq == l.seq } ?: run { look = null; return@let }
            /** From the preview: a tile on the rug flies to its pile as usual, one still buried just goes. */
            fun put(seq: Int, p: Pile, around: Boolean = false) { look = null; if (lays.any { it.tile.seq == seq }) send(setOf(seq), p, around = around) else s.tiles.firstOrNull { it.seq == seq }?.let { b -> val f = b.ids.firstNotNullOfOrNull { lib.byId[it] }; if (f != null && m.decide(s.wishes(b, p, lib), "${f.name} to ${p.name.lowercase().replaceFirstChar(Char::uppercase)}").isNotEmpty()) { m.sound.play(when (p) { Pile.KEEP -> Fx.KEEP; Pile.BIN -> Fx.THUNK; Pile.LATER -> Fx.LATER }); bumps.merge(p, 1, Int::plus) } } }
            Box(Modifier.zIndex(9f)) { if (t.isCrate) CrateSheet(t, s, { look = null }) { p, around -> put(t.seq, p, around) } else if (t.isStack) { val copies = t.ids.mapNotNull { m.lib.byId[it] }; var big by remember { mutableStateOf<Int?>(null) }
                    StackSheet(copies, t.keeper, { look = null }, { big = it }) { p -> put(t.seq, p) }; big?.let { n -> Viewer(copies.map { Peek(it, it.id) }, n, { big = null }, null) } }
                else { val all = remember(l) { val v = s.view(lib); v.open.filter { it.wave == t.wave && !it.isCrate }.mapNotNull { x -> val f = (x.keeper ?: x.ids.firstOrNull())?.let { lib.byId[it] } ?: x.ids.firstNotNullOfOrNull { lib.byId[it] }; f?.let { Peek(it, "${x.seq}", if (x.isStack) s.openFiles(x, lib).count { o -> o.id != x.keeper } + 1 else 1) } } }
                    Viewer(all, all.indexOfFirst { it.key == "${l.seq}" }.coerceAtLeast(0), { look = null }) { k, p -> put(k.key.toInt(), p) } } } }
    }
}
/** The first word of a folder's name, in the few letters the label can show. */
private fun crateLabel(path: String) = java.text.Normalizer.normalize(path.substringAfterLast('/'), java.text.Normalizer.Form.NFD).filter { it.code < 0x300 || it.code > 0x36F }.uppercase().split(Regex("[^A-Z0-9]+")).firstOrNull { it.isNotEmpty() }.orEmpty()
/** Which tile is being looked at. */
private class Look1(val seq: Int)
private class TileActs(val pick: (Lay) -> Unit, val look: (Lay) -> Unit, val send: (Lay, Pile) -> Unit)
/** On its own, so a tile landing redraws the tiles in the air and not the whole floor. */
@Composable private fun Flying(l: List<Flyer>, one: @Composable (Flyer) -> Unit) { l.toList().forEach { f -> key(f) { one(f) } } }
/** On its own, so picking one up or moving it leaves the other forty-nine alone. */
@Composable private fun FloorTile(l: Lay, on: Boolean, dragging: State<Boolean>, drag: State<Offset>, px: Int, calm: Boolean, acts: TileActs) {
    val lift = animateFloatAsState(if (on) 1f else 0f, if (calm) snap() else tween(110), label = "lift")
    TileView(l, on, lift, Modifier.zIndex(if (on) 5f else 0f).graphicsLayer { val d = if (on && dragging.value) drag.value else Offset.Zero; val up = lift.value; translationX = l.centre.x - l.w / 2 + d.x; translationY = l.centre.y - l.h / 2 + d.y - up * 5 * px; rotationZ = l.turn * (1 - up); scaleX = 1 + up * .08f; scaleY = scaleX }
        .semantics { contentDescription = l.spoken; selected = on; onClick("Pick up") { acts.pick(l); true }; onLongClick("Look closer") { acts.look(l); true }
            customActions = Pile.entries.map { p -> CustomAccessibilityAction(p.name.lowercase()) { acts.send(l, p); true } } })
}
private val still = mutableFloatStateOf(0f)
private const val MAX_FLYERS = 12
/** Like coerceIn, but settles for the middle when the tile is bigger than the space (split screen). */
private fun within(v: Float, lo: Float, hi: Float) = if (lo > hi) (lo + hi) / 2 else v.coerceIn(lo, hi)

@Composable private fun TileView(l: Lay, on: Boolean, lift: State<Float>, modifier: Modifier) {
    val m = LocalModel.current; val d = LocalDensity.current; val a = l.art; val img by produceState(if (l.tile.isCrate) null else m.thumbs.cached(l.file), l.file.stamp) { if (value == null && !l.tile.isCrate) value = m.thumbs.get(l.file) }
    val shade = a.shade.image; val dust = if (l.old && a.ww > 0) a.dust.image else null
    val art = remember(a, l.old) { if (l.old && a.ww == 0) Art.tile(l.file.look(), a.px.w, true, l.file.ext()).px.image else a.px.image }
    Box(modifier.size(with(d) { l.w.toDp() }, with(d) { l.h.toDp() })) {
        Canvas(Modifier.fillMaxSize()) {
            val s = size.width / a.px.w; fun put(i: ImageBitmap, x: Float, y: Float) = drawImage(i, IntOffset.Zero, IntSize(i.width, i.height), IntOffset(x.roundToInt(), y.roundToInt()), IntSize((i.width * s).roundToInt(), (i.height * s).roundToInt()), filterQuality = FilterQuality.None)
            put(shade, s + lift.value * 3 * s, 2 * s + lift.value * 7 * s)
            if (l.tile.isStack) { val back = a.back.image; put(back, 4 * s, -5 * s); put(back, 1 * s, -3 * s) }
            if (on) a.lit.let { put(it.image, -3 * s, -3 * s) }
            put(art, 0f, 0f)
            img?.let { i -> if (a.ww > 0) { val ww = a.ww * s; val wh = a.wh * s; val k = min(i.width / ww, i.height / wh); val sw = (ww * k).toInt().coerceAtLeast(1); val sh = (wh * k).toInt().coerceAtLeast(1)
                drawImage(i, IntOffset((i.width - sw) / 2, (i.height - sh) / 2), IntSize(sw, sh), IntOffset((a.wx * s).roundToInt(), (a.wy * s).roundToInt()), IntSize(ww.roundToInt(), wh.roundToInt()), filterQuality = FilterQuality.Low) } }
            dust?.let { put(it, 0f, 0f) }
        }
        if (l.tile.isCrate) Badge("%,d".format(l.count), PLUM, 0xFFFFFFFF, Modifier.align(Alignment.TopEnd).offset(8.dp, (-8).dp), "folder")
        else if (l.tile.isStack) Badge("×${l.tile.badge}", RED, 0xFFFFFFFF, Modifier.align(Alignment.TopEnd).offset(8.dp, (-8).dp))
        else if (l.later > 0) Badge("${l.later}", 0xFF9A72CF, 0xFFFFFFFF, Modifier.align(Alignment.TopEnd).offset(8.dp, (-8).dp), "clock")
    }
}
@Composable fun Badge(t: String, fill: Long, ink: Long, modifier: Modifier = Modifier, icon: String? = null) = Row(modifier.background(c(INK)).padding(2.dp).background(c(fill)).padding(4.dp, 1.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { if (icon != null) Ic(icon, 12.dp, ink); T(t, 14, ink) }

@Composable private fun FlyerView(f: Flyer, px: Int, to: Offset, landed: () -> Unit) {
    val t = remember { Animatable(0f) }; LaunchedEffect(Unit) { t.animateTo(1f, tween(if (f.pile == Pile.BIN) 360 else 420, f.delay, if (f.pile == Pile.BIN) FastOutLinearInEasing else FastOutSlowInEasing)); landed() }
    TileView(f.lay, false, still, Modifier.zIndex(7f).graphicsLayer { val k = t.value; val hop = sin(k * PI).toFloat() * (if (f.pile == Pile.LATER) 20 else 70) * px / 2; translationX = f.from.x + (to.x - f.from.x) * k - f.lay.w / 2; translationY = f.from.y + (to.y - f.from.y) * k - hop - f.lay.h / 2; val sc = 1 - k * .62f; scaleX = sc; scaleY = sc; rotationZ = if (f.pile == Pile.BIN) k * 150 else f.lay.turn * (1 - k); alpha = if (k > .92f) (1 - k) / .08f else 1f })
}

@Composable private fun PileView(p: Pile, line: String, ready: Boolean, over: Boolean, bump: Int, full: Boolean, modifier: Modifier, click: () -> Unit) {
    val calm = LocalModel.current.settings.calm; val hop = remember { Animatable(0f) }; LaunchedEffect(bump) { if (bump > 0 && !calm) { hop.snapTo(1f); hop.animateTo(0f, spring(.35f, 500f)) } }
    val up by animateFloatAsState(if (over) 1f else if (ready) .35f else 0f, if (calm) snap() else tween(120), label = "ready")
    val name = when (p) { Pile.KEEP -> "Keep"; Pile.BIN -> "Bin"; Pile.LATER -> "Later" }
    Column(modifier.fillMaxHeight().padding(4.dp, 0.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = click).clearAndSetSemantics { contentDescription = "$name pile, $line"; role = Role.Button; onClick { click(); true } }, Arrangement.Bottom, Alignment.CenterHorizontally) {
        Box(Modifier.size(100.dp, 82.dp).graphicsLayer { translationY = -up * 7.dp.toPx(); val k = 1 + up * .08f; scaleX = k + hop.value * .06f; scaleY = k - hop.value * .1f; transformOrigin = TransformOrigin(.5f, 1f) }, Alignment.BottomCenter) {
            val art = when (p) { Pile.KEEP -> if (full) Art.crateFull else Art.crate; Pile.BIN -> Art.bin; Pile.LATER -> Art.tray }
            val lit = remember(art) { art.outlined(0xFFFFFFFF, 2) }; if (ready || over) Pic(lit, modifier = Modifier.offset(y = 4.dp)); Pic(art)
            if (p == Pile.BIN) Pic(Art.lid, modifier = Modifier.offset(y = (-62).dp).graphicsLayer { translationY = -(up * 9 + hop.value * 9).dp.toPx(); rotationZ = -(up * 16 + hop.value * 12); transformOrigin = TransformOrigin(0f, 1f) })
        }
        Column(Modifier.fillMaxWidth().block(if (over) SUN else CREAM).padding(2.dp, 4.dp, 2.dp, 7.dp), horizontalAlignment = Alignment.CenterHorizontally) { T(name, 19); T(line, 13, lines = 1) }
    }
}

@Composable private fun StackSheet(files: List<FileItem>, keeper: String?, close: () -> Unit, see: (Int) -> Unit, to: (Pile) -> Unit) {
    val m = LocalModel.current; val keep = files.firstOrNull { it.id == keeper } ?: files.firstOrNull() ?: return; val sha = m.lib.analysis[keep.id]?.sha256; val extras = files.filter { it.id != keep.id }
    val why = remember(keep.id) { Duplicates.pickKeeper(files, m.lib).let { (best, why) -> if (best.id == keep.id) why else KeepReason.CHOSEN } }
    Sheet("${files.size} identical copies", close) {
        T("${why.text} Bin the rest and get back ${Fmt.size(extras.sumOf { it.size })}.", 18)
        T("Tap a picture to see it full size.", 15, 0xFF5B4660)
        files.forEachIndexed { n, f -> val on = f.id == keep.id
            Row(Modifier.fillMaxWidth().block(if (on) LEAF else CREAM).clickable(role = Role.RadioButton) { if (sha != null && !on) { m.chooseCopy(sha, f); m.sound.play(Fx.LIFT) } }.semantics { selected = on }.padding(8.dp, 8.dp, 8.dp, 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Thumb(f, Modifier.size(84.dp).clickable(onClickLabel = "See it full size", role = Role.Button) { see(n) }.semantics { contentDescription = "Picture of ${f.name}" }); Column(Modifier.weight(1f)) { T(if (on) "Keeping this one" else "Tap to keep this one instead", 16); T(f.name, 15, 0xFF5B4660, lines = 1); T("${f.folder} · ${day(f.date)}", 14, 0xFF5B4660, lines = 2) } } }
        Btn("Bin the other ${extras.size}", "bin", Modifier.fillMaxWidth(), true) { to(Pile.BIN) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Keep all", modifier = Modifier.weight(1f)) { to(Pile.KEEP) }; Btn("Later", modifier = Modifier.weight(1f)) { to(Pile.LATER) } }
    }
}
