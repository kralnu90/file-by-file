package com.kralnugames.filebyfile.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.*
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.*
import com.kralnugames.filebyfile.core.*
import kotlinx.coroutines.*

/** One video or recording, using Android's own player. It opens paused, on the first frame, and never makes a sound until play is pressed. */
private class Clip(private val ctx: Context, private val f: FileItem) {
    var ready by mutableStateOf(false); var broken by mutableStateOf(false); var playing by mutableStateOf(false); var frame by mutableStateOf(false)
    var at by mutableIntStateOf(0); var length by mutableIntStateOf(0); var shape by mutableFloatStateOf(0f)
    private val p = MediaPlayer(); private var gone = false; private var surface: Surface? = null; private var seeking = false; private var next = -1
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(if (f.type == FileType.VIDEO) AudioAttributes.CONTENT_TYPE_MOVIE else AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(sound).setOnAudioFocusChangeListener { if (it < 0) pause() }.build()

    suspend fun open() {
        p.setAudioAttributes(sound)
        p.setOnPreparedListener { if (!gone) { length = p.duration.coerceAtLeast(0); ready = true; seek(0, true) } }
        p.setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) shape = w / h.toFloat() }
        p.setOnSeekCompleteListener { seeking = false; if (next >= 0) { val n = next; next = -1; seek(n, true) } }
        p.setOnCompletionListener { playing = false; at = length; audio.abandonAudioFocusRequest(focus) }
        p.setOnErrorListener { _, _, _ -> broken = true; ready = false; playing = false; audio.abandonAudioFocusRequest(focus); true }
        val ok = withContext(NonCancellable + Dispatchers.IO) { try { p.setDataSource(ctx, Uri.parse(f.id)); true } catch (e: Exception) { false } }
        if (gone) p.release() else if (!ok) broken = true else { opened = true; try { p.prepareAsync() } catch (e: IllegalStateException) { broken = true } }
    }
    private var opened = false
    fun on(t: SurfaceTexture?) { if (gone) return; val old = surface; surface = t?.let { Surface(it) }; try { p.setSurface(surface); if (ready && t != null && !playing) seek(at, true) } catch (e: IllegalStateException) { }; old?.release() }
    fun play() { if (!ready || audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return; if (at >= length - 50) seek(0, true); p.start(); playing = true }
    fun pause() { if (ready && playing) p.pause(); playing = false; if (!gone) audio.abandonAudioFocusRequest(focus) }
    /** One jump at a time: while one is under way, only the newest place asked for is remembered. */
    fun seek(ms: Int, exact: Boolean) { if (!ready) return; at = ms.coerceIn(0, length); if (seeking) { next = at; return }; seeking = true; p.seekTo(at.toLong(), if (exact) MediaPlayer.SEEK_CLOSEST else MediaPlayer.SEEK_PREVIOUS_SYNC) }
    fun follow() { if (playing && !seeking) at = p.currentPosition.coerceIn(0, length) }
    /** If the file is still being opened on another thread, [open] lets go of it as soon as that's done. */
    fun close(opening: Boolean) { pause(); gone = true; ready = false; surface?.release(); surface = null; if (opened || !opening) p.release() }
}

@Composable fun PlayerPane(f: FileItem, here: Boolean, tap: () -> Unit) {
    val m = LocalModel.current; val ctx = LocalContext.current; val movie = f.type == FileType.VIDEO
    if (!here) { Box(Modifier.fillMaxSize(), Alignment.Center) { Thumb(f, Modifier.fillMaxSize(), 640, true, 0xFF1B1226) }; return }
    val clip = remember(f.id) { Clip(ctx, f) }; var opening by remember(f.id) { mutableStateOf(true) }
    LaunchedEffect(clip) { try { clip.open() } finally { opening = false } }
    LaunchedEffect(clip.playing) { while (clip.playing) { clip.follow(); delay(100) } }
    DisposableEffect(clip) {
        val life = (ctx as? LifecycleOwner)?.lifecycle; val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) clip.pause() }; life?.addObserver(o)
        onDispose { life?.removeObserver(o); clip.close(opening) } }
    if (clip.broken) { NoPane(f, if (movie) "This video couldn't be played here. It may be damaged, or a kind this phone can't play." else "This couldn't be played here. It may be damaged."); return }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) { detectTapGestures { tap() } }, Alignment.Center) {
            if (movie) {
                val shape = if (clip.shape > 0) clip.shape else if (f.pixels > 0) f.width / f.height.toFloat() else 16 / 9f
                BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) { val tall = maxWidth / maxHeight > shape
                    AndroidView({ c -> TextureView(c).apply { surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) = clip.on(t)
                        override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { clip.on(null); return true }
                        override fun onSurfaceTextureUpdated(t: SurfaceTexture) { if (clip.ready) clip.frame = true } } } },
                        (if (tall) Modifier.fillMaxHeight() else Modifier.fillMaxWidth()).aspectRatio(shape, tall).semantics { contentDescription = "Video, ${f.name}" }) { it.keepScreenOn = clip.playing } }
                if (!clip.frame) Thumb(f, Modifier.fillMaxSize(), 640, true, 0xFF1B1226)
            } else Pic(Art.tile(Look.AUDIO, 60, false).px, "Audio, ${f.name}", 4.dp)
            if (!clip.ready) Loading()
        }
        Row(Modifier.fillMaxWidth().padding(10.dp, 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Btn("", if (clip.playing) "pause" else "play", on = clip.ready, say = if (clip.playing) "Pause" else "Play") { if (clip.playing) clip.pause() else clip.play() }
            T(clock(clip.at), 15, CREAM); SeekBar(clip.at, clip.length, Modifier.weight(1f)) { ms, end -> clip.seek(ms, end) }
            T("-" + clock(clip.length - clip.at), 15, CREAM, modifier = Modifier.semantics { contentDescription = "${clock(clip.length - clip.at)} left" })
        }
    }
}
fun clock(ms: Int): String { val s = ms.coerceAtLeast(0) / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

@Composable private fun SeekBar(at: Int, length: Int, modifier: Modifier, to: (Int, Boolean) -> Unit) {
    val go by rememberUpdatedState(to); val long by rememberUpdatedState(length)
    Canvas(modifier.height(48.dp).pointerInput(Unit) { detectTapGestures { go((long * (it.x / size.width)).toInt(), true) } }
        .pointerInput(Unit) { var x = 0f; detectHorizontalDragGestures({ x = it.x }, { go((long * (x / size.width).coerceIn(0f, 1f)).toInt(), true) }) { ch, _ -> x = ch.position.x; ch.consume(); go((long * (x / size.width).coerceIn(0f, 1f)).toInt(), false) } }
        .semantics { contentDescription = "Place in the recording"; progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..maxOf(1f, length.toFloat())); setProgress { go(it.toInt(), true); true } }) {
        val h = 12.dp.toPx(); val y = (size.height - h) / 2; val e = 2.dp.toPx(); val x = if (length > 0) size.width * at / length else 0f
        drawRect(c(CREAM), Offset(0f, y), Size(size.width, h)); drawRect(c(0xFF59407F), Offset(e, y + e), Size(size.width - 2 * e, h - 2 * e)); drawRect(c(SUN), Offset(e, y + e), Size((x - 2 * e).coerceAtLeast(0f), h - 2 * e))
        val k = 10.dp.toPx(); val cx = x.coerceIn(k, size.width - k); drawRect(c(INK), Offset(cx - k, size.height / 2 - k * 1.3f), Size(2 * k, k * 2.6f)); drawRect(c(SUN), Offset(cx - k + e, size.height / 2 - k * 1.3f + e), Size(2 * k - 2 * e, k * 2.6f - 2 * e)) }
}
