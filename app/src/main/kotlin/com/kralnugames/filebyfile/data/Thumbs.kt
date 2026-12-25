package com.kralnugames.filebyfile.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.kralnugames.filebyfile.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small pictures, held only in memory and only while there's room. Four are made at a time; ones scrolled away before their turn are skipped. */
class Thumbs(private val ctx: Context) {
    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 6144).toInt()) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024 + 1 }
    private val none = java.util.Collections.synchronizedSet(HashSet<String>())
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class) private val lane = Dispatchers.IO.limitedParallelism(4)
    fun cached(f: FileItem, px: Int = 256): ImageBitmap? = cache.get("${f.stamp}@$px")
    fun has(f: FileItem) = (f.type == FileType.IMAGE || f.type == FileType.VIDEO) && f.stamp !in none
    fun clear() { cache.evictAll(); none.clear() }

    suspend fun get(f: FileItem, px: Int = 256): ImageBitmap? {
        if (!has(f)) return null
        cached(f, px)?.let { return it }
        return withContext(lane) {
            try {
                val u = Uri.parse(f.id)
                val b: Bitmap? = if (f.source != Source.DOC) ctx.contentResolver.loadThumbnail(u, Size(px, px), null) else DocumentsContract.getDocumentThumbnail(ctx.contentResolver, u, Point(px, px), null)
                b?.apply { prepareToDraw() }?.asImageBitmap()?.also { cache.put("${f.stamp}@$px", it) } ?: run { none += f.stamp; null }
            } catch (e: Exception) { none += f.stamp; null }
        }
    }
}
