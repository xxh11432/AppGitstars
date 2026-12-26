package cn.gitstars.app.ui.login;

import java.util.Locale;

public final class LoginForm {
    private LoginForm() {}

    public static String normalize(String value) {
        String email = value == null ? "" : value.trim();
        int at = email.indexOf('@');
        if (email.length() > 254 || at < 1 || at > 64 || email.contains("..")) return "";
        String local = email.substring(0, at);
        String domain = email.substring(at + 1);
        if (local.startsWith(".") || local.endsWith(".")
                || !local.matches("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+")
                || !domain.matches("([A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?[.])+[A-Za-z]{2,63}")) return "";
        return local + "@" + domain.toLowerCase(Locale.ROOT);
    }

    public static boolean validCode(String code) {
        return code != null && code.matches("[0-9]{6}");
    }

    public static int seconds(long deadline, long now) {
        return (int) Math.max(0, (deadline - now + 999L) / 1000L);
    }

    public static boolean callback(String expected, String actual, long expires, long now) {
        return expected != null && !expected.isEmpty() && expected.equals(actual) && expires > now;
    }
}
