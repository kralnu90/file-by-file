package com.kralnugames.filebyfile.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.kralnugames.filebyfile.*
import com.kralnugames.filebyfile.R
import com.kralnugames.filebyfile.core.*

val Pix = FontFamily(Font(R.font.brick_pixel))
val LocalModel = staticCompositionLocalOf<Model> { error("no model") }
val LocalNav = staticCompositionLocalOf<Nav> { error("no nav") }
fun c(v: Long) = Color(v)

@Composable fun T(s: String, size: Int = 18, col: Long = INK, align: TextAlign = TextAlign.Start, lines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) =
    BasicText(s, modifier, TextStyle(color = c(col), fontSize = size.sp, lineHeight = (size * 1.28f).sp, fontFamily = Pix, textAlign = align), maxLines = lines, overflow = TextOverflow.Ellipsis)
@Composable fun H(s: String) = T(s, 22, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp).semantics { heading() })

@Composable fun Pic(p: Px, label: String? = null, scale: Dp = 2.dp, modifier: Modifier = Modifier) = Image(p.image, label, modifier.size(scale * p.w, scale * p.h), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)
@Composable fun Ic(n: String, size: Dp = 24.dp, col: Long = INK) = Image(Icons.get(n, col).image, null, Modifier.size(size * 13 / 12, size), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None)

/** Chunky ink border with a lip along the bottom that squashes when pressed. */
fun Modifier.block(fill: Long, lip: Long = 0xFFD2AD7C, down: Boolean = false, edge: Dp = 3.dp): Modifier = drawBehind {
    val e = edge.toPx().toInt().toFloat(); val l = if (down) 0f else e
    drawRect(c(INK), Offset(e, 0f), Size(size.width - 2 * e, size.height)); drawRect(c(INK), Offset(0f, e), Size(size.width, size.height - 2 * e))
    drawRect(c(fill), Offset(e, e + (e - l)), Size(size.width - 2 * e, size.height - 2 * e - l - (e - l))); if (!down) drawRect(c(lip), Offset(e, size.height - 2 * e), Size(size.width - 2 * e, e))
}
fun DrawScope.frame(col: Long, w: Float) { drawRect(c(col), size = Size(size.width, w)); drawRect(c(col), Offset(0f, size.height - w), Size(size.width, w)); drawRect(c(col), size = Size(w, size.height)); drawRect(c(col), Offset(size.width - w, 0f), Size(w, size.height)) }

@Composable fun Btn(label: String, icon: String? = null, modifier: Modifier = Modifier, primary: Boolean = false, fill: Long = if (primary) SUN else CREAM, size: Int = if (primary) 25 else 18, on: Boolean = true, say: String? = null, column: Boolean = false, click: () -> Unit) {
    val m = LocalModel.current; val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val inner: @Composable () -> Unit = { if (icon != null) Ic(icon, if (primary) 28.dp else 24.dp, if (on) INK else 0xFF8A7A90); if (label.isNotEmpty()) T(label, size, if (on) INK else 0xFF8A7A90, TextAlign.Center) }
    val mod = modifier.block(if (on) fill else 0xFFE3D2C0, if (fill == SUN) SUND else 0xFFD2AD7C, down).clickable(src, null, on, role = Role.Button) { m.sound.play(Fx.TAP); click() }.then(if (say != null) Modifier.semantics { contentDescription = say } else Modifier)
        .defaultMinSize(48.dp, if (primary) 64.dp else 50.dp).padding(horizontal = if (column) 4.dp else 12.dp, vertical = 9.dp).offset(y = if (down) 3.dp else 0.dp)
    if (column) Column(mod, Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { inner() } else Row(mod, Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { inner() }
}

@Composable fun Card(modifier: Modifier = Modifier, fill: Long = CREAM, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth().block(fill).padding(14.dp, 13.dp, 14.dp, 17.dp), Arrangement.spacedBy(7.dp), content = content)

/** A page with its Back button always in the same place. */
@Composable fun Page(title: String, back: (() -> Unit)? = null, scroll: Boolean = true, foot: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val nav = LocalNav.current
    Column(Modifier.fillMaxSize().background(c(PAPER))) {
        Row(Modifier.fillMaxWidth().background(c(LILAC)).drawBehind { drawRect(c(INK), Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx())) }.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(10.dp, 9.dp, 10.dp, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Btn("Back") { (back ?: nav::back)() }; T(title, 23, modifier = Modifier.weight(1f).semantics { heading() }, lines = 2) }
        val body = Modifier.weight(1f).fillMaxWidth()
        Column(if (scroll) body.verticalScroll(rememberScrollState()).padding(14.dp, 14.dp).then(if (foot == null) Modifier.navigationBarsPadding() else Modifier) else body, Arrangement.spacedBy(11.dp), content = content)
        if (foot != null) Column(Modifier.fillMaxWidth().background(c(CREAM)).drawBehind { drawRect(c(INK), size = Size(size.width, 3.dp.toPx())) }.navigationBarsPadding().padding(12.dp, 12.dp, 12.dp, 10.dp), Arrangement.spacedBy(8.dp), content = foot)
    }
}

/** A panel over whatever's behind it. */
@Composable fun Sheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.activity.compose.BackHandler(onBack = close)
    Box(Modifier.fillMaxSize().background(Color(0xCC2B1D3A)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = close).safeDrawingPadding().padding(12.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().background(c(PAPER)).drawBehind { frame(INK, 4.dp.toPx()) }.clickable(remember { MutableInteractionSource() }, null) {}.semantics { paneTitle = title }.padding(4.dp)) {
            Row(Modifier.fillMaxWidth().background(c(LILAC)).padding(12.dp, 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { T(title, 22, modifier = Modifier.weight(1f).semantics { heading() }, lines = 2); Btn("Close", click = close) }
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(14.dp), Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

@Composable fun Bar(tenths: Int, fill: Long, modifier: Modifier = Modifier) = Canvas(modifier.fillMaxWidth().height(16.dp)) { val e = 2.dp.toPx(); drawRect(c(INK)); drawRect(c(0xFFE3D2C0), Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e)); if (tenths > 0) drawRect(c(fill), Offset(e, e), Size(maxOf(e, (size.width - 2 * e) * tenths / 1000f), size.height - 2 * e)) }

@Composable fun Toggle(label: String, hint: String?, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { set(!on) }.semantics(true) { toggleableState = androidx.compose.ui.state.ToggleableState(on) }.padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { T(label, 19); if (hint != null) T(hint, 15, 0xFF5B4660) }
    Box(Modifier.width(72.dp).block(if (on) LEAF else 0xFFE3D2C0).padding(vertical = 13.dp), Alignment.Center) { T(if (on) "On" else "Off") } }
@Composable fun <V> Choice(label: String, hint: String?, options: List<Pair<V, String>>, now: V, set: (V) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
    T(label, 19); if (hint != null) T(hint, 15, 0xFF5B4660)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { options.forEach { (v, l) -> Btn(l, modifier = Modifier.weight(1f).semantics { selected = v == now }, fill = if (v == now) LEAF else CREAM, size = 16) { set(v) } } } }

/** A real picture of the file, or its floor artwork if it hasn't got one. */
@Composable fun Thumb(f: FileItem, modifier: Modifier = Modifier, px: Int = 256, fit: Boolean = false, behind: Long = 0xFFD9C7E8) {
    val m = LocalModel.current; val img by produceState(m.thumbs.cached(f, px), f.stamp, px) { if (value == null) value = m.thumbs.get(f, px) }
    Box(modifier.background(c(behind)), Alignment.Center) { val i = img; if (i != null) Image(i, null, Modifier.fillMaxSize(), contentScale = if (fit) ContentScale.Fit else ContentScale.Crop) else Pic(Art.tile(f.look(), 28, false, f.ext()).px, null, 1.6.dp) }
}

/** Sizes with their share of used space, the way the whole app says it. */
fun sizeLine(n: Int, size: Long, used: Long) = "${Fmt.count(n)} · ${Fmt.size(size)} · ${Fmt.pct(size, used)} of used space"
fun ago(t: Long, now: Long = System.currentTimeMillis()): String { val d = (now - t) / DAY_MS; val min = (now - t) / 60_000; return when { t <= 0 -> "never"; min < 1 -> "just now"; min < 60 -> Fmt.count(min.toInt(), "minute") + " ago"; d < 1 -> Fmt.count((min / 60).toInt(), "hour") + " ago"; d < 60 -> Fmt.count(d.toInt(), "day") + " ago"; d < 730 -> "${Math.round(d / 30.4)} months ago"; else -> Fmt.count((d / 365).toInt(), "year") + " ago" } }
/** Making a date formatter is slow, and a page of files needs dozens of dates, so keep one. Only used while drawing, so only on one thread. */
private var dates: Pair<java.util.Locale, java.text.DateFormat>? = null
fun day(t: Long): String { if (t <= 0) return "unknown"; val l = java.util.Locale.getDefault(); val d = dates?.takeIf { it.first == l } ?: (l to java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, l)).also { dates = it }; return d.second.format(java.util.Date(t)) }

enum class Route { HOME, FLOOR, END, SPACE, BUCKETS, BUCKET, BIN, REPORT, TRASH, HISTORY, SETTINGS, SIGHT, PROTECTED, APPS, MORE, HOW, NEWS, CREDITS, PRIVACY, ABOUT, FOLDERS }
class Nav { private val stack = mutableStateListOf(Route.HOME); var arg by mutableStateOf(""); val now get() = stack.last(); val deep get() = stack.size > 1
    fun go(r: Route, a: String = arg) { arg = a; stack.remove(r); stack += r }
    fun back() { if (deep) stack.removeAt(stack.lastIndex) }
    fun home() { while (deep) stack.removeAt(stack.lastIndex) }
    fun swap(r: Route) { if (deep) stack.removeAt(stack.lastIndex); go(r) } }
