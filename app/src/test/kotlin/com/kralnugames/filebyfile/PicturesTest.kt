package com.kralnugames.filebyfile

import android.app.Application
import android.app.usage.StorageStatsManager
import android.graphics.*
import android.os.storage.StorageManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.kralnugames.filebyfile.core.*
import com.kralnugames.filebyfile.data.*
import com.kralnugames.filebyfile.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import java.util.Random

/** Draws every screen with made-up files, so its looks can be checked without a phone. Pictures land in app/build/pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class PicturesTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()

    private fun file(i: Int, type: FileType, folder: String, name: String, size: Long, days: Int, fav: Boolean = false) =
        FileItem("content://media/external_primary/${type.name.lowercase()}/media/$i", Source.MEDIA, type, name, folder, size, now - days * DAY_MS, taken = now - days * DAY_MS, mime = when (type) { FileType.IMAGE -> "image/jpeg"; FileType.VIDEO -> "video/mp4"; else -> "audio/mpeg" }, width = 4000, height = 3000, favourite = fav, key = PathKey.of("primary", folder, name))
    private fun files(): List<FileItem> { val r = Random(5); var n = 0; return buildList {
        repeat(150) { add(file(++n, FileType.IMAGE, "DCIM/Camera", "IMG_${2000 + it}.jpg", 1_500_000L + r.nextInt(5_000_000), 35 + r.nextInt(1500), it % 40 == 0)) }
        repeat(45) { add(file(++n, FileType.IMAGE, "Pictures/Screenshots", "Screenshot_${100 + it}.png", 200_000L + r.nextInt(900_000), 32 + r.nextInt(900))) }
        repeat(5) { add(file(++n, FileType.VIDEO, "DCIM/Camera", "VID_${10 + it}.mp4", 60 * MB + r.nextInt(300) * MB, 60 + r.nextInt(700))) }
        add(file(++n, FileType.VIDEO, "DCIM/Camera", "VID_long_one.mp4", 1_640 * MB, 420)); add(file(++n, FileType.VIDEO, "Movies", "Screen_recording.mp4", 720 * MB, 90))
        repeat(8) { add(file(++n, FileType.AUDIO, "Music", "Track_$it.mp3", 6 * MB, 400)) }
        repeat(12) { g -> repeat(2 + g % 2) { c -> add(file(++n, FileType.IMAGE, if (c == 0) "DCIM/Camera" else "Pictures/Copies", "IMG_d${g}${if (c == 0) "" else " ($c)"}.jpg", 3_000_000L + g * 1000, 100 + g * 30 + c)) } }
        repeat(20) { add(file(++n, FileType.IMAGE, "Download", "download_$it.jpg", 400_000L + it * 90_000, 40 + it * 30)) }
    } }
    /** A little made-up landscape, different for each file. */
    private fun scene(seed: Int): ImageBitmap { val r = Random(seed * 77L); val b = Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888); val k = Canvas(b); val p = Paint(); val h = r.nextInt(360).toFloat()
        p.shader = LinearGradient(0f, 0f, 0f, 192f, Color.HSVToColor(floatArrayOf(h, .45f, .95f)), Color.HSVToColor(floatArrayOf((h + 40) % 360, .3f, 1f)), Shader.TileMode.CLAMP); k.drawPaint(p); p.shader = null
        p.color = Color.HSVToColor(floatArrayOf((h + 180) % 360, .3f, 1f)); k.drawCircle(40f + r.nextInt(170), 50f, 18f, p)
        repeat(3) { i -> p.color = Color.HSVToColor(floatArrayOf((h + 90 + i * 20) % 360, .5f, .75f - i * .18f)); k.drawOval(-60f + r.nextInt(120), 95f + i * 28, 180f + r.nextInt(180), 330f, p) }; return b.asImageBitmap() }

    @Suppress("UNCHECKED_CAST") private fun model(permitted: Boolean = true): Model {
        Scanner.everything = { false }
        Shadows.shadowOf(app).run { if (permitted) grantPermissions("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO") }
        Shadows.shadowOf(app.getSystemService(StorageStatsManager::class.java)).setStorageDeviceFreeAndTotalBytes(StorageManager.UUID_DEFAULT, 11_400 * MB, 128 * GB)
        if (permitted) { val db = Db(app); val l = files(); db.saveFiles(l)
            l.forEach { f -> val g = Regex("IMG_d(\\d+)").find(f.name)?.groupValues?.get(1); db.saveAnalysis(f.stamp, CachedAnalysis("q", Analysis(g?.let { "sha$it" }, null, if (f.name.endsWith("7.jpg")) 20.0 else 400.0), true)) }
            db.flush(); db.close(); app.getSharedPreferences("settings", 0).edit().putLong("scanAt", now).commit() }
        val m = Model(app); val end = System.currentTimeMillis() + 20_000
        while (m.overview == null) { check(System.currentTimeMillis() < end) { "never got ready: ${m.ready}" }; Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }
        val cache = Thumbs::class.java.getDeclaredField("cache").apply { isAccessible = true }.get(m.thumbs) as android.util.LruCache<String, ImageBitmap>
        m.lib.files.forEachIndexed { i, f -> if (f.type == FileType.IMAGE || f.type == FileType.VIDEO) for (px in listOf(256, 640)) cache.put("${f.stamp}@$px", scenes[i % scenes.size]) }
        return m
    }
    private val scenes by lazy { List(40) { scene(it) } }
    private val nav = Nav()
    private fun show(m: Model) { rule.setContent { CompositionLocalProvider(LocalModel provides m, LocalNav provides nav) { Screens(nav.now) } }; rule.waitForIdle() }
    private fun shot(name: String) { rule.waitForIdle(); rule.runOnUiThread { val v = rule.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File(System.getProperty("pictures")!!).apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    private fun go(r: Route, a: String = "") { rule.runOnUiThread { nav.home(); if (r != Route.HOME) nav.go(r, a) }; rule.waitForIdle() }
    private fun tile() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.OnLongClick))

    @Test fun firstOpen() { val m = model(false); show(m); shot("00-first-open"); go(Route.SIGHT); shot("01-what-it-can-see") }
    @Test fun pages() { val m = model(); show(m); shot("02-home")
        go(Route.SPACE); shot("03-space"); go(Route.BUCKETS); shot("04-buckets"); rule.runOnUiThread { m.set(m.settings.copy(recentDays = 4000)) }; run { val end = System.currentTimeMillis() + 10_000; while (m.overview!!.buckets.any { it.files.isNotEmpty() }) { check(System.currentTimeMillis() < end); Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); Thread.sleep(5) } }; shot("18-buckets-all-new"); rule.runOnUiThread { m.set(m.settings.copy(recentDays = 30)) }; run { val end = System.currentTimeMillis() + 10_000; while (m.overview!!.buckets.all { it.files.isEmpty() }) { check(System.currentTimeMillis() < end); Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); Thread.sleep(5) } }
        go(Route.BUCKET, m.overview!!.buckets.first { it.title == "Exact duplicates" }.id.toString()); shot("05-duplicates")
        listOf(Route.SETTINGS, Route.MORE, Route.HOW, Route.CREDITS, Route.PRIVACY, Route.NEWS, Route.HISTORY).forEach { go(it); shot("2${it.ordinal}-${it.name.lowercase()}") } }
    @Test fun quick() { val m = model(); show(m); rule.runOnUiThread { m.start(Mode.QUICK); nav.go(Route.FLOOR) }; shot("06-floor")
        tile()[20].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); shot("07-picked")
        val s = m.current!!; val stack = s.tiles.first { it.isStack }; rule.onAllNodesWithContentDescription("Stack of", true)[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); shot("08-stack"); rule.onNodeWithText("Close").performClick()
        val open = s.onFloor(m.lib).filter { it != stack }; rule.runOnUiThread { open.take(30).forEachIndexed { i, t -> m.decide(s.wishes(t, Pile.entries[i % 3], m.lib), "x") } }; shot("09-half-tidy")
        go(Route.BIN); shot("10-bin-review"); go(Route.END); shot("11-before-after") }
    @Test fun allFiles() { val m = model(); show(m); go(Route.SIGHT); rule.onNodeWithText("All files").performScrollTo(); shot("21-all-files-off")
        fun f(n: Int, d: String, name: String, mb: Long) = FileItem("content://media/external_primary/file/$n", Source.FILE, FileType.DOCUMENT, name, d, mb * MB, now - 300 * DAY_MS, mime = "application/zip", key = "primary/$d/$name")
        val l = listOf(f(9001, "Download", "house-plans.zip", 420), f(9002, "Documents/Bills", "water_bill.pdf", 2), f(9003, "SomeGame/levels", "pack3.obb", 95)); val lib = Library(m.lib.files + l, decisions = (l + m.lib.files.filter { !it.favourite }.take(2)).associate { it.id to Decision(Pile.BIN, 1, it.stamp, 1) }, now = now)
        Model::class.java.getDeclaredMethod("setLib", Library::class.java).apply { isAccessible = true }.invoke(m, lib); go(Route.BIN); shot("22-bin-other-files"); rule.onNodeWithText("Move 3 other files to trash…").performClick(); shot("23-other-files-question"); rule.onNodeWithText("Move 3 to trash").assertIsNotEnabled() }
    @Test fun apps() { val m = model(); fun a(n: String, mb: Long, days: Int?, from: String = "from the Play Store") = AppItem("x." + n.filter(Char::isLetter), n, false, from, now - 400 * DAY_MS, mb * MB, true, days?.let { now - it * DAY_MS })
        val phone = PretendApps(app, mutableListOf(a("Castle Siege Saga", 3_900, 210), a("Video Editor", 1_240, 12), a("Homemade Game", 88, null, "not from a shop"), a("Shopping List", 41, 1), a("A Very Long App Name That Goes On And On", 640, 95), a("Bus Times", 120, 3), a("Torch", 9, 700))); m.installed = phone; show(m)
        fun until(ok: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!ok()) { check(System.currentTimeMillis() < end); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) } }
        go(Route.APPS); until { m.apps != null }; shot("13-apps"); rule.onNodeWithText("Castle Siege Saga").performClick(); rule.onNodeWithText("Homemade Game").performClick(); shot("14-apps-ticked"); rule.onNodeWithText("Uninstall 2…").performClick(); shot("15-apps-warning"); rule.onNodeWithText("No, leave them").performClick(); go(Route.SPACE); rule.onNodeWithText("Android itself and the rest").performScrollTo(); shot("19-space-unseen"); go(Route.APPS)
        phone.measure = false; m.refreshApps(); until { !m.canMeasure }; shot("16-apps-no-usage-access"); rule.onNodeWithText("Full sizes and last opened…").performClick(); shot("24-usage-access"); rule.onNodeWithText("Close").performClick(); go(Route.SPACE); rule.onNodeWithText("Open that setting").performScrollTo(); shot("20-space-no-usage-access"); go(Route.APPS)
        rule.runOnUiThread { m.appReport = AppReport(phone.on.take(1), phone.on.subList(2, 3), emptyList(), true, 11_400 * MB, 15_300 * MB) }; shot("17-apps-done") }
    @Test fun big() { val m = model(); show(m); rule.runOnUiThread { m.start(Mode.BIG); nav.go(Route.FLOOR) }; shot("12-big-mess") }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun small() { RuntimeEnvironment.setFontScale(1.3f); val m = model(); show(m); shot("30-small-home"); rule.onNodeWithText("Settings").performScrollTo(); shot("30-small-home-end"); go(Route.SPACE); shot("31-small-space"); rule.runOnUiThread { nav.home(); m.start(Mode.QUICK); nav.go(Route.FLOOR) }; shot("32-small-floor"); rule.runOnUiThread { m.decide(m.current!!.onFloor(m.lib).flatMap { m.current!!.wishes(it, Pile.BIN, m.lib).entries }.associate { it.toPair() }, "x") }; go(Route.BIN); shot("33-small-bin") }
    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun sideways() { val m = model(); show(m); shot("34-land-home"); rule.runOnUiThread { m.start(Mode.QUICK); nav.go(Route.FLOOR) }; shot("35-land-floor") }
}
