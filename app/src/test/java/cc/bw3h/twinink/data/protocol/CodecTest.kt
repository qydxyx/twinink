package cc.bw3h.twinink.data.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodecTest {
    @Test
    fun strokeBeginRoundTrip() {
        val original = StrokeBegin(
            msgId = "m1",
            ts = 42L,
            stroke = Stroke(
                strokeId = "s1",
                authorId = "a1",
                color = "#FFE85D4C",
                width = 0.012f,
                tool = Tool.Eraser,
                startedAt = 10L,
                points = listOf(Point(0.25f, 0.5f, p = 0.8f, t = 0)),
            ),
        )
        val parsed = Codec.decode(Codec.encode(original)) as StrokeBegin
        assertEquals("s1", parsed.stroke.strokeId)
        assertEquals(Tool.Eraser, parsed.stroke.tool)
        assertEquals(0.25f, parsed.stroke.points[0].x, 0.0001f)
        assertEquals(0.8f, parsed.stroke.points[0].p ?: 0f, 0.0001f)
    }

    @Test
    fun decodesRelayWelcome() {
        val json = """
            {"v":1,"type":"welcome","msgId":"w1","ts":1,
             "authorId":"a","roomCode":"A7K3MQ","peerCount":2,
             "peerIds":["a","b"],
             "snapshot":{"strokes":[],"undone":[]}}
        """.trimIndent()
        val welcome = Codec.decode(json) as Welcome
        assertEquals("A7K3MQ", welcome.roomCode)
        assertEquals(2, welcome.peerCount)
        assertTrue(welcome.snapshot.strokes.isEmpty())
    }
}
