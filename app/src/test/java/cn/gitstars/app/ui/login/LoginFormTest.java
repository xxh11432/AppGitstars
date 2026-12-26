package cn.gitstars.app.ui.login;

import org.junit.Test;

import static cn.gitstars.app.AuthFixture.*;
import static org.junit.Assert.*;

public class LoginFormTest {
    @Test public void normalizesDomainAndRejectsMalformedAddresses() {
        assertEquals("Dev+tag@example.org", LoginForm.normalize(" Dev+tag@EXAMPLE.ORG "));
        for (String input : new String[]{null, "", "a@", "dev@localhost", "a@@example.org",
                "a b@test.org", "a..b@test.org", ".a@test.org", "a@-test.org", "a@test-.org",
                "a@test.org\\r\\nBcc:foo@bar.org", "a".repeat(65) + "@test.org", digits(9)}) {
            assertTrue(LoginForm.normalize(input).isEmpty());
        }
    }

    @Test public void exactSixDigits() {
        assertTrue(LoginForm.validCode("0" + digits(5)));
        assertFalse(LoginForm.validCode(digits(5)));
        assertFalse(LoginForm.validCode("a" + digits(5)));
    }

    @Test public void usesMonotonicDeadlineWithBoundaryRounding() {
        assertEquals(2, LoginForm.seconds(2001, 1000));
        assertEquals(1, LoginForm.seconds(2000, 1000));
        assertEquals(0, LoginForm.seconds(1000, 1000));
        assertEquals(0, LoginForm.seconds(1000, 9000));
    }

    @Test public void requiresLiveMatchingGithubState() {
        String nonce = random();
        assertTrue(LoginForm.callback(nonce, nonce, 20, 19));
        assertFalse(LoginForm.callback(nonce, nonce, 20, 20));
        assertFalse(LoginForm.callback(nonce, random(), 20, 19));
        assertFalse(LoginForm.callback("", "", 20, 19));
    }
}
