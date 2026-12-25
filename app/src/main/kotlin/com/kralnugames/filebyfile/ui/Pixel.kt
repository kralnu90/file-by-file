package com.kralnugames.filebyfile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.*

/** All pixel art is drawn by code at one bitmap pixel per art pixel, then scaled up in whole steps. Same tools as Brick by Brick. */
class Px(val w: Int, val h: Int) {
    val bmp: Bitmap = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
    private val c = Canvas(bmp); private val p = Paint().apply { isAntiAlias = false }
    fun rect(x: Int, y: Int, w: Int, h: Int, col: Long) { if (w <= 0 || h <= 0) return; p.color = col.toInt(); c.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), p) }
    fun ell(cx: Double, cy: Double, rx: Double, ry: Double, col: Long) { var y = ceil(cy - ry).toInt(); while (y <= cy + ry) { val t = 1 - ((y - cy) / (ry + .2)).pow(2); if (t >= 0) { val k = sqrt(t) * rx; val a = (cx - k).roundToInt(); rect(a, y, (cx + k).roundToInt() - a + 1, 1, col) }; y++ } }
    fun ell(cx: Int, cy: Int, rx: Int, ry: Int, col: Long) = ell(cx.toDouble(), cy.toDouble(), rx.toDouble(), ry.toDouble(), col)
    fun poly(col: Long, vararg pts: Int) { val n = pts.size / 2; val ys = (0 until n).map { pts[it * 2 + 1] }
        for (y in ys.min()..ys.max()) { val xs = ArrayList<Double>(); for (i in 0 until n) { val x1 = pts[i * 2]; val y1 = pts[i * 2 + 1]; val j = (i + 1) % n; val x2 = pts[j * 2]; val y2 = pts[j * 2 + 1]
            if (y1 == y2) { if (y == y1) { xs += x1.toDouble(); xs += x2.toDouble() } } else if (y >= min(y1, y2) && y <= max(y1, y2)) xs += x1 + (x2 - x1).toDouble() * (y - y1) / (y2 - y1) }
            if (xs.isNotEmpty()) { val a = xs.min().roundToInt(); rect(a, y, xs.max().roundToInt() - a + 1, 1, col) } } }
    fun rrect(x: Int, y: Int, w: Int, h: Int, r: Int, col: Long) { for (i in 0 until h) { val d = if (i < r) r - i else if (i >= h - r) r - (h - 1 - i) else 0; val k = if (d > 0) (r - sqrt(max(0.0, r * r - (d - .5).pow(2)))).roundToInt() else 0; rect(x + k, y + i, w - 2 * k, 1, col) } }
    fun bits(rows: List<String>, x: Int, y: Int, col: Long) = rows.forEachIndexed { j, r -> r.forEachIndexed { i, ch -> if (ch == '#') rect(x + i, y + j, 1, 1, col) } }
    fun draw(o: Px, x: Int, y: Int) = c.drawBitmap(o.bmp, x.toFloat(), y.toFloat(), null)
    fun clear(x: Int, y: Int, w: Int, h: Int) { p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR); rect(x, y, w, h, INK); p.xfermode = null }
    fun silhouette(col: Long): Px { val o = Px(w, h); val q = Paint(); o.c.drawBitmap(bmp, 0f, 0f, null); q.color = col.toInt(); q.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN); o.c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), q); return o }
    /** The same picture with an n-pixel edge all round. */
    fun outlined(col: Long, n: Int = 1): Px { val o = Px(w + 2 * n, h + 2 * n); val s = silhouette(col); for (dx in -n..n) for (dy in -n..n) if (abs(dx) + abs(dy) <= n + (if (n > 1) 1 else 0)) o.draw(s, n + dx, n + dy); o.draw(this, n, n); return o }
    val image: ImageBitmap by lazy { bmp.asImageBitmap() }
}

const val INK = 0xFF2B1D3AL; const val CREAM = 0xFFFFF1D6L; const val PAPER = 0xFFFFE6BDL; const val SUN = 0xFFF8C53AL; const val SUND = 0xFFC98527L; const val RED = 0xFFE0483FL
const val BLUE = 0xFF3C7CE0L; const val GREEN = 0xFF3FA856L; const val PLUM = 0xFF5A3F7EL; const val LILAC = 0xFFB592E0L; const val LEAF = 0xFF93E07CL; const val WOOD = 0xFFC98A55L; const val WOODL = 0xFFECB87FL; const val WOODD = 0xFFA8703FL

object Icons {
    private val all = mapOf(
        "gear" to ".....##.....|.#.####.#...|###....###..|.##....##...|###.##.####.|##.####.###.|##.####.###.|###.##.####.|.##....##...|###....###..|.#.####.#...|.....##.....",
        "apps" to ".####..####.|.####..####.|.####..####.|.####..####.|............|............|.####..####.|.####..####.|.####..####.|.####..####.|............|............",
        "more" to "............|............|............|............|.##..##..##.|.##..##..##.|.##..##..##.|............|............|............|............|............",
        "help" to "...#####....|..##...##...|..##...##...|.......##...|......##....|.....##.....|.....##.....|............|.....##.....|.....##.....|............|............",
        "news" to ".....##.....|.....##.....|....####....|############|.##########.|..########..|...######...|..########..|..###..###..|.##......##.|............|............",
        "people" to "...####.....|..######....|..######....|...####.....|............|..######....|.########...|##########..|##########..|##########..|............|............",
        "mail" to "............|###########.|##.......##.|#.##...##.#.|#...###...#.|#.........#.|#.........#.|#.........#.|###########.|............|............|............",
        "heart" to "............|.###...###..|#####.#####.|###########.|###########.|###########.|.#########..|..#######...|...#####....|....###.....|.....#......|............",
        "again" to "............|....#####.#.|...##...###.|..##....###.|..##...####.|..##........|..##.....##.|...##...##..|....#####...|............|............|............",
        "play" to "..##........|..####......|..######....|..########..|..#########.|..#########.|..########..|..######....|..####......|..##........|............|............",
        "pause" to "............|.###...###..|.###...###..|.###...###..|.###...###..|.###...###..|.###...###..|.###...###..|.###...###..|.###...###..|............|............",
        "home" to ".....#......|....###.....|...#####....|..#######...|.#########..|###########.|..#######...|..##...##...|..##...##...|..##...##...|............|............",
        "undo" to "............|...#........|..##........|.########...|##########..|.##.....###.|..##.....##.|...#.....##.|........###.|...######...|...####.....|............",
        "bin" to "....####....|.##########.|............|.##########.|.##.#..#.##.|..#.#..#.#..|..#.#..#.#..|..#.#..#.#..|..#.#..#.#..|..########..|............|............",
        "clock" to "...######...|..##....##..|.##..##..##.|##...##...##|##...##...##|##...####.##|##...####.##|##........##|.##......##.|..##....##..|...######...|............",
        "shield" to ".....##.....|.##########.|.##########.|.##########.|.##########.|.##########.|..########..|..########..|...######...|....####....|.....##.....|............",
        "eye" to "............|............|...######...|.##......##.|##...##...##|##..####..##|##...##...##|.##......##.|...######...|............|............|............",
        "chart" to "............|........###.|........###.|....###.###.|....###.###.|....###.###.|###.###.###.|###.###.###.|###.###.###.|###########.|............|............",
        "bucket" to "..########..|.##......##.|############|.##########.|.##########.|.##########.|..########..|..########..|..########..|...######...|............|............",
        "folder" to "............|.####.......|.##########.|.##########.|.##########.|.##########.|.##########.|.##########.|.##########.|............|............|............",
        "note" to "...########.|...########.|...##....##.|...##....##.|...##....##.|...##....##.|.####..####.|#####.#####.|#####.#####.|.###...###..|............|............",
        "tick" to "............|..........##.|.........###.|........###.|.......###..|##....###...|###..###....|.######.....|..####......|...##.......|............|............",
        "photo" to "############|##........##|##.##.....##|##.##..#..##|##.....###.#|##.#..#####.|##.########.|##########.#|############|............|............|............")
    fun rows(n: String) = all.getValue(n).split('|')
    private val made = HashMap<String, Px>()
    fun get(n: String, col: Long = INK) = made.getOrPut("$n$col") { Px(13, 12).apply { bits(rows(n), 0, 0, col) } }
}

/** What sort of thing a file looks like on the floor. The letter is used in saved before-pictures. */
enum class Look(val code: Char, val title: String) { PHOTO('p', "Photo"), VIDEO('v', "Video"), BOULDER('b', "Huge video"), SCREENSHOT('s', "Screenshot"), BOX('d', "Document"), AUDIO('a', "Audio"), CRATE('c', "Folder") }

/** A tile's artwork. Real pictures show through the window at [wx],[wy]. */
class TileArt(val px: Px, val wx: Int, val wy: Int, val ww: Int, val wh: Int) { 
    // Made once for each kind of tile and shared, not once for every tile every time it's drawn or thrown.
    val lit: Px by lazy { px.outlined(0xFFFFFFFF, 2).outlined(INK) }; val shade: Px by lazy { px.silhouette(0x662B1D3A) }; val back: Px by lazy { px.outlined(INK) }; val dust: Px by lazy { Art.dustOver(this) } }

object Art {
    private val tiles = HashMap<String, TileArt>()
    /** [n] is the tile's width in art pixels. */
    fun tile(look: Look, n: Int, dusty: Boolean, tag: String = ""): TileArt = tiles.getOrPut("$look$n$dusty$tag") { make(look, n, dusty, tag) }

    private fun make(look: Look, n: Int, dusty: Boolean, tag: String): TileArt {
        val a: TileArt = when (look) {
            Look.PHOTO -> { val h = n + n / 7; val p = Px(n, h); p.rect(0, 0, n, h, INK); p.rect(1, 1, n - 2, h - 2, 0xFFFFFBF0); p.rect(1, h - 3, n - 2, 2, 0xFFE3D2C0); p.rect(3, 3, n - 6, h - 4 - n / 5, INK); p.rect(4, 4, n - 8, h - 6 - n / 5, 0xFF8FB3C9); sceneIn(p, 4, 4, n - 8, h - 6 - n / 5); TileArt(p, 4, 4, n - 8, h - 6 - n / 5) }
            Look.SCREENSHOT -> { val w = n * 3 / 4; val h = n + n / 6; val p = Px(w, h); p.rect(0, 0, w, h - 3, INK); for (x in 0 until w) { val z = if ((x / 2) % 2 == 0) 0 else 2; p.rect(x, h - 4, 1, 2 + z, INK) }
                p.rect(1, 1, w - 2, h - 5, 0xFFF4F7FF); p.rect(3, 3, w - 6, h - 9, 0xFFC9D6F2); for (i in 0..3) p.rect(4, 6 + i * 4, (w - 8) * (3 - i % 2) / 3, 2, 0xFF8AA2D8); TileArt(p, 2, 2, w - 4, h - 7) }
            Look.VIDEO -> { val h = n * 4 / 5; val p = Px(n, h); film(p, 0, 0, n, h); TileArt(p, 5, 3, n - 10, h - 6) }
            Look.BOULDER -> { val h = n * 9 / 10; val p = Px(n, h); val m = n / 2; val rock = { i: Int, col: Long -> p.poly(col, n / 5 + i, 2 + i, n * 3 / 5, i, n * 9 / 10 - i, h / 5 + i, n - 1 - i, h * 3 / 5, n * 9 / 10 - i, h - 2 - i, n / 8 + i, h - 1 - i, i, h * 2 / 3, n / 14 + i, h / 4 + i) }
                rock(0, INK); rock(1, 0xFF7E7898); p.poly(0xFFADA7C4, n / 5 + 1, 4, n * 3 / 5, 2, n * 4 / 5, h / 5, m, h / 4, n / 7, h / 3); p.poly(0xFF5F587C, n / 7, h - 3, n * 9 / 10 - 2, h - 4, n - 3, h * 3 / 5, n * 4 / 5, h * 4 / 5)
                for ((x, y) in listOf(4 to 5, 7 to 2, 2 to 5)) p.rect(n * x / 9, h * y / 9 + 1, 3, 1, 0xFF5F587C); val fw = n * 7 / 10; val fh = h * 5 / 9; val fx = (n - fw) / 2; val fy = h * 2 / 9 + 1; film(p, fx, fy, fw, fh); TileArt(p, fx + 5, fy + 3, fw - 10, fh - 6) }
            Look.BOX -> { val h = n * 9 / 10; val p = Px(n, h); val l = h / 3; p.poly(INK, 3, 0, n - 4, 0, n - 1, l, 0, l); p.poly(0xFFE2B27A, 4, 1, n - 5, 1, n - 3, l - 1, 2, l - 1); p.rect(0, l, n, h - l, INK); p.rect(1, l + 1, n - 2, h - l - 2, 0xFFC98F55); p.rect(1, h - 4, n - 2, 3, 0xFFA66F3D)
                p.rect(n / 2 - 2, 1, 5, l + 5, 0xFFF0DCB8); p.rect(n / 2 - 2, l, 5, 1, 0xFFC9B48E); val lw = n - 10; p.rect(5, l + 6, lw, h - l - 11, INK); p.rect(6, l + 7, lw - 2, h - l - 13, CREAM); word(p, tag.take(4).uppercase(), n / 2, l + 7 + (h - l - 13 - 5) / 2, PLUM); TileArt(p, 0, 0, 0, 0) }
            Look.CRATE -> { val h = n * 9 / 10; val p = Px(n, h); val l = h / 3; val ks = listOf(BLUE, SUN, GREEN, RED, LILAC, CREAM); val w = max(4, (n - 8) / 6); for (i in 0..5) { val x = 4 + i * w; val y = 1 + (i * 5 + 2) % 4; p.rect(x, y, w, l + 2, INK); p.rect(x + 1, y + 1, w - 2, l, ks[i]); p.rect(x + 1, y + 1, w - 2, 1, 0xFFFFFFFF) }
                val b = (h - l) / 3; for (i in 0..2) { val y = l + i * b; val e = if (i == 2) h - y else b + 1; p.rect(0, y, n, e, INK); p.rect(1, y + 1, n - 2, e - 2, WOOD); p.rect(1, y + 1, n - 2, 1, WOODL); p.rect(1, y + e - 2, n - 2, 1, WOODD) }; for (x in listOf(3, n - 5)) for (i in 0..2) p.rect(x, l + i * b + b / 2, 2, 2, INK)
                if (tag.isNotEmpty()) { val y = l + (h - l) / 2 - 5; p.rect(7, y, n - 14, 11, INK); p.rect(8, y + 1, n - 16, 9, CREAM); word(p, tag.take((n - 18) / 4), n / 2, y + 3, PLUM) }; TileArt(p, 0, 0, 0, 0) }
            Look.AUDIO -> { val h = n * 7 / 10; val p = Px(n, h); p.rrect(0, 0, n, h, 2, INK); p.rrect(1, 1, n - 2, h - 2, 2, 0xFFE67F92); p.rect(1, h - 4, n - 2, 2, 0xFFB9566F); p.rect(4, 3, n - 8, h - 10, CREAM); p.rect(4, 5, n - 8, 2, RED); val cy = h / 2; for (x in listOf(n / 3, n - 1 - n / 3)) { p.ell(x, cy, 4, 4, INK); p.ell(x, cy, 2, 2, 0xFFFFFFFF); p.rect(x, cy, 1, 1, INK) }; TileArt(p, 0, 0, 0, 0) }
        }
        if (dusty && a.ww == 0) dust(a.px)
        return a
    }
    private fun film(p: Px, x: Int, y: Int, w: Int, h: Int) { p.rect(x, y, w, h, INK); p.rect(x + 4, y + 2, w - 8, h - 4, 0xFF5B4FAE); for (i in 2 until h - 3 step 4) { p.rect(x + 1, y + i, 2, 2, CREAM); p.rect(x + w - 3, y + i, 2, 2, CREAM) } }
    private fun sceneIn(p: Px, x: Int, y: Int, w: Int, h: Int) { p.rect(x, y + h * 2 / 3, w, h - h * 2 / 3, GREEN); p.ell(x + w * 3 / 4, y + h / 4, w / 9, w / 9, SUN) }
    /** Dust and a cobweb, drawn over the picture so an old photo looks properly forgotten. */
    fun dust(p: Px) { val r = java.util.Random(p.w * 31L + p.h); repeat(p.w * p.h / 42) { val x = r.nextInt(p.w); val y = r.nextInt(p.h); if (p.bmp.getPixel(x, y) != 0) p.rect(x, y, 1 + r.nextInt(2), 1, if (r.nextBoolean()) 0xB8E6DCC8 else 0x9AC2B5A6) }
        for (i in 0 until min(9, p.w / 3)) { p.rect(i, 8 - i, 1, 1, 0xCCF4EEE0); if (i < 6) p.rect(i, 5 - i, 1, 1, 0xCCF4EEE0); if (i < 7) p.rect(i, i, 1, 1, 0xCCF4EEE0) } }
    private val dusts = HashMap<Long, Px>()
    fun dustOver(a: TileArt): Px = dusts.getOrPut(a.px.w * 1000L + a.px.h) { val s = a.px.silhouette(0x01000000); val o = Px(a.px.w, a.px.h); o.draw(s, 0, 0); dust(o); o }

    // A 3x5 alphabet for labels on boxes.
    private val TINY = "A:25755 B:65656 C:34443 D:65556 E:74647 F:74644 G:34553 H:55755 I:72227 J:11152 K:55655 L:44447 M:57755 N:65555 O:25552 P:65644 Q:25563 R:65655 S:34216 T:72222 U:55557 V:55552 W:55775 X:55255 Y:55222 Z:71247 0:25552 1:26227 2:61247 3:61216 4:55711 5:74616 6:34752 7:71122 8:25252 9:25716".split(' ').associate { it[0] to it.substring(2) }
    fun word(p: Px, s: String, cx: Int, y: Int, col: Long) { val t = s.filter { it in TINY }; var x = cx - (t.length * 4 - 1) / 2; for (ch in t) { TINY.getValue(ch).forEachIndexed { j, d -> for (i in 0..2) if ((d - '0') shr (2 - i) and 1 == 1) p.rect(x + i, y + j, 1, 1, col) }; x += 4 } }

    // ---- the three piles ----
    val crate by lazy { Px(48, 36).apply { rect(2, 6, 44, 6, INK); rect(3, 7, 42, 4, 0xFF5D3730); for (i in 0..2) { rect(0, 10 + i * 8, 48, 9, INK); rect(1, 11 + i * 8, 46, 7, WOOD); rect(1, 11 + i * 8, 46, 1, WOODL); rect(1, 17 + i * 8, 46, 1, WOODD) }; for (x in listOf(3, 42)) for (y in listOf(13, 21, 29)) rect(x, y, 2, 2, INK); rrect(16, 13, 16, 16, 3, INK); rrect(17, 14, 14, 14, 3, CREAM); bits(Icons.rows("heart"), 18, 15, RED) } }
    val crateFull by lazy { Px(48, 36).apply { for ((i, k) in listOf(BLUE, SUN, GREEN, RED, LILAC).withIndex()) { rect(6 + i * 7, 1 + i % 2 * 2, 8, 12, INK); rect(7 + i * 7, 2 + i % 2 * 2, 6, 10, k) }; draw(crate, 0, 0); clear(0, 0, 48, 0) } }
    val bin by lazy { Px(48, 36).apply { poly(INK, 5, 6, 42, 6, 39, 35, 8, 35); poly(0xFF7F9CC0, 6, 7, 41, 7, 38, 34, 9, 34); rect(6, 7, 36, 2, 0xFF3A2850); for (x in listOf(13, 20, 27, 34)) rect(x, 11, 2, 20, 0xFF5B78A0); rect(9, 11, 2, 18, 0xFFB7CCE4); rect(9, 32, 30, 2, 0xFF5B78A0); rrect(17, 13, 14, 14, 3, INK); rrect(18, 14, 12, 12, 3, CREAM); bits(Icons.rows("bin"), 18, 15, INK) } }
    val lid by lazy { Px(48, 9).apply { rrect(19, 0, 10, 5, 2, INK); rect(21, 2, 6, 2, 0xFFB7CCE4); rrect(2, 3, 44, 6, 2, INK); rect(3, 4, 42, 4, 0xFF7F9CC0); rect(4, 4, 40, 1, 0xFFB7CCE4) } }
    val tray by lazy { Px(48, 36).apply { poly(INK, 6, 10, 41, 10, 47, 24, 0, 24); poly(0xFF6D45A8, 7, 11, 40, 11, 45, 23, 2, 23); rect(8, 13, 32, 8, 0xFFE8DDF6); rect(11, 11, 28, 8, 0xFFFFFFFF); rect(14, 14, 18, 1, 0xFFC9B6E6); rect(14, 16, 12, 1, 0xFFC9B6E6); rect(0, 22, 48, 13, INK); rect(1, 23, 46, 11, 0xFF9A72CF); rect(1, 23, 46, 2, 0xFFCDB3EE); rect(1, 32, 46, 2, 0xFF6D45A8); ell(24, 25, 9, 9, INK); ell(24, 25, 8, 8, CREAM); rect(24, 20, 1, 6, INK); rect(24, 25, 5, 1, INK) } }

    // ---- the room ----
    /** The junk room, [step] 0 (gloomy) to 10 (put right). [wall] is where the wall meets the floor. Rug drawn separately so tiles can sit on it. */
    fun room(w: Int, h: Int, top: Int, wall: Int, rugEnd: Int, step: Int): Px = Px(w, h).apply {
        val cx = w / 2; fun on(n: Int) = step >= n
        rect(0, 0, w, wall, 0xFF83BAB6); var j = 0; for (y in 4 until wall - 14 step 16) { for (x in (cx % 24) - 24 + (j % 2) * 12 until w step 24) { rect(x, y + 1, 3, 1, 0xFF9ACCC6); rect(x + 1, y, 1, 3, 0xFF9ACCC6) }; j++ }
        rect(0, wall - 12, w, 12, 0xFFF0DCB8); rect(0, wall - 13, w, 1, INK); rect(0, wall - 12, w, 2, CREAM); rect(0, wall - 3, w, 2, 0xFFD9BD93); rect(0, wall - 1, w, 1, INK)
        j = 0; for (y in wall until h step 13) { rect(0, y, w, 13, if (j % 2 == 1) 0xFFDCAB78 else 0xFFD5A16C); rect(0, y + 12, w, 1, 0xFFB57F52); for (x in (cx + j * 37) % 74 - 74 until w step 74) { rect(x, y, 1, 12, 0xFFB57F52); rect(x + 20, y + 5, 9, 1, 0xFFC8935F) }; j++ }
        rect(0, wall, w, 3, 0xFFA87448)
        // window
        val wh = min(56, wall - top - 20); if (wh > 18) { val wy = wall - 16 - wh; val wx = cx - 22; rect(wx - 2, wy - 2, 48, wh + 4, INK); rect(wx - 1, wy - 1, 46, wh + 2, CREAM); rect(wx + 2, wy + 2, 40, wh - 4, INK); rect(wx + 3, wy + 3, 38, wh - 6, if (on(2)) 0xFF9FE0F5 else 0xFF7F9CC0)
            if (on(2)) { rrect(wx + 7, wy + wh / 2, 14, 5, 2, 0xFFFFFFFF); rrect(wx + 10, wy + wh / 2 - 3, 8, 5, 2, 0xFFFFFFFF); ell(wx + 33, wy + 10, 4, 4, 0xFFFFE68A) }
            rect(wx + 21, wy + 2, 2, wh - 4, CREAM); rect(wx + 2, wy + wh / 2, 40, 2, CREAM); val cw = if (on(2)) 8 else 18; for (s in 0..1) { val x = if (s == 1) wx + 46 - cw else wx - 2; rect(x, wy - 3, cw, wh + 6, INK); rect(x + 1, wy - 2, cw - 2, wh + 4, 0xFFE67F92); for (i in 2 until cw - 2 step 4) rect(x + i, wy - 2, 1, wh + 4, 0xFFB9566F) }
            rect(wx - 6, wy - 5, 56, 3, INK); rect(wx - 5, wy - 5, 54, 2, WOODD) }
        // shelves, left and right: they fill up as the floor empties
        val sh = min(64, wall - top - 8); for (side in 0..1) { val sw = min(62, cx - 30); val x = if (side == 0) 3 else w - 3 - sw; val y = wall - 6 - sh; val rows = max(1, sh / 21); val rh = sh / rows
            rect(x, y, sw, sh + 6, INK); rect(x + 1, y + 1, sw - 2, sh + 4, WOOD); rect(x + 1, y + 1, sw - 2, 2, WOODL)
            for (r in 0 until rows) { val ry = y + 4 + r * rh; rect(x + 3, ry, sw - 6, rh - 3, INK); rect(x + 4, ry + 1, sw - 8, rh - 4, 0xFF7A4B3A); rect(x + 4, ry + 1, sw - 8, 2, 0xFF5D3730); val floor = ry + rh - 3; val n = 1 + side * 1 + r * 3
                if (on(n)) { val ks = listOf(RED, SUN, BLUE, GREEN, LILAC, 0xFFE67F92); for (i in 0 until (sw - 30) / 5) { val bh = min(rh - 7, 9 + (i * 7 + r * 5 + side) % 5); rect(x + 5 + i * 5, floor - bh, 5, bh, INK); rect(x + 5 + i * 5, floor - bh + 1, 4, bh - 1, ks[(i + r * 2 + side) % 6]) } }
                if (on(n + 1)) { val bx = x + sw - 22; when ((r + side * 2) % 4) { 0 -> { rect(bx, floor - 11, 15, 11, INK); rect(bx + 1, floor - 10, 13, 9, 0xFFE2B27A); rect(bx + 6, floor - 10, 3, 9, CREAM) }; 1 -> { ell(bx + 7, floor - 6, 6, 6, INK); ell(bx + 7, floor - 6, 5, 5, BLUE); ell(bx + 6, floor - 7, 2, 3, GREEN) }; 2 -> { rect(bx + 2, floor - 6, 10, 6, INK); rect(bx + 3, floor - 5, 8, 4, 0xFFD98A5C); ell(bx + 7, floor - 9, 4, 4, INK); ell(bx + 7, floor - 9, 3, 3, GREEN) }; else -> { rect(bx, floor - 12, 14, 12, INK); rect(bx + 1, floor - 11, 12, 10, CREAM); bits(Icons.rows("heart"), bx + 1, floor - 11, RED) } } } } }
        rug(cx, wall + 7, min(w - 6, 236), rugEnd - wall - 9)
        if (on(2)) poly(0x1FFFF0AA, cx - 18, wall + 5, cx + 18, wall + 5, cx + 58, rugEnd - 12, cx - 6, rugEnd - 12)
        if (step < 10) rect(0, 0, w, h, (0x4D * (10 - step) / 10).toLong() shl 24 or 0x3E2C5C)
    }
    private fun Px.rug(cx: Int, y: Int, w: Int, h: Int) { val x = cx - w / 2; fun ring(i: Int, k: Long) = rrect(x + i, y + i, w - 2 * i, h - 2 * i, max(2, 20 - i), k)
        for (i in 6 until w - 6 step 4) { rect(x + i, y - 2, 2, 3, CREAM); rect(x + i, y + h - 1, 2, 3, CREAM) }
        ring(0, INK); ring(1, CREAM); ring(4, 0xFF6D45A8); ring(6, 0xFF9A72CF); ring(10, 0xFFFFE08A); ring(11, 0xFF9A72CF); val my = y + h / 2; val r = min(w, h) / 2 - 18
        if (r > 10) { ell(cx, my, r + 6, r + 6, 0xFFB592E0); star(cx, my, r, 0xFFFFE08A) }
        for ((a, b) in listOf(-1 to -1, 1 to 1, 1 to -1, -1 to 1)) { val X = cx + a * (w / 2 - 25); val Y = my + b * (h / 2 - 25); if (a == b) { ell(X, Y, 7, 7, 0xFFFFE08A); ell(X + 3, Y - 2, 6, 6, 0xFF9A72CF) } else star(X, Y, 8, CREAM) } }
    fun Px.star(X: Int, Y: Int, r: Int, k: Long) { val p = (0 until 10).map { val a = -PI / 2 + it * PI / 5; val q = if (it % 2 == 1) r * .5 else r.toDouble(); X + cos(a) * q to Y + sin(a) * q }
        for (yy in Y - r..Y + r) for (xx in X - r..X + r) { var ins = false; var j = 9; for (i in 0 until 10) { val (xi, yi) = p[i]; val (xj, yj) = p[j]; if ((yi > yy) != (yj > yy) && xx < (xj - xi) * (yy - yi) / (yj - yi) + xi) ins = !ins; j = i }; if (ins) rect(xx, yy, 1, 1, k) } }

    // ---- title and ring ----
    private val FILE = mapOf('F' to "vgguggg", 'I' to "e44444e", 'L' to "ggggggv", 'E' to "vgguggv", 'B' to "uhhuhhu", 'Y' to "hhha444")
    private fun Px.big(s: String, x0: Int, y: Int, sc: Int, ks: List<Triple<Long, Long, Long>>) { var x = x0; s.forEachIndexed { n, ch -> val (m, l, d) = ks[n % ks.size]; val rows = FILE.getValue(ch).map { it.digitToInt(32) }; for (pass in 0..3) rows.forEachIndexed { r, b -> for (i in 0..4) if (b shr (4 - i) and 1 == 1) { val px = x + i * sc; val py = y + r * sc; when (pass) { 0 -> rect(px - 2, py - 2, sc + 4, sc + 6, INK); 1 -> rect(px, py + 2, sc, sc, d); 2 -> rect(px, py, sc, sc, m); 3 -> if (r == 0 || rows[r - 1] shr (4 - i) and 1 == 0) rect(px, py, sc, max(1, sc / 3), l) } } }; x += 6 * sc } }
    val logo by lazy { val r = Triple(RED, 0xFFFF8F78, 0xFFA02A42); val y = Triple(SUN, 0xFFFFEC9A, SUND); val b = Triple(BLUE, 0xFF86BDFF, 0xFF274F9E); val g = Triple(GREEN, LEAF, 0xFF22704F)
        Px(124, 92).apply { big("FILE", 4, 4, 5, listOf(r, y, b, g)); big("FILE", 4, 52, 5, listOf(b, g, r, y)); rrect(47, 39, 30, 15, 3, INK); rrect(48, 40, 28, 13, 3, CREAM); word(this, "BY", 62, 44, INK) } }
    /** 40 chunky blocks round a circle. */
    fun ring(pct: Int): Px = Px(72, 72).apply { ell(36, 36, 35, 35, INK); ell(36, 36, 34, 34, 0xFF7D5CAB); val lit = (pct * 40 / 100.0).roundToInt()
        for (yy in 0 until 72) for (xx in 0 until 72) { val dx = xx - 35.5; val dy = yy - 35.5; val d = sqrt(dx * dx + dy * dy); if (d in 23.0..33.5) { var a = atan2(dx, -dy) / (2 * PI) * 40; if (a < 0) a += 40.0; val k = a.toInt(); val edge = a - k; if (edge > .14) rect(xx, yy, 1, 1, if (k < lit) (if (pct >= 90) RED else if (pct >= 75) SUN else LEAF) else 0xFF59407F) } }
        ell(36, 36, 23, 23, INK); ell(36, 36, 22, 22, PAPER) }
}
