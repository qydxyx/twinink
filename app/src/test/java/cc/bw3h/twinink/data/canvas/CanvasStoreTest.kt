package cc.bw3h.twinink.data.canvas

import cc.bw3h.twinink.data.protocol.Point
import cc.bw3h.twinink.data.protocol.Snapshot
import cc.bw3h.twinink.data.protocol.Stroke
import cc.bw3h.twinink.data.protocol.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasStoreTest {
    private fun stroke(id: String, author: String, points: Int = 1, ended: Boolean = true): Stroke =
        Stroke(
            strokeId = id,
            authorId = author,
            color = "#FFE85D4C",
            width = 0.012f,
            tool = Tool.Pen,
            startedAt = 1L,
            endedAt = if (ended) 2L else null,
            points = List(points) { Point(x = 0.1f * (it + 1), y = 0.2f) },
        )

    @Test
    fun undoAndRedoArePerAuthor() {
        val store = CanvasStore()
        store.begin(stroke("a1", "a"))
        store.begin(stroke("b1", "b"))
        store.undo("a")
        assertEquals(listOf("b1"), store.visibleStrokes().map { it.strokeId })
        assertTrue(store.canRedo("a"))
        assertFalse(store.canUndo("a"))
        store.redo("a")
        assertEquals(listOf("b1", "a1"), store.visibleStrokes().map { it.strokeId })
    }

    @Test
    fun mergeSnapshotKeepsRicherLocalStroke() {
        val store = CanvasStore()
        store.begin(stroke("s1", "a", points = 5, ended = false))
        store.mergeSnapshot(
            Snapshot(strokes = listOf(stroke("s1", "a", points = 2, ended = false))),
        )
        assertEquals(5, store.find("s1")?.points?.size)
        store.mergeSnapshot(
            Snapshot(strokes = listOf(stroke("s2", "b", points = 3, ended = true))),
        )
        assertEquals(setOf("s1", "s2"), store.visibleStrokes().map { it.strokeId }.toSet())
    }
}
