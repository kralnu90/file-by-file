package com.kralnugames.filebyfile.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.BatteryManager
import android.os.PowerManager
import com.kralnugames.filebyfile.core.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.FileInputStream
import java.security.MessageDigest

/** Reads file contents to find duplicates, lookalikes and blur. Slow work, so it's cached, one file at a time, and stops when the phone is struggling. */
class Analyser(private val ctx: Context, private val db: Db) {
    private val cr = ctx.contentResolver
    /** Keyed by stamp, so a changed file is read again and an unchanged one never is. */
    private val cache = java.util.concurrent.ConcurrentHashMap(db.analysis())
    fun forget() = cache.clear()
    fun known(files: List<FileItem>): Map<String, Analysis> = HashMap<String, Analysis>().apply { files.forEach { f -> cache[f.stamp]?.let { put(f.id, it.a) } } }

    /** A reason to rest, or null. */
    fun tired(): String? {
        val p = ctx.getSystemService(PowerManager::class.java); if (p.isPowerSaveMode) return "Resting while battery saver is on"
        if (p.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) return "Resting while the phone cools down"
        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val pct = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return if (pct < 20 && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0) "Resting until the battery is above 20%" else null
    }

    fun toHash(files: List<FileItem>) = Duplicates.hashCandidates(files).filter { cache[it.stamp]?.a?.sha256 == null }
    /** Asked each time the app is opened, so a phone where nothing has changed isn't listed all over again. */
    fun unfinished(files: List<FileItem>) = toLook(files).isNotEmpty() || Duplicates.stillToRead(files, { cache[it.stamp]?.quick }, { cache[it.stamp]?.a?.sha256 })
    /** Reads the ends of each candidate first; only files whose ends match too are read all the way through. */
    suspend fun hash(files: List<FileItem>, step: suspend (Int, Int) -> Unit) {
        val todo = toHash(files); val pool = Duplicates.hashCandidates(files); var n = 0
        for (f in todo) { step(n++, todo.size * 2); if (cache[f.stamp]?.quick == null) put(f) { it.copy(quick = quick(f) ?: "unreadable") } }
        val twins = pool.groupBy { "${it.size}|${cache[it.stamp]?.quick}" }.values.filter { it.size > 1 }.flatten().mapTo(HashSet()) { it.id }
        for (f in todo) { step(n++, todo.size * 2); if (f.id in twins && cache[f.stamp]?.quick != "unreadable") full(f)?.let { sha -> put(f) { it.copy(a = it.a.copy(sha256 = sha)) } } }
    }
    fun toLook(files: List<FileItem>) = files.filter { it.type == FileType.IMAGE && !it.isScreenshot && it.size > 0 && cache[it.stamp]?.looked != true }
    suspend fun look(files: List<FileItem>, step: suspend (Int, Int) -> Unit) {
        val todo = toLook(files); todo.forEachIndexed { i, f -> step(i, todo.size); val r = picture(f); put(f) { it.copy(a = it.a.copy(look = r?.first, sharpness = r?.second), looked = true) } }
    }
    private fun put(f: FileItem, change: (CachedAnalysis) -> CachedAnalysis) { val c = change(cache[f.stamp] ?: CachedAnalysis(null, Analysis(), false)); cache[f.stamp] = c; db.saveAnalysis(f.stamp, c) }

    private fun quick(f: FileItem): String? = try {
        cr.openFileDescriptor(Uri.parse(f.id), "r")?.use { fd -> FileInputStream(fd.fileDescriptor).use { s ->
            val md = MessageDigest.getInstance("SHA-256"); val ch = s.channel; val buf = java.nio.ByteBuffer.allocate(END)
            for (at in listOf(0L, maxOf(0L, f.size - END))) { buf.clear(); var p = at; while (buf.hasRemaining()) { val r = ch.read(buf, p); if (r <= 0) break; p += r }; buf.flip(); md.update(buf) }
            hex(md.digest())
        } }
    } catch (e: Exception) { null }
    private suspend fun full(f: FileItem): String? {
        try {
            cr.openInputStream(Uri.parse(f.id))?.use { s ->
                val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(1 shl 18); var total = 0L
                while (true) { currentCoroutineContext().ensureActive(); val r = s.read(buf); if (r < 0) break; md.update(buf, 0, r); total += r }
                return if (total == f.size) hex(md.digest()) else null // it changed while being read, or the size on record is wrong: don't trust it
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: java.io.IOException) { } catch (e: RuntimeException) { }
        return null
    }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun picture(f: FileItem): Pair<LookHash, Double>? = try {
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, Uri.parse(f.id))) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.isMutableRequired = false
            val m = maxOf(info.size.width, info.size.height); d.setTargetSampleSize(maxOf(1, m / LOOK_PX))
        }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
        val px = IntArray(bmp.width * bmp.height); bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        (LookHash.of(px, bmp.width, bmp.height) to Sharpness.of(px, bmp.width, bmp.height)).also { bmp.recycle() }
    } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }

    companion object { private const val END = 65_536; private const val LOOK_PX = 512 }
}
