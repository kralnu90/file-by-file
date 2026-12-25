package com.kralnugames.filebyfile

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.compose.runtime.*
import androidx.core.content.edit
import com.kralnugames.filebyfile.core.*
import com.kralnugames.filebyfile.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

class App : Application() { lateinit var model: Model; override fun onCreate() { super.onCreate(); model = Model(this) } }

data class Settings(val oldDays: Int = 182, val recentDays: Int = 30, /** Effects volume, 0 (off) to 3 (loud). */ val volume: Int = 2, val vibrate: Boolean = true, val calm: Boolean = false, val tileSize: Int = 1)

enum class Stage { IDLE, LISTING, HASHING, LOOKING }
/** [found] counts files as they turn up. [done]/[total] is the slow reading that follows. */
data class ScanState(val stage: Stage = Stage.IDLE, val found: Map<Category, Int> = emptyMap(), val done: Int = 0, val total: Int = 0, val paused: Boolean = false, val resting: String? = null, val stopped: Boolean = false, val at: Long = 0, val hashesLeft: Int = 0, val looksLeft: Int = 0) {
    /** Duplicates haven't been fully checked, so "none" can't be claimed yet. */
    val unsure get() = stage == Stage.LISTING || stage == Stage.HASHING || hashesLeft > 0
}

/** Worked out from the library in the background whenever it changes. */
data class Overview(val lib: Library, val totals: StorageTotals, val categories: List<Share>, val folders: List<Share>, val buckets: List<Bucket>, val review: BinReview)

data class MoveReport(val moved: List<FileItem>, val failed: List<Held>, val deleted: List<FileItem>, val saidNo: Boolean, val freeBefore: Long, val freeAfter: Long)

private const val NO_ANSWER = "Android's file service stopped answering. Give it a moment, then try again."
private const val UNSURE = "Android stopped answering, so this couldn't be checked. The next scan will show where it is."

/** [untouched] were never asked about, because the person stopped before reaching them. */
data class AppReport(val gone: List<AppItem>, val failed: List<AppItem>, val untouched: List<AppItem>, val saidNo: Boolean, val freeBefore: Long, val freeAfter: Long)

class Model(private val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db = Db(app); val scanner = Scanner(app); val sound = Sound(app); val thumbs = Thumbs(app); val viewing = Viewing(app)
    private val analyser = Analyser(app, db); private val mover = Mover(app)
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var ready by mutableStateOf(false); private set
    var settings by mutableStateOf(loadSettings()); private set
    var sight by mutableStateOf(scanner.sight()); private set
    var totals by mutableStateOf(StorageTotals(1, 1)); private set
    var lib by mutableStateOf(Library(emptyList(), now = System.currentTimeMillis())); private set
    var overview by mutableStateOf<Overview?>(null); private set
    var scan by mutableStateOf(ScanState()); private set
    var sessions by mutableStateOf<Map<Mode, Session>>(emptyMap()); private set
    var current by mutableStateOf<Session?>(null); private set
    /** Goes up whenever the floor should be looked at again. */
    var floorTick by mutableIntStateOf(0); private set
    var canUndo by mutableStateOf(false); private set
    var history by mutableStateOf<List<HistoryRow>>(emptyList()); private set
    var trash by mutableStateOf<List<Pair<FileItem, Long>>>(emptyList()); private set
    var report by mutableStateOf<MoveReport?>(null)
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)
    /** Null until first looked at. Never holds system apps. */
    var apps by mutableStateOf<List<AppItem>?>(null); private set
    var canMeasure by mutableStateOf(false); private set
    var measured by mutableStateOf<Measured?>(null); private set
    var appReport by mutableStateOf<AppReport?>(null)
    internal var installed = Apps(app)
    val befores = HashMap<Long, String>()

    private lateinit var book: DecisionBook
    private var choices: Map<String, String> = emptyMap()
    private var protection: List<Triple<String, String, Int>> = emptyList()
    private var scanJob: Job? = null; private var overviewJob: Job? = null; private var trashJob: Job? = null
    private val visible = MutableStateFlow(false)
    /** Set by the activity: shows one of Android's own confirmations and says whether the answer was yes. */
    var ask: ((IntentSender) -> Unit)? = null
    var askApp: ((Intent) -> Unit)? = null
    private var answer: CompletableDeferred<Boolean>? = null

    init { sound.volume = settings.volume; scope.launch { load() } }

    private suspend fun load() {
        val files = withContext(Dispatchers.IO) { db.files() }; val dec = withContext(Dispatchers.IO) { db.decisions() }; val journal = withContext(Dispatchers.IO) { db.journal() }
        choices = withContext(Dispatchers.IO) { db.choices() }; protection = withContext(Dispatchers.IO) { db.protection() }
        book = DecisionBook(dec, journal, db); canUndo = book.canUndo
        withContext(Dispatchers.IO) { db.openSessions().map { s -> befores[s.id] = s.before; Session(s.id, s.mode, s.started, db.tiles(s.id), s.includeRecent) } }.let { l -> sessions = l.associateBy { it.mode } }
        lastSession = withContext(Dispatchers.IO) { db.lastSessionId() }
        scan = scan.copy(at = prefs.getLong("scanAt", 0)); totals = withContext(Dispatchers.IO) { scanner.totals() }
        rebuild(files); refreshHistory(); ready = true
        if (visible.value) returned()
    }
    private var lastSession = 0L
    private val sessionId get() = current?.id ?: lastSession

    // ---- library ----
    private fun rebuild(files: List<FileItem> = lib.files) { lib = library(files, book.decisions); changed() }
    /** The same, worked out away from the screen so it can't make a drag stutter. If anything changed meanwhile, that work is thrown away and done again. */
    private suspend fun rebuildAside() { while (true) { val was = lib; val rules = settings; val decided = HashMap(book.decisions); val l = withContext(Dispatchers.Default) { library(was.files, decided) }; if (lib === was && settings === rules) { lib = l; changed(); return } } }
    private fun library(files: List<FileItem>, decided: Map<String, Decision>): Library {
        val stamps = files.associate { it.id to it.stamp }
        // The same file gets a new address when all-files access is switched on or off. Protection goes by where it lives as well, so it can't slip off.
        val guarded = protection.filter { it.third == 1 }; val places = guarded.mapTo(HashSet()) { placeOf(it.second) }
        return Library(files, analyser.known(files), decided, guarded.mapTo(HashSet()) { it.first }.apply { files.forEach { if (it.key != null && it.key in places) add(it.id) } },
            protection.filter { it.third == -1 && stamps[it.first] == it.second }.mapTo(HashSet()) { it.first }, Rules(settings.oldDays, settings.recentDays), sessionId, System.currentTimeMillis())
    }
    private fun placeOf(stamp: String) = stamp.substringBeforeLast('|').substringBeforeLast('|')
    private fun changed() {
        current?.let { s -> db.moveTiles(s.id, s.settle(lib)) }; floorTick++; canUndo = book.canUndo
        overviewJob?.cancel(); val l = lib; val t = totals; val c = choices; val all = sight.everything
        // Nothing on the floor shows this, and working it out for thousands of files after every single move is what a phone notices.
        overviewJob = scope.launch { if (overview != null) delay(if (current != null) 1500 else 120); val o = withContext(Dispatchers.Default) { Overview(l, t, Breakdown.categories(l.files, t), Breakdown.folders(l.files, t), Buckets.all(l, c, all), TrashGate.review(l)) }; overview = o }
    }

    // ---- coming and going ----
    fun shown() { visible.value = true; if (apps != null) refreshApps(); if (ready) returned() }
    fun hidden() { visible.value = false; scope.launch(Dispatchers.IO) { db.flush() } }
    /** Back on screen: catch up with anything that changed outside the app. */
    private fun returned() {
        val s = scanner.sight(); val moved = s != sight; sight = s
        if (!s.anything) { if (lib.files.isNotEmpty() && moved) rebuild(emptyList()); return }
        if (scanJob?.isActive == true && !moved) return
        if (scan.stopped && !moved && scan.at > 0) return
        val files = lib.files
        scope.launch { val g = withContext(Dispatchers.IO) { scanner.generation() }; if (moved || scan.at == 0L || g != prefs.getString("generation", "") || s.folders.isNotEmpty() || withContext(Dispatchers.Default) { analyser.unfinished(files) }) startScan() }
    }

    // ---- scanning ----
    fun startScan() {
        if (busy != null) return
        scanJob?.cancel(); scan = scan.copy(stage = Stage.LISTING, found = emptyMap(), done = 0, total = 0, paused = false, resting = null, stopped = false)
        scanJob = scope.launch {
            try {
                sight = scanner.sight()
                val counts = HashMap<Category, Int>(); val me = coroutineContext
                fun found(l: List<FileItem>) { me.ensureActive(); synchronized(counts) { l.forEach { counts.merge(it.category, 1, Int::plus) }; val c = HashMap(counts); scope.launch { if (scan.stage == Stage.LISTING) scan = scan.copy(found = c) } } }
                val gen = withContext(Dispatchers.IO) { scanner.generation() }
                val files = withContext(Dispatchers.IO) { PathKey.mergeViews(scanner.media(::found) + scanner.documents(::found)) }
                totals = withContext(Dispatchers.IO) { scanner.totals() }
                reconcile(files); db.saveFiles(files); val at = System.currentTimeMillis()
                prefs.edit { putLong("scanAt", at); putString("generation", gen) }; rebuild(files)
                scan = scan.copy(stage = Stage.HASHING, at = at, hashesLeft = analyser.toHash(files).size, looksLeft = analyser.toLook(files).size)
                var shown = System.currentTimeMillis()
                val step: suspend (Int, Int) -> Unit = { n, of -> rest(); val t = System.currentTimeMillis(); if (n % 10 == 0 || of < 50 || t - shown > 4000) withContext(Dispatchers.Main) { scan = scan.copy(done = n, total = of); if (t - shown > 4000 && current == null) { shown = t; rebuildAside() } } }
                withContext(Dispatchers.IO) { analyser.hash(files, step) }; rebuildAside()
                scan = scan.copy(stage = Stage.LOOKING, done = 0, total = 0, hashesLeft = 0)
                withContext(Dispatchers.IO) { analyser.look(files, step) }; rebuildAside()
                scan = scan.copy(stage = Stage.IDLE, looksLeft = 0)
            } catch (e: SecurityException) { scan = scan.copy(stage = Stage.IDLE, stopped = true); sight = scanner.sight() }
            catch (e: NoAnswer) { scan = scan.copy(stage = Stage.IDLE, stopped = true); message = NO_ANSWER }
        }
    }
    private var restedAt = 0L
    private suspend fun rest() {
        currentCoroutineContext().ensureActive(); visible.first { it }
        if (current != null) delay(25) // playing comes first: leave the phone room to breathe between files
        val t = System.currentTimeMillis(); if (!scan.paused && t - restedAt < 1500) return // asking about battery and heat for every file would cost more than reading it
        while (true) { val why = analyser.tired(); if (why == null && !scan.paused) break; withContext(Dispatchers.Main) { if (scan.resting != why) scan = scan.copy(resting = why) }; delay(if (scan.paused) 250 else 5000) }
        if (scan.resting != null) withContext(Dispatchers.Main) { scan = scan.copy(resting = null) }
        restedAt = System.currentTimeMillis()
    }
    fun pauseScan(p: Boolean) { scan = scan.copy(paused = p) }
    /** Keeps whatever was found. The dashboard says what hasn't been checked. */
    fun stopScan() { val was = scan.stage; scanJob?.cancel(); if (was == Stage.LISTING) scan = scan.copy(stage = Stage.IDLE, stopped = true) else { scan = scan.copy(stage = Stage.IDLE, stopped = true, hashesLeft = analyser.toHash(lib.files).size, looksLeft = analyser.toLook(lib.files).size); rebuild() } }

    /** If the app was closed while Android was moving files, the log still ends up right. */
    private suspend fun reconcile(files: List<FileItem>) {
        val here = files.mapTo(HashSet()) { it.id }; val missing = book.decisions.filter { it.value.pile == Pile.BIN && it.key !in here && it.key.startsWith("content://media/") }.keys
        if (missing.isEmpty()) return
        val t = withContext(Dispatchers.IO) { scanner.inTrash(missing) }.values.map { it.first }
        if (t.isNotEmpty()) { db.logTrash(TrashEvent(System.currentTimeMillis(), sessionId, t.size, t.sumOf { it.size }, false), t); book.trashed(t.map { it.id }) }
    }

    // ---- permissions and folders ----
    fun permissionsChanged() { sight = scanner.sight(); if (sight.anything) startScan() }
    fun addDocuments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        var ok = 0; var why: String? = null
        for (u in uris) { why = Scanner.refusal(u) ?: try { app.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION); ok++; null } catch (e: SecurityException) { "Android wouldn't share that one for longer than a moment." } ?: why }
        message = why ?: "Added ${Fmt.count(ok, "item")}."; if (ok > 0) permissionsChanged()
    }
    fun dropGrant(g: Grant) { try { app.contentResolver.releasePersistableUriPermission(g.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (e: SecurityException) { }; sight = scanner.sight(); startScan() }

    // ---- decisions ----
    /** Returns the files that actually changed pile. */
    fun decide(wanted: Map<FileItem, Pile?>, label: String): Set<String> {
        val o = book.apply(wanted, lib, sessionId, System.currentTimeMillis(), label)
        if (o.refused.isNotEmpty()) message = "${Fmt.count(o.refused.size, "protected file")} left alone."
        if (o.changed.isNotEmpty()) { lib = lib.with(book.decisions, sessionId); changed() }
        return o.changed
    }
    fun undo() { val s = book.undo() ?: return; lib = lib.with(book.decisions, sessionId); changed(); message = "Undone: ${s.label}"; sound.play(Fx.UNDO) }
    fun protect(f: FileItem, on: Boolean) {
        val twins = protection.filter { it.first != f.id && placeOf(it.second) == placeOf(f.stamp) }; twins.forEach { db.protect(f.copy(id = it.first), on) }
        db.protect(f, on); protection = protection.filter { it.first != f.id && it !in twins } + twins.map { it.copy(second = f.stamp, third = if (on) 1 else -1) } + Triple(f.id, f.stamp, if (on) 1 else -1); if (on && lib.pileOf(f.id) == Pile.BIN) book.apply(mapOf(f to null), lib, sessionId, System.currentTimeMillis(), "took ${f.name} out of the bin"); rebuild() }
    fun chooseCopy(sha: String, f: FileItem) { choices = choices + (sha to f.id); db.choose(sha, f.id); current?.let { s -> s.tiles.filter { t -> t.isStack && f.id in t.ids }.forEach { t -> s.rekeep(t.seq, f.id)?.let { db.moveTiles(s.id, listOf(it)) } } }; changed() }

    // ---- sessions ----
    fun start(mode: Mode, includeRecent: Boolean = false): Boolean {
        val id = maxOf(lastSession + 1, System.currentTimeMillis() / 1000); val l = lib.with(session = id)
        val tiles = if (mode == Mode.QUICK) Planner.quick(l, choices) else Planner.big(l, choices, includeRecent)
        if (tiles.isEmpty()) { message = "Nothing to tidy right now. The floor is clear!"; return false }
        book.newPage(); val s = Session(id, mode, System.currentTimeMillis(), tiles, includeRecent); lastSession = id; s.settle(l)
        val before = FloorPicture.of(s, l); befores[id] = before
        db.startSession(SavedSession(id, mode, s.started, null, includeRecent, before), s.tiles, totals.used); sessions = sessions + (mode to s); current = s; lib = l; changed(); return true
    }
    fun resume(mode: Mode) { val s = sessions[mode] ?: return; current = s; lib = lib.with(session = s.id); changed() }
    fun leaveFloor() { val s = current ?: return; if (s.open(lib).isEmpty()) end(s); current = null; changed(); refreshHistory() }
    fun end(s: Session) { if (sessions[s.mode]?.id == s.id) { db.endSession(s.id, System.currentTimeMillis()); sessions = sessions - s.mode }; refreshHistory() }
    fun refreshHistory() { scope.launch { history = withContext(Dispatchers.IO) { db.flush(); db.history() } } }

    // ---- the trash ----
    private suspend fun confirm(s: IntentSender): Boolean { val show = ask ?: return false; return reply { show(s) } }
    private var front = true; private var left = false
    /** Whether this app is the one on screen, with nothing of Android's over it. */
    fun inFront(on: Boolean) { front = on; if (!on) left = true }
    /**
     * Shows one of Android's questions and waits for the answer. Android can lose the answer, so if its question has come and gone
     * and nothing arrives, stop waiting. That counts as "perhaps yes": every caller then looks at what really happened.
     */
    private suspend fun reply(show: () -> Unit): Boolean {
        val d = CompletableDeferred<Boolean>(); answer = d; left = false; show(); var quiet = 0
        while (true) { withTimeoutOrNull(250) { d.await() }?.let { return it }; quiet = if (left && front) quiet + 1 else 0; if (quiet >= 12) { if (answer === d) answer = null; return true } }
    }
    fun answered(yes: Boolean) { answer?.complete(yes); answer = null }

    /** [shown] is what was on the review screen when the button was pressed. */
    fun moveBin(shown: BinReview, way: Way, understood: Boolean) {
        val permanent = way == Way.FOR_GOOD
        if (busy != null || trashJob?.isActive == true) return
        val wasScanning = scan.stage != Stage.IDLE; if (wasScanning) stopScan()
        var stale = false
        trashJob = scope.launch {
            busy = "Checking every file once more…"
            try {
                val shas = shown.files.mapNotNull { lib.analysis[it.id]?.sha256 }.toSet()
                val asked = shown.files + lib.files.filter { lib.analysis[it.id]?.sha256 in shas }
                val fresh = withContext(Dispatchers.IO) { scanner.fresh(asked.distinctBy { it.id }) }
                val go = when (val a = withContext(Dispatchers.Default) { TrashGate.approve(shown, lib, way, understood) { fresh[it.id] } }) { is Approval.No -> { message = a.why; stale = true; return@launch }; is Approval.Go -> a }
                val before = withContext(Dispatchers.IO) { scanner.totals() }; val moved = ArrayList<FileItem>(); val nowAt = ArrayList<FileItem>(); val failed = ArrayList(go.held); var no = false
                if (permanent) {
                    busy = "Deleting…"
                    withContext(Dispatchers.IO) { go.plan.files.forEach { f -> mover.deleteForGood(go.plan, f)
                        try { if (f.id in scanner.fresh(listOf(f))) failed += Held(f, "Its folder wouldn't let go of it.") else moved += f } catch (e: NoAnswer) { failed += Held(f, UNSURE) } } }
                } else if (way == Way.UNASKED) {
                    busy = "Moving to the trash…"
                    val t = try { withContext(Dispatchers.IO) { go.plan.files.forEach { mover.trashUnasked(go.plan, it) }; scanner.findInTrash(go.plan.files) } } catch (e: NoAnswer) { null }
                    go.plan.files.forEach { f -> if (t == null) failed += Held(f, UNSURE) else if (f.id in t) { moved += f; nowAt += t.getValue(f.id) } else failed += Held(f, "Android didn't move it.") }
                } else for (i in go.plan.batches.indices) {
                    val batch = go.plan.batches[i]; busy = if (go.plan.batches.size > 1) "Part ${i + 1} of ${go.plan.batches.size}: waiting for Android…" else "Waiting for Android…"
                    val yes = confirm(withContext(Dispatchers.IO) { mover.trashRequest(go.plan, i) }); busy = "Checking what moved…"
                    // Ask Android about each file rather than trusting the button press.
                    val t = try { withContext(Dispatchers.IO) { scanner.findInTrash(batch) } } catch (e: NoAnswer) { batch.forEach { failed += Held(it, UNSURE) }; break }
                    batch.forEach { f -> if (f.id in t) { moved += f; nowAt += t.getValue(f.id) } else if (yes) failed += Held(f, "Android didn't move it.") }
                    if (!yes) { no = true; break }
                }
                if (moved.isNotEmpty()) { db.logTrash(TrashEvent(System.currentTimeMillis(), sessionId, moved.size, moved.sumOf { it.size }, permanent), nowAt); book.trashed(moved.map { it.id }) }
                totals = withContext(Dispatchers.IO) { scanner.totals() }
                val gone = moved.mapTo(HashSet()) { it.id }; val files = lib.files.filter { it.id !in gone }; db.saveFiles(files); rebuild(files); refreshHistory(); refreshTrash()
                report = MoveReport(if (permanent) emptyList() else moved, failed, if (permanent) moved else emptyList(), no, before.free, totals.free)
                if (moved.isNotEmpty()) sound.play(Fx.DONE)
            } catch (e: NoAnswer) { message = NO_ANSWER } finally { busy = null; if (wasScanning || stale || report?.failed?.any { it.why == UNSURE } == true) startScan() }
        }
    }
    private var trashLook: Job? = null
    /**
     * What File by File trashed that's still in the trash. Not finding one isn't proof it has gone: Android may have given it a new address,
     * or be busy. So a note is only dropped once the file is seen back in place, or is too old for Android to still have it.
     */
    fun refreshTrash() { trashLook?.cancel(); trashLook = scope.launch { try { trash = withContext(Dispatchers.IO) {
        db.flush(); val notes = db.trashed(); val t = HashMap(scanner.inTrash(notes.map { it.id })); val lost = notes.filter { it.id !in t && scanner.canAsk(it.id) }
        if (lost.isNotEmpty()) { val moved = scanner.byPlace(lost, true); lost.forEach { n -> moved[n.id]?.let { t[n.id] = it; db.retrash(n, it.first) } }
            val back = scanner.fresh(lost.filter { it.id !in moved }.map { FileItem(it.id, if (it.id.startsWith(Scanner.FILES)) Source.FILE else Source.MEDIA, FileType.OTHER, "", "", it.size, 0) }).keys
            db.untrash(lost.filter { it.id !in moved && (it.id in back || System.currentTimeMillis() - it.at > 40 * DAY_MS) }.map { it.id }) }
        notes.mapNotNull { t[it.id] } } } catch (e: NoAnswer) { message = NO_ANSWER } } }
    fun restore(files: List<FileItem>) {
        if (files.isEmpty() || busy != null) return
        trashJob = scope.launch { busy = "Waiting for Android…"; try {
            trashLook?.cancel() // a look begun before this would list files that have since been put back
            var back = 0; var lost = 0
            fun done(b: List<FileItem>) { back += b.size; val ids = b.mapTo(HashSet()) { it.id }; db.untrash(ids); trash = trash.filter { it.first.id !in ids } }
            val (unasked, asked) = files.partition { it.source == Source.FILE }
            if (unasked.isNotEmpty()) { val here = withContext(Dispatchers.IO) { unasked.forEach { mover.restoreUnasked(it) }; scanner.findInPlace(unasked) }; val b = unasked.filter { it.id in here }; done(b); lost += unasked.size - b.size }
            for (l in asked.chunked(TrashPlan.BATCH)) { val yes = confirm(withContext(Dispatchers.IO) { mover.restoreRequest(l) }); 
                // Only files Android shows back in place count. One that has merely dropped off the trash list might be anywhere.
                val here = withContext(Dispatchers.IO) { scanner.findInPlace(l) }; val b = l.filter { it.id in here }; done(b); if (yes) lost += l.size - b.size; if (!yes) break }
            message = if (lost > 0) "${if (back > 0) "${Fmt.count(back)} put back. " else ""}Android didn't confirm ${Fmt.count(lost)}. Look in the trash of your gallery or files app." else if (back == 0) "Nothing was moved." else "${Fmt.count(back)} put back."; refreshTrash()
        } catch (e: NoAnswer) { message = NO_ANSWER } finally { busy = null }; startScan() }
    }

    // ---- apps ----
    fun refreshApps() { scope.launch { val (can, l, all) = withContext(Dispatchers.IO) { val l = AppGate.offered(installed.list(), app.packageName); Triple(installed.canMeasure(), l, installed.measure(l)) }; canMeasure = can; apps = l; measured = all } }
    /** Asks Android about one app at a time, checks each has really gone, and stops at the first one that hasn't. */
    fun uninstall(ticked: List<AppItem>, understood: Boolean) {
        if (busy != null || trashJob?.isActive == true) return
        trashJob = scope.launch {
            busy = "Waiting for Android…"
            try {
                val plan = AppGate.approve(ticked, withContext(Dispatchers.IO) { installed.list() }, app.packageName, understood) ?: run { message = "There's nothing to uninstall."; return@launch }
                val before = withContext(Dispatchers.IO) { scanner.totals() }.free; val gone = ArrayList<AppItem>(); val failed = ArrayList<AppItem>(); var no = false
                for (a in plan.apps) {
                    val show = askApp ?: break; val yes = try { reply { show(installed.request(plan, a)) } } catch (e: android.content.ActivityNotFoundException) { false }; var here = withContext(Dispatchers.IO) { installed.isInstalled(a.pkg) }
                    var tries = 0; while (here && yes && tries++ < 20) { delay(250); here = withContext(Dispatchers.IO) { installed.isInstalled(a.pkg) } }
                    if (here) { failed += a; no = !yes; break } else gone += a
                }
                totals = withContext(Dispatchers.IO) { scanner.totals() }; appReport = AppReport(gone, failed, plan.apps - gone.toSet() - failed.toSet(), no, before, totals.free); if (gone.isNotEmpty()) { sound.play(Fx.DONE); changed() }
            } finally { busy = null; refreshApps() }
        }
    }

    // ---- settings ----
    private fun loadSettings() = Settings().let { d -> Settings(prefs.getInt("old", d.oldDays), prefs.getInt("recent", d.recentDays), prefs.getInt("volume", if (prefs.getBoolean("sound", true)) d.volume else 0), prefs.getBoolean("vibrate", d.vibrate), prefs.getBoolean("calm", d.calm), prefs.getInt("tile", d.tileSize)) }
    fun set(s: Settings) { val rules = s.oldDays != settings.oldDays || s.recentDays != settings.recentDays; settings = s; sound.volume = s.volume; prefs.edit { putInt("old", s.oldDays); putInt("recent", s.recentDays); putInt("volume", s.volume); putBoolean("vibrate", s.vibrate); putBoolean("calm", s.calm); putInt("tile", s.tileSize) }; if (rules) rebuild() }
    fun resetDecisions() { db.resetDecisions(); book = DecisionBook(emptyMap(), emptyList(), db); choices = emptyMap(); sessions = emptyMap(); current = null; rebuild(); refreshHistory(); message = "All Keep, Bin and Later choices cleared. Your files weren't touched." }
    fun wipe() { scanJob?.cancel(); db.wipe(); analyser.forget(); thumbs.clear(); prefs.edit { remove("scanAt"); remove("generation") }; protection = emptyList(); befores.clear(); book = DecisionBook(emptyMap(), emptyList(), db); choices = emptyMap(); sessions = emptyMap(); current = null; trash = emptyList(); scan = ScanState(stopped = true); rebuild(emptyList()); overview = null; refreshHistory(); message = "Forgotten. Your files weren't touched." }
}
