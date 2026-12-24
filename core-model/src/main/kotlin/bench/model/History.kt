package bench.model

/** Undo by keeping earlier projects. They share every unchanged part, so a step costs only what changed. */
class History(start: Project, private val limit: Int = 300) {
    private val past = ArrayDeque<Pair<String, Project>>()
    private val future = ArrayDeque<Pair<String, Project>>()
    var now: Project = start; private set
    private var group: Any? = null

    val undoLabel get() = past.lastOrNull()?.first
    val redoLabel get() = future.lastOrNull()?.first

    /** Edits that share a non-null [group] (one drag, one slider move) undo together. */
    fun apply(label: String, next: Project, group: Any? = null) {
        if (next == now) return
        if (group == null || group != this.group) {
            past.addLast(label to now)
            if (past.size > limit) past.removeFirst()
        }
        this.group = group
        future.clear()
        now = next
    }

    fun undo(): Boolean { val (l, p) = past.removeLastOrNull() ?: return false; future.addLast(l to now); now = p; group = null; return true }
    fun redo(): Boolean { val (l, p) = future.removeLastOrNull() ?: return false; past.addLast(l to now); now = p; group = null; return true }
}
