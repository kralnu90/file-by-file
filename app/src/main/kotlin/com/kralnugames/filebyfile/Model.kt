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

data class Settings(val oldDays: Int = 182, val recentDays: Int = 30, /** Effects volume, 0 (off) to 3 (loud). */ val volume: Int = 2, val vibrate: Boolean = true, val calm: Boolean = false, val tileSize: Int = 1, /** Folders with more small files than this are bundled into one crate. Zero never does. */ val crate: Int = 500, /** Keep the screen on during a long move. */ val awake: Boolean = true)

enum class Stage { IDLE, LISTING, HASHING, LOOKING }
/** [found] counts files as they turn up. [done]/[total] is the slow reading that follows. */
data class ScanState(val stage: Stage = Stage.IDLE, val found: Map<Category, Int> = emptyMap(), val done: Int = 0, val total: Int = 0, val paused: Boolean = false, val resting: String? = null, val stopped: Boolean = false, val at: Long = 0, val hashesLeft: Int = 0, val looksLeft: Int = 0) {
    /** Duplicates haven't been fully checked, so "none" can't be claimed yet. */
    val unsure get() = stage == Stage.LISTING || stage == Stage.HASHING || hashesLeft > 0
}

/** Worked out from the library in the background whenever it changes. */
data class Overview(val lib: Library, val totals: StorageTotals, val categories: List<Share>, val folders: List<Share>, val buckets: List<Bucket>, val review: BinReview)

data class MoveReport(val moved: List<FileItem>, val failed: List<Held>, val deleted: List<FileItem>, val saidNo: Boolean, val freeBefore: Long, val freeAfter: Long, val restored: List<FileItem> = emptyList(), /** Never got to, so still where they were. */ val untouched: Int = 0, val took: Long = 0, /** Pieced together after the app was closed partway. */ val cutShort: Boolean = false)

enum class Phase(val label: String) { CHECKING("Checking files…"), ASKING("Waiting for Android…"), MOVING("Moving to trash…"), DELETING("Deleting for good…"), RESTORING("Putting files back…"), UNINSTALLING("Uninstalling…"), VERIFYING("Verifying…"), FINISHING("Finishing up…"), RECOVERING("Checking what was finished last time…") }
/** How far a big job has got. [n] only ever counts files seen to have arrived, or while [Phase.CHECKING], files asked about. */
data class Moving(val phase: Phase, val n: Int, val of: Int, val bytes: Long, val all: Long, val part: Pair<Int, Int>? = null, val began: Long = 0, val stopping: Boolean = false, val verb: String = "moved") {
    companion object { /** This many or fewer don't need a progress screen. */ const val FEW = 50; /** How many are moved between one look and the next. */ const val LOT = 100 }
}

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
    var moving by mutableStateOf<Moving?>(null); private set
    /** Folders the person asked not to have bundled into a crate. */
    var loose by mutableStateOf<Set<String>>(prefs.getStringSet("loose", null).orEmpty().toSet()); private set
    val rule get() = CrateRule(settings.crate, loose)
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
        withContext(Dispatchers.IO) { db.openSessions().map { s -> befores[s.id] = s.before; Session(s.id, s.mode, s.started, db.tiles(s.id), s.includeRecent, s.scope) } }.let { l -> sessions = l.associateBy { it.mode } }
        lastSession = withContext(Dispatchers.IO) { db.lastSessionId() }
        scan = scan.copy(at = prefs.getLong("scanAt", 0)); totals = withContext(Dispatchers.IO) { scanner.totals() }
        rebuild(files); refreshHistory(); recover(); ready = true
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
    /** [opened] is a crate among them to tip out straight away. */
    fun startFolders(paths: List<String>, opened: String? = null) = start(Mode.FOLDER, true, Folders.outermost(paths), opened)
    fun start(mode: Mode, includeRecent: Boolean = false, scope: List<String> = emptyList(), opened: String? = null): Boolean {
        val id = maxOf(lastSession + 1, System.currentTimeMillis() / 1000); val l = lib.with(session = id)
        val tiles = when (mode) { Mode.QUICK -> Planner.quick(l, choices, rule = rule); Mode.BIG -> Planner.big(l, choices, includeRecent, rule); Mode.FOLDER -> Planner.folder(l, scope, choices, rule) }
        if (tiles.isEmpty()) { message = if (mode == Mode.FOLDER) "Everything in there is already sorted, or protected." else "Nothing to tidy right now. The floor is clear!"; return false }
        book.newPage(); val s = Session(id, mode, System.currentTimeMillis(), tiles, includeRecent, scope); lastSession = id; s.tiles.firstOrNull { it.isCrate && it.folder == opened }?.let { s.open(it.seq, l, rule) }; s.settle(l)
        val before = FloorPicture.of(s, l); befores[id] = before
        db.startSession(SavedSession(id, mode, s.started, null, includeRecent, before, scope), s.tiles, totals.used); sessions = sessions + (mode to s); current = s; lib = l; changed(); return true
    }
    /** Tips a crate out so its files can be sorted one at a time. A Quick Tidy stays quick, so from there it becomes a folder tidy of its own. */
    fun openCrate(t: Tile): Boolean { val s = current ?: return false; val d = t.folder ?: return false
        if (s.mode == Mode.QUICK) return startFolders(listOf(d), d)
        db.swapTile(s.id, t.seq, s.open(t.seq, lib, rule)); changed(); return true }
    /** Never bundle this folder again. */
    fun unbundle(t: Tile) { val s = current ?: return; val d = t.folder ?: return; loose = loose + d; prefs.edit { putStringSet("loose", loose) }
        if (s.mode == Mode.QUICK) { s.drop(t.seq); db.swapTile(s.id, t.seq, emptyList()); changed(); message = "${d.substringAfterLast('/')} won't be bundled again." } else openCrate(t) }
    fun rebundle() { loose = emptySet(); prefs.edit { remove("loose") } }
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

    private var stopping = false; private var verb = "moved"
    /** Finishes the lot in hand and leaves the rest where they are. */
    fun stopMoving() { stopping = true; moving = moving?.copy(stopping = true) }
    /** A few files are done before a screen could be read, so they only get a word. More than a few get the whole picture. */
    private fun step(phase: Phase, n: Int, of: Int, bytes: Long, all: Long, part: Pair<Int, Int>? = null) {
        if (of <= Moving.FEW) { busy = phase.label; return }
        moving = Moving(phase, n, of, bytes, all, part, moving?.began ?: System.currentTimeMillis(), stopping, verb)
    }
    private suspend fun <T> io(f: () -> T): T = withContext(Dispatchers.IO) { f() }

    /** [shown] is what was on the review screen when the button was pressed. */
    fun moveBin(shown: BinReview, way: Way, understood: Boolean) {
        val permanent = way == Way.FOR_GOOD
        if (busy != null || trashJob?.isActive == true) return
        val wasScanning = scan.stage != Stage.IDLE; if (wasScanning) stopScan()
        var stale = false; stopping = false; verb = if (permanent) "deleted" else "moved"
        trashJob = scope.launch {
            busy = Phase.CHECKING.label
            try {
                val shas = shown.files.mapNotNull { lib.analysis[it.id]?.sha256 }.toSet()
                val asked = (shown.files + lib.files.filter { lib.analysis[it.id]?.sha256 in shas }).distinctBy { it.id }
                step(Phase.CHECKING, 0, asked.size, 0, 0)
                val fresh = io { scanner.fresh(asked) { n -> scope.launch { if (moving?.phase == Phase.CHECKING) step(Phase.CHECKING, n, asked.size, 0, 0) } } }
                val go = when (val a = withContext(Dispatchers.Default) { TrashGate.approve(shown, lib, way, understood) { fresh[it.id] } }) { is Approval.No -> { message = a.why; stale = true; return@launch }; is Approval.Go -> a }
                val files = go.plan.files; val all = files.sumOf { it.size }; val began = System.currentTimeMillis(); var bytes = 0L
                val before = io { scanner.totals() }; val moved = ArrayList<FileItem>(); val failed = ArrayList(go.held); var no = false; var reached = 0
                val job = io { db.startJob(if (permanent) JobKind.DELETE else JobKind.TRASH, sessionId, before.free, files) }
                /** Counts, writes down and shows only what has been seen to arrive. [at] is what Android calls the files now. */
                fun arrived(l: List<FileItem>, at: List<FileItem>) { if (l.isEmpty()) return; val size = l.sumOf { it.size }; moved += l; bytes += size
                    db.logTrash(TrashEvent(System.currentTimeMillis(), sessionId, l.size, size, permanent), at); book.trashed(l.map { it.id }); db.jobDone(job, l.map { it.id }) }
                if (permanent) for (lot in files.chunked(Moving.LOT)) {
                    if (stopping) break
                    step(Phase.DELETING, moved.size, files.size, bytes, all); reached += lot.size
                    val left = try { io { lot.forEach { mover.deleteForGood(go.plan, it) }; scanner.fresh(lot) } } catch (e: NoAnswer) { lot.forEach { failed += Held(it, UNSURE) }; break }
                    arrived(lot.filter { it.id !in left }, emptyList()); lot.filter { it.id in left }.forEach { failed += Held(it, "Its folder wouldn't let go of it.") }
                } else if (way == Way.UNASKED) for (lot in files.chunked(Moving.LOT)) {
                    if (stopping) break
                    step(Phase.MOVING, moved.size, files.size, bytes, all); reached += lot.size
                    // Moved a hundred at a time, and each hundred looked for in the trash before the next.
                    val t = try { io { lot.forEach { mover.trashUnasked(go.plan, it) }; scanner.findInTrash(lot) } } catch (e: NoAnswer) { lot.forEach { failed += Held(it, UNSURE) }; break }
                    val (there, not) = lot.partition { it.id in t }; arrived(there, there.map { t.getValue(it.id) }); not.forEach { failed += Held(it, "Android didn't move it.") }
                } else for ((i, batch) in go.plan.batches.withIndex()) {
                    if (stopping) break
                    val part = (i + 1 to go.plan.batches.size).takeIf { it.second > 1 }; step(Phase.ASKING, moved.size, files.size, bytes, all, part)
                    val question = try { io { mover.trashRequest(go.plan, i) } } catch (e: NoAnswer) { batch.forEach { failed += Held(it, "Android's file service stopped answering before this was asked, so it hasn't moved.") }; reached += batch.size; break }
                    val yes = confirm(question); step(Phase.VERIFYING, moved.size, files.size, bytes, all, part); reached += batch.size
                    // Ask Android about each file rather than trusting the button press.
                    val t = try { io { scanner.findInTrash(batch) } } catch (e: NoAnswer) { batch.forEach { failed += Held(it, UNSURE) }; break }
                    val (there, not) = batch.partition { it.id in t }; arrived(there, there.map { t.getValue(it.id) }); if (yes) not.forEach { failed += Held(it, "Android didn't move it.") }
                    if (!yes) { no = true; break }
                }
                step(Phase.FINISHING, moved.size, files.size, bytes, all); db.endJob(job); totals = io { scanner.totals() }
                val gone = moved.mapTo(HashSet()) { it.id }; val left = lib.files.filter { it.id !in gone }; db.saveFiles(left); rebuild(left); refreshHistory(); refreshTrash()
                report = MoveReport(if (permanent) emptyList() else moved, failed, if (permanent) moved else emptyList(), no, before.free, totals.free, untouched = if (no) 0 else files.size - reached, took = System.currentTimeMillis() - began)
                if (moved.isNotEmpty()) sound.play(Fx.DONE)
            } catch (e: NoAnswer) { message = NO_ANSWER } finally { busy = null; moving = null; if (wasScanning || stale || report?.failed?.any { it.why == UNSURE } == true) startScan() }
        }
    }
    /**
     * The app was closed, or Android closed it, while files were on the move. Goes through the list that was written down first and asks
     * Android about every file on it, so what's said is what happened: done, not done, or don't know.
     */
    private suspend fun recover() {
        val job = io { db.unfinishedJob() } ?: return
        busy = Phase.RECOVERING.label; try {
            val sure = job.files.filter { it.second }.map { it.first }; val rest = job.files.filter { !it.second }.map { it.first }; val done = ArrayList<FileItem>(); val not = ArrayList<FileItem>(); val lost = ArrayList<FileItem>(); val at = ArrayList<FileItem>()
            var n = sure.size; for (lot in rest.chunked(1000)) { step(Phase.RECOVERING, n, job.files.size, 0, 0); n += lot.size
                val (trash, place) = io { val t = if (job.kind == JobKind.DELETE) emptyMap() else scanner.findInTrash(lot); t to scanner.findInPlace(lot.filter { it.id !in t }) }
                lot.forEach { f -> when { f.id in trash -> if (job.kind == JobKind.TRASH) { done += f; at += trash.getValue(f.id) } else not += f; f.id in place -> if (job.kind == JobKind.RESTORE) done += f else not += f; job.kind == JobKind.DELETE -> done += f; else -> lost += f } } }
            if (job.kind == JobKind.RESTORE) db.untrash(done.map { it.id })
            else if (done.isNotEmpty()) { db.logTrash(TrashEvent(System.currentTimeMillis(), job.session, done.size, done.sumOf { it.size }, job.kind == JobKind.DELETE), at); book.trashed(done.map { it.id }) }
            val all = sure + done; val gone = all.mapTo(HashSet()) { it.id }; db.endJob(job.id); totals = io { scanner.totals() }
            if (job.kind != JobKind.RESTORE) { val left = lib.files.filter { it.id !in gone }; db.saveFiles(left); rebuild(left) }; refreshHistory()
            report = MoveReport(if (job.kind == JobKind.TRASH) all else emptyList(), lost.map { Held(it, "It's neither where it was nor in the trash that File by File can see. The next scan may find it.") }, if (job.kind == JobKind.DELETE) all else emptyList(), false, job.freeBefore, totals.free, if (job.kind == JobKind.RESTORE) all else emptyList(), not.size, cutShort = true)
        } catch (e: NoAnswer) { message = NO_ANSWER } catch (e: SecurityException) { message = NO_ANSWER } finally { busy = null; moving = null }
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
        stopping = false; verb = "put back"; var job: Long? = null
        trashJob = scope.launch { busy = Phase.ASKING.label; try {
            trashLook?.cancel() // a look begun before this would list files that have since been put back
            val back = ArrayList<FileItem>(); val failed = ArrayList<Held>(); var bytes = 0L; var reached = 0; var no = false; val all = files.sumOf { it.size }; val began = System.currentTimeMillis(); val free = totals.free
            val (unasked, asked) = files.partition { it.source == Source.FILE }; val j = io { db.startJob(JobKind.RESTORE, sessionId, free, files) }; job = j
            // Only files Android shows back in place count. One that has merely dropped off the trash list might be anywhere.
            fun seen(l: List<FileItem>, here: Set<String>, tell: Boolean) { val (b, not) = l.partition { it.id in here }; back += b; bytes += b.sumOf { it.size }; reached += l.size; val ids = b.map { it.id }; db.untrash(ids); db.jobDone(j, ids); if (tell) not.forEach { failed += Held(it, "Android didn't confirm it.") } }
            for (l in unasked.chunked(Moving.LOT)) { if (stopping) break; step(Phase.RESTORING, back.size, files.size, bytes, all); seen(l, io { l.forEach { mover.restoreUnasked(it) }; scanner.findInPlace(l) }, true) }
            val lots = asked.chunked(TrashPlan.BATCH)
            for ((i, l) in lots.withIndex()) { if (stopping) break; val part = (i + 1 to lots.size).takeIf { it.second > 1 }; step(Phase.ASKING, back.size, files.size, bytes, all, part); val yes = confirm(io { mover.restoreRequest(l) }); step(Phase.VERIFYING, back.size, files.size, bytes, all, part)
                seen(l, io { scanner.findInPlace(l) }, yes); if (!yes) { no = true; break } }
            val ids = back.mapTo(HashSet()) { it.id }; trash = trash.filter { it.first.id !in ids }; val lost = failed.size
            message = if (lost > 0) "${if (back.size > 0) "${Fmt.count(back.size)} put back. " else ""}Android didn't confirm ${Fmt.count(lost)}. Look in the trash of your gallery or files app." else if (back.isEmpty()) "Nothing was moved." else "${Fmt.count(back.size)} put back."; refreshTrash()
            if (files.size > Moving.FEW) { message = null; report = MoveReport(emptyList(), failed, emptyList(), no, free, totals.free, back, if (no) 0 else files.size - reached, System.currentTimeMillis() - began) }
        } catch (e: NoAnswer) { message = NO_ANSWER } finally { job?.let { db.endJob(it) }; busy = null; moving = null }; startScan() }
    }

    // ---- apps ----
    fun refreshApps() { scope.launch { val (can, l, all) = withContext(Dispatchers.IO) { val l = AppGate.offered(installed.list(), app.packageName); Triple(installed.canMeasure(), l, installed.measure(l)) }; canMeasure = can; apps = l; measured = all } }
    /** Asks Android about one app at a time, checks each has really gone, and stops at the first one that hasn't. */
    fun uninstall(ticked: List<AppItem>, understood: Boolean) {
        if (busy != null || trashJob?.isActive == true) return
        trashJob = scope.launch {
            busy = Phase.ASKING.label; stopping = false
            try {
                val plan = AppGate.approve(ticked, withContext(Dispatchers.IO) { installed.list() }, app.packageName, understood) ?: run { message = "There's nothing to uninstall."; return@launch }
                val before = withContext(Dispatchers.IO) { scanner.totals() }.free; val gone = ArrayList<AppItem>(); val failed = ArrayList<AppItem>(); var no = false
                val all = plan.apps.sumOf { it.size }; val began = System.currentTimeMillis()
                for (a in plan.apps) {
                    if (stopping) break
                    if (plan.apps.size > 1) moving = Moving(Phase.UNINSTALLING, gone.size, plan.apps.size, gone.sumOf { it.size }, all, null, began, stopping, "uninstalled")
                    val show = askApp ?: break; val yes = try { reply { show(installed.request(plan, a)) } } catch (e: android.content.ActivityNotFoundException) { false }; var here = withContext(Dispatchers.IO) { installed.isInstalled(a.pkg) }
                    var tries = 0; while (here && yes && tries++ < 20) { delay(250); here = withContext(Dispatchers.IO) { installed.isInstalled(a.pkg) } }
                    if (here) { failed += a; no = !yes; break } else gone += a
                }
                totals = withContext(Dispatchers.IO) { scanner.totals() }; appReport = AppReport(gone, failed, plan.apps - gone.toSet() - failed.toSet(), no, before, totals.free); if (gone.isNotEmpty()) { sound.play(Fx.DONE); changed() }
            } finally { busy = null; moving = null; refreshApps() }
        }
    }

    // ---- settings ----
    private fun loadSettings() = Settings().let { d -> Settings(prefs.getInt("old", d.oldDays), prefs.getInt("recent", d.recentDays), prefs.getInt("volume", if (prefs.getBoolean("sound", true)) d.volume else 0), prefs.getBoolean("vibrate", d.vibrate), prefs.getBoolean("calm", d.calm), prefs.getInt("tile", d.tileSize), prefs.getInt("crate", d.crate), prefs.getBoolean("awake", d.awake)) }
    fun set(s: Settings) { val rules = s.oldDays != settings.oldDays || s.recentDays != settings.recentDays; settings = s; sound.volume = s.volume; prefs.edit { putInt("old", s.oldDays); putInt("recent", s.recentDays); putInt("volume", s.volume); putBoolean("vibrate", s.vibrate); putBoolean("calm", s.calm); putInt("tile", s.tileSize); putInt("crate", s.crate); putBoolean("awake", s.awake) }; if (rules) rebuild() }
    fun resetDecisions() { db.resetDecisions(); book = DecisionBook(emptyMap(), emptyList(), db); choices = emptyMap(); sessions = emptyMap(); current = null; rebuild(); refreshHistory(); message = "All Keep, Bin and Later choices cleared. Your files weren't touched." }
    fun wipe() { scanJob?.cancel(); db.wipe(); analyser.forget(); thumbs.clear(); prefs.edit { remove("scanAt"); remove("generation"); remove("loose") }; loose = emptySet(); protection = emptyList(); befores.clear(); book = DecisionBook(emptyMap(), emptyList(), db); choices = emptyMap(); sessions = emptyMap(); current = null; trash = emptyList(); scan = ScanState(stopped = true); rebuild(emptyList()); overview = null; refreshHistory(); message = "Forgotten. Your files weren't touched." }
}
