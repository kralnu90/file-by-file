package com.kralnugames.filebyfile

import com.kralnugames.filebyfile.core.*
import com.kralnugames.filebyfile.ui.*

fun FileItem.look(): Look = when {
    isScreenshot -> Look.SCREENSHOT
    isBoulder -> Look.BOULDER
    type == FileType.IMAGE -> Look.PHOTO
    type == FileType.VIDEO -> Look.VIDEO
    type == FileType.AUDIO -> Look.AUDIO
    else -> Look.BOX
}
fun FileItem.ext() = name.substringAfterLast('.', "").ifEmpty { "FILE" }

/** A floor as a handful of numbers: which place, what sort of tile, how big. No names and no pictures, so it's safe to keep. */
object FloorPicture {
    /** A crate is one big decision however little its files weigh, so it's never a small tile. */
    const val CRATE_DP = 84
    data class Bit(val slot: Int, val look: Look, val dp: Int)
    fun of(s: Session, lib: Library) = s.onFloor(lib).joinToString(";") { t -> if (t.isCrate) return@joinToString "${t.slot},${Look.CRATE.code},${Floor.tileDp(t.ids.sumOf { lib.byId[it]?.size ?: 0L }).coerceAtLeast(CRATE_DP)}"; val f = t.ids.mapNotNull { lib.byId[it] }; val b = f.maxByOrNull { it.size }; "${t.slot},${(b?.look() ?: Look.BOX).code},${Floor.tileDp(b?.size ?: 0)}" }
    fun parse(s: String) = s.split(';').mapNotNull { p -> val a = p.split(','); if (a.size != 3) null else Bit(a[0].toIntOrNull() ?: return@mapNotNull null, Look.entries.firstOrNull { it.code == a[1].firstOrNull() } ?: Look.BOX, a[2].toIntOrNull() ?: 48) }
    /** The room with these tiles in it, for the before and after picture. */
    fun draw(bits: List<Bit>, step: Int): Px { val w = 206; val h = 250; val r = Art.room(w, h, 4, 74, h - 4, step); val o = Px(w, h); o.draw(r, 0, 0)
        bits.sortedByDescending { it.dp }.forEach { b -> val a = Art.tile(b.look, b.dp / 2, true, ""); val (x, y, _) = Floor.place(b.slot); val X = (12 + x * (w - 24)).toInt() - a.px.w / 2; val Y = (84 + y * (h - 96)).toInt() - a.px.h / 2; o.draw(a.px.silhouette(0x552B1D3A), X + 1, Y + 2); o.draw(a.px, X, Y) }
        return o }
}
