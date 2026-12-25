package cn.gitstars.app.ui.login;

import org.junit.Test;

import static cn.gitstars.app.AuthFixture.*;
import static org.junit.Assert.*;

public class LoginFormTest {
    @Test public void normalizeMainlandAndE164() {
        String mobile = "18" + digits(9);
        assertTrue(("+86" + mobile).equals(LoginForm.normalize(" " + mobile.substring(0, 3) + "-" + mobile.substring(3))));
        assertTrue(LoginForm.normalize("+1" + digits(10)).length() == 12);
        assertTrue(LoginForm.normalize("+86" + digits(8)).isEmpty());
        assertTrue(LoginForm.normalize("12" + digits(9)).isEmpty());
    }

    @Test public void exactSixDigitsAndPairAlphabet() {
        assertTrue(LoginForm.validCode("0" + digits(5)));
        assertFalse(LoginForm.validCode(digits(5)));
        assertFalse(LoginForm.validCode("a" + digits(5)));
        String pair = digits(12).replace('0', 'a').replace('1', 'b');
        assertTrue(LoginForm.pair(pair.substring(0, 4) + "-" + pair.substring(4)).length() == 12);
        assertTrue(LoginForm.pair("I" + pair.substring(1)).isEmpty());
    }

    @Test public void usesMonotonicDeadlineWithBoundaryRounding() {
        assertEquals(2, LoginForm.seconds(2001, 1000));
        assertEquals(1, LoginForm.seconds(2000, 1000));
        assertEquals(0, LoginForm.seconds(1000, 1000));
        assertEquals(0, LoginForm.seconds(1000, 9000));
    }

    @Test public void requiresLiveMatchingWechatState() {
        String nonce = random();
        assertTrue(LoginForm.callback(nonce, nonce, 20, 19));
        assertFalse(LoginForm.callback(nonce, nonce, 20, 20));
        assertFalse(LoginForm.callback(nonce, random(), 20, 19));
        assertFalse(LoginForm.callback("", "", 20, 19));
    }
}
