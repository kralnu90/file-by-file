package com.kralnugames.filebyfile

import android.app.Application
import android.app.usage.StorageStatsManager
import android.graphics.*
import android.os.storage.StorageManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.getOrNull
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
        listOf(Route.SETTINGS, Route.MORE, Route.HOW, Route.ABOUT, Route.CREDITS, Route.PRIVACY, Route.NEWS, Route.HISTORY).forEach { go(it); shot("2${it.ordinal}-${it.name.lowercase()}") } }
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
    /** A sharp, wide landscape for the full-size preview. */
    private fun vista(w: Int = 2000, h: Int = 1500): Bitmap { val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val k = Canvas(b); k.scale(w / 256f, h / 192f); k.drawBitmap(scene(11).asAndroidBitmap(), 0f, 0f, null); val p = Paint().apply { color = 0xFF2B1D3A.toInt(); textSize = 9f }; k.drawText("tiny words, for zooming in on", 70f, 150f, p); return b }
    private fun node(d: String) = rule.onNode(hasContentDescription(d, true) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription))
    @Test fun viewer() { Viewing.made = { vista() }; try { val m = model(); show(m); rule.runOnUiThread { m.start(Mode.QUICK); nav.go(Route.FLOOR) }; rule.waitForIdle(); val s = m.current!!; val before = s.onFloor(m.lib).map { it.seq }; val all = s.view(m.lib).open.count { it.wave == s.wave(m.lib) }
        rule.onAllNodesWithContentDescription("Photo,", true)[3].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); shot("40-viewer-photo"); fun place() = rule.onNode(SemanticsMatcher("place") { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.any { Regex("[\\d,]+ of [\\d,]+").matches(it.text) } == true }).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text][0].text
        val at = place(); org.junit.Assert.assertTrue(at, at.endsWith(" of $all")); fun state() = rule.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.StateDescription) and hasAnyDescendant(hasContentDescription("Picture,", true))).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription]
        val pic = { rule.onNode(hasContentDescription("Picture,", true)) }; org.junit.Assert.assertEquals("Whole picture", state())
        pic().performTouchInput { doubleClick() }; shot("41-viewer-zoomed"); fun left() = rule.onNode(hasContentDescription("Picture,", true)).fetchSemanticsNode().positionInRoot.x
        val was = left(); org.junit.Assert.assertEquals("Zoomed in", state()); rule.onRoot().performTouchInput { swipe(center, center - androidx.compose.ui.geometry.Offset(300f, 0f), 200) }; rule.waitForIdle(); org.junit.Assert.assertEquals("a drag while zoomed stays on this one", at, place()); org.junit.Assert.assertTrue("and moves the picture: $was to ${left()}", left() < was - 150)
        rule.onRoot().performTouchInput { doubleClick(center) }; rule.waitForIdle(); org.junit.Assert.assertEquals("Whole picture", state())
        rule.onRoot().performTouchInput { val o = androidx.compose.ui.geometry.Offset(60f, 0f); pinch(center - o, center - o * 5f, center + o, center + o * 5f) }; rule.waitForIdle(); org.junit.Assert.assertEquals("Zoomed in", state()); rule.onRoot().performTouchInput { val o = androidx.compose.ui.geometry.Offset(60f, 0f); pinch(center - o * 6f, center - o * .5f, center + o * 6f, center + o * .5f) }; rule.waitForIdle(); org.junit.Assert.assertEquals("Whole picture", state())
        rule.onRoot().performTouchInput { swipeLeft() }; rule.waitForIdle(); val n = { t: String -> t.substringBefore(" of").replace(",", "").toInt() }; org.junit.Assert.assertEquals("a swipe goes to the next", n(at) + 1, n(place())); rule.onRoot().performTouchInput { swipeRight() }; rule.waitForIdle(); org.junit.Assert.assertEquals(at, place())
        rule.onNodeWithText("Info").performClick(); shot("42-viewer-info"); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); org.junit.Assert.assertEquals("Back closes Info, not the preview", at, place())
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); org.junit.Assert.assertEquals("Back changes nothing on the floor", before, s.onFloor(m.lib).map { it.seq }); org.junit.Assert.assertEquals(Route.FLOOR, nav.now); org.junit.Assert.assertTrue(m.lib.decisions.isEmpty())
        rule.onAllNodesWithContentDescription("Photo,", true)[3].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); rule.waitForIdle(); rule.onAllNodesWithText("Bin").onLast().performClick(); rule.waitForIdle(); org.junit.Assert.assertEquals(listOf(Pile.BIN), m.lib.decisions.values.map { it.pile }); org.junit.Assert.assertEquals(Route.FLOOR, nav.now); shot("43-after-deciding")
        } finally { Viewing.made = null } }
    @Test fun viewerInBuckets() { Viewing.made = { vista(900, 1600) }; try { val m = model(); show(m); go(Route.BUCKET, "exact"); val g = m.overview!!.buckets.first { it.id == "exact" }.exact.first()
        fun open(f: FileItem) { rule.onNodeWithText(f.name).performTouchInput { longClick() }; rule.waitForIdle() }
        open(g.keeper); rule.onAllNodesWithText("Bin").onLast().performClick(); rule.waitForIdle(); org.junit.Assert.assertTrue("the copy that stays can't be binned from here", m.lib.decisions.isEmpty() && m.message!!.contains("staying"))
        open(g.extras.first()); shot("44-viewer-bucket"); rule.onAllNodesWithText("Bin").onLast().performClick(); rule.waitForIdle(); org.junit.Assert.assertTrue("asks first, as ticking does", m.lib.decisions.isEmpty()); shot("45-viewer-bin-question"); rule.onNodeWithText("Yes, bin 1").performClick(); rule.waitForIdle(); org.junit.Assert.assertEquals(setOf(g.extras.first().id), m.lib.decisions.keys)
        go(Route.BIN); shot("46-bin"); rule.onNodeWithText(g.extras.first().name).performTouchInput { click() }; rule.waitForIdle(); rule.onNodeWithText("Protect").performClick(); rule.waitForIdle(); org.junit.Assert.assertTrue("protecting takes it out of the bin", m.lib.bin.isEmpty()) } finally { Viewing.made = null } }
    @Test fun viewerVideo() { val m = model(); val v = m.lib.files.first { it.name == "VID_10.mp4" }; org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(org.robolectric.shadows.util.DataSource.toDataSource(app, android.net.Uri.parse(v.id)), org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(83_000, 0))
        rule.setContent { CompositionLocalProvider(LocalModel provides m, LocalNav provides nav) { Viewer(listOf(Peek(v, "v"), Peek(m.lib.files.first { it.type == FileType.AUDIO }, "a")), 0, {}) { _, _ -> } } }
        rule.waitUntil(8000) { Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.onAllNodesWithText("-1:23").fetchSemanticsNodes().isNotEmpty() }; rule.onNodeWithContentDescription("Play").assertIsEnabled(); shot("47-viewer-video") }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun smallViewer() { RuntimeEnvironment.setFontScale(1.6f); Viewing.made = { vista() }; try { val m = model(); show(m); rule.runOnUiThread { m.start(Mode.QUICK); nav.go(Route.FLOOR) }; rule.waitForIdle(); rule.onAllNodesWithContentDescription("Photo,", true)[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); shot("48-small-viewer") } finally { Viewing.made = null } }
    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun sidewaysViewer() { Viewing.made = { vista() }; try { val m = model(); show(m); rule.runOnUiThread { m.start(Mode.QUICK); nav.go(Route.FLOOR) }; rule.waitForIdle(); rule.onAllNodesWithContentDescription("Photo,", true)[1].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); shot("49-land-viewer") } finally { Viewing.made = null } }
    @Test fun openingSizes() { org.junit.Assert.assertEquals(1200 to 900, Viewing.fit(1200, 900, 10_000_000)); for ((w, h) in listOf(12000 to 9000, 1080 to 40000, 30000 to 100, 8160 to 6120)) { val (a, b) = Viewing.fit(w, h, 10_000_000); org.junit.Assert.assertTrue("$a x $b", a * b <= 10_000_000 && maxOf(a, b) <= 8000 && minOf(a, b) >= 1 && Math.abs(a / b.toDouble() / (w / h.toDouble()) - 1) < .04) } }
    @Test fun oldSoundSettingCarriesOver() { app.getSharedPreferences("settings", 0).edit().putBoolean("sound", false).commit(); org.junit.Assert.assertEquals(0, Model(app).settings.volume); app.getSharedPreferences("settings", 0).edit().putBoolean("sound", true).commit(); org.junit.Assert.assertEquals(2, Model(app).settings.volume) }
    @Test fun big() { val m = model(); show(m); rule.runOnUiThread { m.start(Mode.BIG); nav.go(Route.FLOOR) }; shot("12-big-mess") }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun small() { RuntimeEnvironment.setFontScale(1.3f); val m = model(); show(m); shot("30-small-home"); rule.onNodeWithText("Settings").performScrollTo(); shot("30-small-home-end"); go(Route.SPACE); shot("31-small-space"); rule.runOnUiThread { nav.home(); m.start(Mode.QUICK); nav.go(Route.FLOOR) }; shot("32-small-floor"); rule.runOnUiThread { m.decide(m.current!!.onFloor(m.lib).flatMap { m.current!!.wishes(it, Pile.BIN, m.lib).entries }.associate { it.toPair() }, "x") }; go(Route.BIN); shot("33-small-bin") }
    @Test @Config(qualifiers = "w891dp-h411dp-land-xhdpi") fun sideways() { val m = model(); show(m); shot("34-land-home"); rule.runOnUiThread { m.start(Mode.QUICK); nav.go(Route.FLOOR) }; shot("35-land-floor") }

    // ---- folders, crates and big moves
    private fun put(m: Model, l: Library) { Model::class.java.getDeclaredMethod("setLib", Library::class.java).apply { isAccessible = true }.invoke(m, l) }
    /** The usual made-up phone, with an old game of thousands of small files and a few other folders. */
    private fun withGame(m: Model, guarded: Boolean = false): List<FileItem> { Scanner.everything = { true }; m.permissionsChanged(); m.stopScan()
        fun f(n: Int, d: String, name: String, size: Long, t: FileType, days: Int) = FileItem("content://media/external_primary/file/$n", Source.FILE, t, name, d, size, now - days * DAY_MS, mime = "application/octet-stream", key = PathKey.of("primary", d, name))
        val g = "Download/Old Monster Game"
        val l = (0 until 18_239).map { i -> when (i % 9) { 0 -> f(20_000 + i, "$g/Audio/SE", "se_$i.ogg", 60_000L + i, FileType.AUDIO, 900); 1 -> f(20_000 + i, "$g/Data", "map$i.rxdata", 30_000L + i, FileType.OTHER, 880); else -> f(20_000 + i, "$g/Graphics/Battlers", "$i.png", 18_000L + i, FileType.IMAGE, 1100 - i % 90) } } + f(19_999, g, "Game.exe", 38 * MB, FileType.OTHER, 870) +
            (0 until 9).map { f(50_000 + it, "Documents/Bills", "bill_$it.pdf", 200_000L + it, FileType.DOCUMENT, 300 + it) } + (0 until 640).map { f(60_000 + it, "SomeOldApp/cache_pictures", "c$it.bin", 4_000L + it, FileType.OTHER, 500) }
        rule.runOnUiThread { put(m, Library(m.lib.files + l, m.lib.analysis, protectedIds = if (guarded) setOf(l[4].id, l[5].id) else emptySet(), session = 1, now = now)) }; rule.waitForIdle(); return l }
    private fun settle(ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { check(System.currentTimeMillis() < end); Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)); Thread.sleep(5) }; rule.waitForIdle() }
    private fun has(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun crate() = rule.onNodeWithContentDescription("Folder Old Monster", true)
    @Test fun folders() { val m = model(); show(m); withGame(m); go(Route.HOME); shot("50-home"); rule.onNodeWithText("Clean a folder").performClick(); settle { has("Full of small files") }; shot("51-clean-a-folder")
        rule.onNodeWithText("Files").performClick(); rule.onAllNodesWithText("Look inside:", true)[0].performClick(); rule.waitForIdle(); shot("52-inside-download"); rule.onNodeWithText("Old Monster Game").performClick(); rule.waitForIdle(); org.junit.Assert.assertTrue(has("1 folder · 18,240 files"))
        rule.onNodeWithText("Look inside:", true).performClick(); rule.waitForIdle(); org.junit.Assert.assertTrue("its insides come with it", has("Included with Old Monster Game")); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); org.junit.Assert.assertEquals("Back climbs out one folder at a time", Route.FOLDERS, nav.now)
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Documents", true)); rule.onNodeWithText("Documents", true).performClick(); shot("53-two-ticked"); org.junit.Assert.assertTrue(has("2 folders · 18,249 files")); rule.onNodeWithText("Tidy these").performClick(); settle { nav.now == Route.FLOOR }; org.junit.Assert.assertTrue(has("Cleaning: Bills and 1 more") || has("Cleaning: Documents and 1 more")) }
    @Test fun crates() { val m = model(); show(m); withGame(m); rule.runOnUiThread { m.startFolders(listOf("Download/Old Monster Game")); nav.go(Route.FLOOR) }; rule.waitForIdle(); org.junit.Assert.assertTrue(has("Cleaning: Old Monster Game") && has("18,240 files · 642 MB"))
        crate().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); shot("54-crate"); crate().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); shot("55-crate-up-close"); rule.onNodeWithText("Open to sort inside").performScrollTo().performClick(); settle { m.current!!.tiles.size == 4 }; shot("56-opened")
        org.junit.Assert.assertEquals("smaller crates, then single files", 3, m.current!!.tiles.count { it.isCrate }); rule.runOnUiThread { m.startFolders(listOf("Download/Old Monster Game", "Documents/Bills")) }; rule.waitForIdle()
        for (p in listOf("Keep whole folder" to Pile.KEEP, "Later" to Pile.LATER, "Bin whole folder" to Pile.BIN)) { crate().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); rule.onAllNodesWithText(p.first).onLast().performScrollTo().performClick(); settle { m.lib.decisions.size == 18_240 }; org.junit.Assert.assertEquals(18_240, m.lib.decisions.values.count { it.pile == p.second }); if (p.second != Pile.BIN) { rule.runOnUiThread { m.undo() }; rule.waitForIdle(); org.junit.Assert.assertTrue("one undo brings back the lot", m.lib.decisions.isEmpty()) } }
        shot("57-crate-binned"); go(Route.BIN); shot("58-bin-one-line"); org.junit.Assert.assertTrue(has("18,240 files")); rule.onNodeWithText("Show all 18,240").performClick(); shot("59-bin-opened"); rule.onAllNodesWithText("Take out")[0].performClick(); settle { m.lib.bin.isEmpty() } }
    @Test fun guardedCrate() { val m = model(); show(m); withGame(m, true); rule.runOnUiThread { m.startFolders(listOf("Download/Old Monster Game")); nav.go(Route.FLOOR) }; rule.waitForIdle()
        crate().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.onNodeWithContentDescription("Bin pile", true).performClick(); rule.waitForIdle(); org.junit.Assert.assertTrue("nothing binned", m.lib.decisions.isEmpty()); org.junit.Assert.assertTrue("and it says why", has("2 protected files in here") && !has("Bin whole folder")); shot("60-crate-with-protected")
        rule.onNodeWithText("Bin the other 18,238 files").performScrollTo().performClick(); settle { m.lib.bin.size == 18_238 } }
    @Test fun quickWithCrates() { val m = model(); show(m); withGame(m); rule.runOnUiThread { m.start(Mode.QUICK); nav.go(Route.FLOOR) }; shot("61-quick-aimed"); org.junit.Assert.assertEquals(2, m.current!!.tiles.count { it.isCrate }); org.junit.Assert.assertEquals(50, m.current!!.tiles.size) }
    @Test fun trashPage() { val m = model(); show(m); val l = m.lib.files; fun set(t: List<Pair<FileItem, Long>>) { rule.runOnUiThread { Model::class.java.getDeclaredMethod("setTrash", List::class.java).apply { isAccessible = true }.invoke(m, t) }; rule.waitForIdle() }
        go(Route.TRASH); set(emptyList()); set(l.take(3).map { it to now + 20 * DAY_MS }); for (f in l.take(3)) org.junit.Assert.assertTrue("listed after the page has opened: ${f.name}", has(f.name)); set(l.take(2).map { it to now + 20 * DAY_MS }); org.junit.Assert.assertFalse(has(l[2].name)) }
    @Test fun bigMoves() { val m = model(); show(m); fun set(v: Moving?) { rule.runOnUiThread { Model::class.java.getDeclaredMethod("setMoving", Moving::class.java).apply { isAccessible = true }.invoke(m, v) }; rule.waitForIdle() }
        set(Moving(Phase.CHECKING, 12_500, 30_000, 0, 0)); shot("62-progress-checking"); org.junit.Assert.assertTrue(has("Nothing has moved yet")); set(Moving(Phase.MOVING, 12_400, 30_000, 260 * MB, 640 * MB)); shot("63-progress-moving"); org.junit.Assert.assertTrue(has("41%") && has("12,400 of 30,000 files moved")); set(Moving(Phase.MOVING, 29_999, 30_000, 639 * MB, 640 * MB)); org.junit.Assert.assertTrue("never 100% early", has("99%"))
        set(Moving(Phase.ASKING, 2_000, 30_000, 41 * MB, 640 * MB, 3 to 30)); shot("64-progress-android"); org.junit.Assert.assertTrue(has("doesn't say how far it's got")); set(null); val l = m.lib.files
        nav.go(Route.HISTORY); rule.runOnUiThread { m.report = MoveReport(l.take(150), listOf(Held(l[160], "Android didn't move it.")), emptyList(), false, 11_400 * MB, 11_400 * MB, untouched = 60, took = 384_000); nav.go(Route.REPORT) }; shot("65-report"); go(Route.HOME)
        rule.runOnUiThread { m.report = MoveReport(l.take(120), emptyList(), emptyList(), false, 11_400 * MB, 11_400 * MB, untouched = 130, cutShort = true) }; rule.waitForIdle(); org.junit.Assert.assertEquals("shown on opening", Route.REPORT, nav.now); shot("66-cut-short") }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun smallFolders() { RuntimeEnvironment.setFontScale(1.3f); val m = model(); show(m); withGame(m); shot("67-small-home"); go(Route.FOLDERS); settle { has("Full of small files") }; shot("68-small-folders"); rule.runOnUiThread { m.startFolders(listOf("Download/Old Monster Game")); nav.swap(Route.FLOOR) }; shot("69-small-floor"); rule.runOnUiThread { Model::class.java.getDeclaredMethod("setMoving", Moving::class.java).apply { isAccessible = true }.invoke(m, Moving(Phase.ASKING, 2_000, 30_000, 41 * MB, 640 * MB, 3 to 30)) }; shot("70-small-progress") }
}
