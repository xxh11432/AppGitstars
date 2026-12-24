package cn.gitstars.app.network;

import org.junit.Test;

import static org.junit.Assert.*;

public class GatewayTest {
    @Test public void missingConfigDoesNotContactARealService() {
        assertNull(Gateway.parse("", false));
        assertNull(Gateway.parse(null, true));
    }

    @Test public void rootIsSharedByBothPaths() {
        var base = Gateway.parse("https://example.org:9443/", false);
        assertEquals("https://example.org:9443/api/meta", base.resolve("api/meta").toString());
        assertEquals("https://example.org:9443/ai/match", base.resolve("ai/match").toString());
    }

    @Test public void onlyDebugAllowsLocalHttp() {
        for (String host : new String[]{"localhost", "127.0.0.1", "10.0.2.2"}) {
            String address = "http://" + host + ":8080/";
            assertEquals(host, Gateway.parse(address, true).getHost());
            assertThrows(IllegalArgumentException.class, () -> Gateway.parse(address, false));
        }
        for (String url : new String[]{"https://a/b", "http://example.org/", "https://a/?q",
                "https://a/#link", "https://user@host/", "file://a/", "https://host:70000/"}) {
            assertThrows(IllegalArgumentException.class, () -> Gateway.parse(url, true));
        }
    }
}
