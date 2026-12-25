package com.kralnugames.filebyfile.core

/** Saves every change straight away, so closing the app never loses a decision. */
interface DecisionStore {
    fun save(changed: Map<String, Decision?>, journal: UndoStep)
    fun undone(restored: Map<String, Decision?>, step: UndoStep)
    fun forget(ids: Collection<String>)
    fun clearJournal()
}

/** What the decisions were before one action. A bucket of 600 files is still one step. */
data class UndoStep(val seq: Long, val label: String, val before: Map<String, Decision?>)

/** The only place Keep, Bin and Later are written down. Nothing here touches a real file. */
class DecisionBook(initial: Map<String, Decision>, journal: List<UndoStep>, private val store: DecisionStore) {
    private val map = LinkedHashMap(initial)
    private val steps = ArrayDeque(journal.sortedBy { it.seq })
    val decisions: Map<String, Decision> get() = map
    val canUndo get() = steps.isNotEmpty()
    val lastLabel get() = steps.lastOrNull()?.label

    data class Outcome(val changed: Set<String>, val refused: List<FileItem>)

    /** Null puts a file back on the floor. Protected files are refused for the bin, whoever asks. */
    fun apply(wanted: Map<FileItem, Pile?>, lib: Library, session: Long, now: Long, label: String): Outcome {
        val refused = wanted.filter { (f, p) -> p == Pile.BIN && lib.isProtected(f) }.keys
        val before = LinkedHashMap<String, Decision?>(); val after = LinkedHashMap<String, Decision?>()
        for ((f, p) in wanted) {
            if (f in refused) continue
            val old = map[f.id]
            if (p == null && old == null) continue
            before[f.id] = old
            val deferred = (old?.takeIf { it.stamp == f.stamp }?.deferred ?: 0) + if (p == Pile.LATER) 1 else 0
            after[f.id] = p?.let { Decision(it, now, f.stamp, session, deferred) }
        }
        if (after.isNotEmpty()) {
            val step = UndoStep((steps.lastOrNull()?.seq ?: 0) + 1, label, before)
            write(after); steps.addLast(step); store.save(after, step)
        }
        return Outcome(after.keys.toSet(), refused.toList())
    }

    fun undo(): UndoStep? { val s = steps.removeLastOrNull() ?: return null; write(s.before); store.undone(s.before, s); return s }

    /** Trashed files are out of the app's hands, so undo starts afresh after a trip to the trash. */
    fun trashed(ids: Collection<String>) { if (ids.isEmpty()) return; ids.forEach { map.remove(it) }; store.forget(ids); newPage() }
    fun newPage() { steps.clear(); store.clearJournal() }

    private fun write(c: Map<String, Decision?>) = c.forEach { (id, d) -> if (d == null) map.remove(id) else map[id] = d }
}
