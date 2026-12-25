package com.kralnugames.filebyfile

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import kotlin.math.*

enum class Fx { TAP, LIFT, KEEP, THUNK, LATER, FAN, UNDO, WAVE, DONE }

/** Every sound is made by this code when the app starts, so there are no audio files and nothing to license. */
class Sound(ctx: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = java.util.concurrent.ConcurrentHashMap<Fx, Int>()
    /** 0 is off, 3 is loud. */
    @Volatile var volume = 2
    init {
        Thread({ try {
            val dir = File(ctx.cacheDir, "fx-1").apply { mkdirs() }
            for (fx in Fx.entries) { val f = File(dir, "$fx.wav"); if (!f.exists()) f.writeBytes(wav(synth(fx))); ids[fx] = pool.load(f.path, 1) }
        } catch (e: java.io.IOException) { /* no room for a few KB of sound: the app is fully usable muted */ } }, "sounds").start()
    }
    fun play(fx: Fx, rate: Float = 1f) { val v = LOUD[volume.coerceIn(0, 3)]; if (v > 0) ids[fx]?.let { pool.play(it, v, v, 1, 0, rate) } }

    companion object {
        private val LOUD = floatArrayOf(0f, .3f, .7f, 1f)
        private const val HZ = 22050
        private class Mix(secs: Double) {
            val s = DoubleArray((secs * HZ).toInt()); private val rnd = java.util.Random(5)
            fun tone(f: Double, at: Double, dur: Double, vol: Double, to: Double = f, soft: Boolean = false) { var ph = 0.0; val n = (dur * HZ).toInt(); val o = (at * HZ).toInt()
                for (i in 0 until n) { val t = i.toDouble() / n; ph += 2 * PI * f * (to / f).pow(t) / HZ; val w = if (soft) sin(ph) else 2 / PI * asin(sin(ph)); if (o + i < s.size) s[o + i] += w * vol * min(1.0, i / 90.0) * exp(-5 * t) } }
            fun noise(at: Double, dur: Double, vol: Double, smooth: Double) { var y = 0.0; val n = (dur * HZ).toInt(); val o = (at * HZ).toInt()
                for (i in 0 until n) { y += smooth * (rnd.nextGaussian() - y); if (o + i < s.size) s[o + i] += y * vol * exp(-6.0 * i / n) } }
        }
        fun synth(fx: Fx): DoubleArray = when (fx) {
            Fx.TAP -> Mix(.08).apply { noise(.0, .02, .2, .6); tone(520.0, .0, .05, .2) }
            Fx.LIFT -> Mix(.1).apply { noise(.0, .03, .25, .7); tone(420.0, .0, .07, .25, 560.0) }
            Fx.KEEP -> Mix(.4).apply { noise(.0, .03, .3, .5); tone(210.0, .0, .09, .4, 120.0); tone(659.0, .04, .3, .22, soft = true); tone(988.0, .1, .28, .16, soft = true) }
            Fx.THUNK -> Mix(.4).apply { noise(.0, .06, .7, .25); tone(150.0, .0, .2, .7, 62.0); noise(.1, .03, .3, .7); tone(880.0, .1, .1, .06, 820.0) }
            Fx.LATER -> Mix(.3).apply { noise(.0, .14, .22, .35); tone(392.0, .1, .12, .2, soft = true); tone(392.0, .18, .1, .12, soft = true) }
            Fx.FAN -> Mix(.3).apply { for (i in 0..4) { noise(i * .04, .025, .3, .8); tone(400.0 + i * 70, i * .04, .04, .12) } }
            Fx.UNDO -> Mix(.2).apply { tone(330.0, .0, .08, .25, 440.0); tone(440.0, .07, .1, .22, 520.0) }
            Fx.WAVE -> Mix(.8).apply { listOf(392.0, 523.0, 659.0, 784.0).forEachIndexed { i, f -> tone(f, i * .09, .4, .25) } }
            Fx.DONE -> Mix(1.4).apply { listOf(523.0, 659.0, 784.0, 1047.0, 784.0, 1047.0, 1319.0).forEachIndexed { i, f -> tone(f, i * .12, .5, .2, soft = true); tone(f / 2, i * .12, .35, .12) } }
        }.s
        fun wav(s: DoubleArray): ByteArray { val b = java.nio.ByteBuffer.allocate(44 + s.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(HZ).putInt(HZ * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(s.size * 2)
            s.forEach { b.putShort((it.coerceIn(-1.0, 1.0) * 32000).toInt().toShort()) }; return b.array() }
    }
}
