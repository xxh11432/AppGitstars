package cn.gitstars.app.ui.login;

import java.util.Locale;

public final class LoginForm {
    private LoginForm() {}

    public static String normalize(String value) {
        if (value == null) return "";
        String phone = value.trim().replace(" ", "").replace("-", "");
        if (phone.matches("1[3-9][0-9]{9}")) phone = "+86" + phone;
        return phone.matches("[+][1-9][0-9]{7,14}")
                && (!phone.startsWith("+86") || phone.matches("[+]861[3-9][0-9]{9}")) ? phone : "";
    }

    public static boolean validCode(String code) {
        return code != null && code.matches("[0-9]{6}");
    }

    public static String pair(String input) {
        String code = input == null ? "" : input.replace(" ", "").replace("-", "").toUpperCase(Locale.ROOT);
        return code.matches("[2-9A-HJ-NP-Z]{12}") ? code : "";
    }

    public static int seconds(long deadline, long now) {
        return (int) Math.max(0, (deadline - now + 999L) / 1000L);
    }

    public static boolean callback(String expected, String actual, long expires, long now) {
        return expected != null && !expected.isEmpty() && expected.equals(actual) && expires > now;
    }
}
