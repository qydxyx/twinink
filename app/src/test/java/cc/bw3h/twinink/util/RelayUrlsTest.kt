package cc.bw3h.twinink.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayUrlsTest {
    @Test
    fun acceptsHostPortAndExistingPaths() {
        assertEquals(
            "ws://10.0.2.2:8787/room/A7K3MQ",
            RelayUrls.buildSocketUrl("10.0.2.2:8787", "a7k3mq"),
        )
        assertEquals(
            "ws://192.168.1.8:8787/room/A7K3MQ",
            RelayUrls.buildSocketUrl("http://192.168.1.8:8787/", "A7K3MQ"),
        )
        assertEquals(
            "wss://example.com/room/A7K3MQ",
            RelayUrls.buildSocketUrl("wss://example.com/room/OLD", "A7K3MQ"),
        )
        assertEquals(
            "wss://twinink-relay.bw3h.workers.dev/room/A7K3MQ",
            RelayUrls.buildSocketUrl(RelayUrls.CLOUD_DEFAULT, "A7K3MQ"),
        )
    }

    @Test
    fun coercesLegacyLocalDefaultToCloud() {
        assertEquals(RelayUrls.CLOUD_DEFAULT, RelayUrls.coercePreferred(null))
        assertEquals(RelayUrls.CLOUD_DEFAULT, RelayUrls.coercePreferred("ws://10.0.2.2:8787"))
        assertTrue(RelayUrls.isCloudDefault(RelayUrls.CLOUD_DEFAULT))
        assertFalse(RelayUrls.isCloudDefault(RelayUrls.LOCAL_DEFAULT))
        assertEquals(
            "ws://192.168.1.8:8787",
            RelayUrls.coercePreferred("ws://192.168.1.8:8787"),
        )
    }
}
