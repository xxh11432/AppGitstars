package cn.gitstars.app.network;

import org.junit.Test;

import java.net.URI;

import cn.gitstars.app.AuthFixture;

import static org.junit.Assert.*;

public class ComparisonLinkTest {
    @Test public void plainTextIsOnlyTheTrustedHttpsOriginAndOpaqueToken() throws Exception {
        URI gateway = URI.create("https://example.invalid:8443/");
        String token = AuthFixture.random().substring(0, 32);
        Api api = new Api(gateway);
        try {
            ComparisonLink link = new ComparisonLink(api, gateway, token);
            assertTrue((gateway + "compare/s/" + token).equals(link.text()));
            assertEquals("ComparisonLink", link.toString());
            for (String invalid : new String[] {
                    "https://example.invalid/", "https://other.invalid:8443/",
                    "http://example.invalid:8443/", "https://example.invalid:8443/path",
                    "https://name@example.invalid:8443/", "https://example.invalid:8443/?extra",
                    "https://example.invalid:8443/#fragment", "https://bad_host:8443/"
            }) {
                assertThrows(Problem.class, () -> new ComparisonLink(api, URI.create(invalid), token));
            }
            assertThrows(Problem.class, () -> new ComparisonLink(api, null, token));
        } finally {
            api.close(false);
        }
    }

    @Test public void injectedSegmentsControlsWhitespaceAndWrongLengthsAreRejectedBeforeIo() throws Exception {
        try (AuthFixture fixture = new AuthFixture()) {
            Api api = new Api(fixture.origin());
            try {
                String token = fixture.ticket.substring(0, 32);
                assertNull(new ComparisonLink(api, token).text());
                for (String invalid : new String[] { null, "", token.substring(1), token + "0", " " + token,
                        token + "\n", token + "\t", token + "\u00a0", token + "\r", token + "\\",
                        "/" + token.substring(1), ".." + token.substring(2), "%2f" + token.substring(3),
                        "A" + token.substring(1), "\u0001" + token.substring(1), "?" + token.substring(1) }) {
                    assertThrows(Problem.class, () -> new ComparisonLink(api, invalid));
                }
                assertEquals(0, fixture.server.getRequestCount());
            } finally {
                api.close(false);
            }
        }
    }
}
