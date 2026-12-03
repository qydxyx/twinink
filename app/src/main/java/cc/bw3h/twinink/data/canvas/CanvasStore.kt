package cc.bw3h.twinink.data.canvas

import cc.bw3h.twinink.data.protocol.Point
import cc.bw3h.twinink.data.protocol.Snapshot
import cc.bw3h.twinink.data.protocol.Stroke

/**
 * In-memory shared canvas. Mutations are not synchronized; callers should
 * confine them to a single thread (the session ViewModel uses the main thread).
 */
class CanvasStore(
    private val maxStrokes: Int = 2000,
    private val maxUndone: Int = 500,
) {
    private val strokes: MutableList<Stroke> = mutableListOf()
    private val undone: MutableList<Stroke> = mutableListOf()

    fun visibleStrokes(): List<Stroke> = strokes.toList()

    fun snapshot(): Snapshot = Snapshot(
        strokes = strokes.toList(),
        undone = undone.toList(),
    )

    fun canUndo(authorId: String): Boolean =
        strokes.any { it.authorId == authorId && it.endedAt != null }

    fun canRedo(authorId: String): Boolean =
        undone.any { it.authorId == authorId }

    fun begin(stroke: Stroke) {
        val index = strokes.indexOfFirst { it.strokeId == stroke.strokeId }
        if (index >= 0) {
            strokes[index] = merge(strokes[index], stroke)
        } else {
            strokes.add(stroke)
        }
        undone.removeAll { it.strokeId == stroke.strokeId }
        trim()
    }

    fun append(strokeId: String, points: List<Point>): Stroke? {
        if (points.isEmpty()) return find(strokeId)
        val index = strokes.indexOfFirst { it.strokeId == strokeId }
        if (index < 0) return null
        strokes[index] = strokes[index].withPoints(points)
        return strokes[index]
    }

    fun end(strokeId: String, endedAt: Long): Stroke? {
        val index = strokes.indexOfFirst { it.strokeId == strokeId }
        if (index < 0) return null
        strokes[index] = strokes[index].ended(endedAt)
        return strokes[index]
    }

    fun undo(authorId: String, strokeId: String? = null): Stroke? {
        val target = if (strokeId != null) {
            strokes.firstOrNull { it.strokeId == strokeId && it.authorId == authorId }
        } else {
            strokes.asReversed().firstOrNull { it.authorId == authorId && it.endedAt != null }
        } ?: return null
        strokes.removeAll { it.strokeId == target.strokeId }
        undone.add(target)
        trim()
        return target
    }

    fun redo(authorId: String, strokeId: String? = null, stroke: Stroke? = null): Stroke? {
        val target = when {
            stroke != null && stroke.authorId == authorId -> {
                undone.removeAll { it.strokeId == stroke.strokeId }
                stroke
            }
            strokeId != null -> {
                val index = undone.indexOfLast { it.strokeId == strokeId && it.authorId == authorId }
                if (index < 0) return null
                undone.removeAt(index)
            }
            else -> {
                val index = undone.indexOfLast { it.authorId == authorId }
                if (index < 0) return null
                undone.removeAt(index)
            }
        }
        if (strokes.none { it.strokeId == target.strokeId }) {
            strokes.add(target)
        }
        trim()
        return target
    }

    fun clear() {
        strokes.clear()
        undone.clear()
    }

    /**
     * Union-merge a relay snapshot. Existing strokes with the same id keep
     * whichever copy has more points (so an in-flight local stroke is not
     * overwritten by a slightly stale snapshot).
     */
    fun mergeSnapshot(incoming: Snapshot) {
        val byId = LinkedHashMap<String, Stroke>()
        strokes.forEach { byId[it.strokeId] = it }
        incoming.strokes.forEach { other ->
            val current = byId[other.strokeId]
            byId[other.strokeId] = if (current == null) other else merge(current, other)
        }
        strokes.clear()
        strokes.addAll(byId.values)
        val undoneIds = LinkedHashMap<String, Stroke>()
        undone.forEach { undoneIds[it.strokeId] = it }
        incoming.undone.forEach { other ->
            if (other.strokeId !in byId) {
                undoneIds[other.strokeId] = other
            }
        }
        // Drop undone entries that are visible again.
        undone.clear()
        undone.addAll(undoneIds.values.filter { it.strokeId !in byId })
        trim()
    }

    fun applySnapshot(incoming: Snapshot) {
        strokes.clear()
        strokes.addAll(incoming.strokes)
        undone.clear()
        undone.addAll(incoming.undone)
        trim()
    }

    fun find(strokeId: String): Stroke? = strokes.firstOrNull { it.strokeId == strokeId }

    private fun merge(a: Stroke, b: Stroke): Stroke {
        val richer = if (b.points.size > a.points.size) b else a
        val endedAt = a.endedAt ?: b.endedAt
        return richer.copy(endedAt = endedAt)
    }

    private fun trim() {
        if (strokes.size > maxStrokes) {
            val overflow = strokes.size - maxStrokes
            repeat(overflow) { strokes.removeAt(0) }
        }
        if (undone.size > maxUndone) {
            val overflow = undone.size - maxUndone
            repeat(overflow) { undone.removeAt(0) }
        }
    }
}
