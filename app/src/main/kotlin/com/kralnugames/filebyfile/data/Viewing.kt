package com.kralnugames.filebyfile.data

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.kralnugames.filebyfile.core.*
import kotlinx.coroutines.*
import kotlin.math.*

enum class Show { PICTURE, PLAY, PDF, TEXT, NOTHING }

/** Opens files for the full-screen preview, always away from the screen's own thread. Only ever reads. */
class Viewing(private val ctx: Context) {
    @OptIn(ExperimentalCoroutinesApi::class) private val lane = Dispatchers.IO.limitedParallelism(2)
    /** 10 million pixels is several times what a phone's screen can show, so there's plenty to zoom into, in about 40 MB. */
    private val most = if (ctx.getSystemService(ActivityManager::class.java).isLowRamDevice) 4_000_000 else 10_000_000

    /** Null if it can't be read as a picture. Turned the right way up, and never bigger than the phone can comfortably hold. */
    suspend fun photo(f: FileItem): Bitmap? = made?.invoke(f) ?: withContext(lane) { decode(f, most) ?: decode(f, most / 6) }
    private fun CoroutineScope.decode(f: FileItem, room: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, Uri.parse(f.id))) { d, info, _ ->
            ensureActive() // swiped past already
            val (w, h) = fit(info.size.width, info.size.height, room); if (w != info.size.width) d.setTargetSize(w, h)
            d.setOnPartialImageListener { true } // half a damaged photo is better than none
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }

    /** The beginning of a text file, or null if it isn't really text. The second value says whether there's more. */
    suspend fun text(f: FileItem): Pair<String, Boolean>? = withContext(lane) {
        try { ctx.contentResolver.openInputStream(Uri.parse(f.id))?.use { s -> val b = s.readNBytes2(TEXT); if (b.any { it == 0.toByte() }) null else String(b, Charsets.UTF_8) to (f.size > b.size) } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    }
    private fun java.io.InputStream.readNBytes2(n: Int): ByteArray { val o = java.io.ByteArrayOutputStream(); val b = ByteArray(8192); while (o.size() < n) { val r = read(b, 0, min(b.size, n - o.size())); if (r < 0) break; o.write(b, 0, r) }; return o.toByteArray() }

    /** Null if it's damaged, or locked with a password. */
    @OptIn(ExperimentalCoroutinesApi::class) suspend fun pdf(f: FileItem): Pdf? { val one = Dispatchers.IO.limitedParallelism(1); return withContext(one) {
        try { ctx.contentResolver.openFileDescriptor(Uri.parse(f.id), "r")?.let { fd -> try { Pdf(PdfRenderer(fd), one, min(most, 8_000_000)) } catch (e: Exception) { fd.close(); null } } } catch (e: Exception) { null } } }

    /** An open PDF. Android's reader does one page at a time, so everything goes through one lane. */
    class Pdf(private val r: PdfRenderer, private val one: CoroutineDispatcher, private val room: Int) {
        val pages = r.pageCount; private var shut = false
        suspend fun page(n: Int, wide: Int): Bitmap? = withContext(one) { if (shut) null else try { r.openPage(n).use { p ->
            val k = min(wide / p.width.toFloat(), sqrt(room.toFloat() / (p.width.toFloat() * p.height)))
            Bitmap.createBitmap(max(1, (p.width * k).toInt()), max(1, (p.height * k).toInt()), Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); it.prepareToDraw() } } } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null } }
        /** Waits its turn behind any page being drawn, because closing in the middle of one would crash. */
        @OptIn(DelicateCoroutinesApi::class) fun close() { GlobalScope.launch(one) { if (!shut) { shut = true; try { r.close() } catch (e: Exception) { } } } }
    }

    companion object {
        private const val TEXT = 100_000; private const val SIDE = 8000
        /** Tests hand over a ready-made picture here. */
        internal var made: ((FileItem) -> Bitmap?)? = null
        /** The size to open a picture at: its own, or as near as [room] pixels allows with the same shape. */
        fun fit(w: Int, h: Int, room: Int): Pair<Int, Int> { val k = minOf(1.0, sqrt(room.toDouble() / (w.toDouble() * h)), SIDE.toDouble() / max(w, h)); return if (k >= 1.0) w to h else max(1, (w * k).toInt()) to max(1, (h * k).toInt()) }
        private val WORDS = setOf("txt", "md", "csv", "tsv", "log", "json", "xml", "html", "htm", "ini", "yaml", "yml", "srt", "vcf", "ics")
        fun how(f: FileItem): Show { val e = f.name.substringAfterLast('.', "").lowercase(); return when {
            f.size == 0L -> Show.NOTHING; f.type == FileType.IMAGE -> Show.PICTURE; f.type == FileType.VIDEO || f.type == FileType.AUDIO -> Show.PLAY
            f.mime == "application/pdf" || e == "pdf" -> Show.PDF; f.mime.startsWith("text/") || f.mime == "application/json" || e in WORDS -> Show.TEXT; else -> Show.NOTHING } }
    }
}
