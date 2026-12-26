package cn.gitstars.app.data.detail;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import okhttp3.HttpUrl;

public final class SafeLinks {
    private static final String HEX = "0123456789ABCDEF";

    private SafeLinks() {}

    public static boolean validName(String fullName) {
        if (fullName == null) return false;
        int slash = fullName.indexOf('/');
        return slash > 0 && slash == fullName.lastIndexOf('/') && slash < fullName.length() - 1
                && segment(fullName.substring(0, slash)) && segment(fullName.substring(slash + 1));
    }

    private static boolean segment(String part) {
        return !part.equals(".") && !part.equals("..") && part.codePoints().noneMatch(c ->
                c == '\\' || Character.isWhitespace(c) || Character.isSpaceChar(c) || unsafe(c));
    }

    private static boolean unsafe(int c) {
        return Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                || Character.getType(c) == Character.SURROGATE;
    }

    static HttpUrl.Builder appendName(HttpUrl.Builder url, String fullName) {
        if (!validName(fullName)) throw new IllegalArgumentException("Invalid repository name");
        int slash = fullName.indexOf('/');
        return url.addEncodedPathSegment(encode(fullName.substring(0, slash)))
                .addEncodedPathSegment(encode(fullName.substring(slash + 1)));
    }

    // Encode UTF-8 bytes outside RFC 3986 unreserved, including any literal '%' in a name.
    private static String encode(String part) {
        StringBuilder out = new StringBuilder();
        for (byte b : part.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || "-._~".indexOf(c) >= 0) {
                out.append((char) c);
            } else {
                out.append('%').append(HEX.charAt(c >> 4)).append(HEX.charAt(c & 15));
            }
        }
        return out.toString();
    }

    public static String github(String fullName) {
        if (!validName(fullName)) return "";
        String url = appendName(new HttpUrl.Builder().scheme("https").host("github.com"), fullName)
                .build().toString();
        return isHttps(url) ? url : "";
    }

    /** A missing, root or untrusted source always maps to the requested repository's README. */
    public static String readme(String sourceUrl, String fullName) {
        String root = github(fullName);
        if (root.isEmpty()) return "";
        String fallback = root + "#readme";
        if (!isHttps(sourceUrl)) return fallback;
        URI source = URI.create(sourceUrl);
        if (!"github.com".equalsIgnoreCase(source.getHost())
                || (source.getPort() != -1 && source.getPort() != 443)
                || source.getRawQuery() != null) return fallback;

        // Inspect the original path before a browser or HttpUrl can collapse dot segments.
        String raw = source.getRawPath().toLowerCase(Locale.ROOT);
        if (raw.contains("%2f") || raw.contains("%25")) return fallback;
        String[] parts = source.getPath().split("/", -1);
        if (parts.length < 6 || !(parts[1] + "/" + parts[2]).equalsIgnoreCase(fullName)
                || !"blob".equals(parts[3])) return fallback;
        for (int i = 4; i < parts.length; i++) {
            if (parts[i].isEmpty() || !segment(parts[i])) return fallback;
        }
        if (!parts[parts.length - 1].matches("(?i)README(?:[.][a-z0-9_.-]+)?")) return fallback;
        return HttpUrl.get(sourceUrl).toString();
    }

    public static boolean isHttps(String url) {
        if (url == null || url.codePoints().anyMatch(c -> unsafe(c) || Character.isSpaceChar(c))) {
            return false;
        }
        try {
            URI uri = new URI(url).parseServerAuthority();
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || host.isEmpty()
                    || host.length() > 253 || uri.getRawUserInfo() != null || uri.getRawAuthority().contains("@")
                    || uri.getRawAuthority().endsWith(":") || uri.getPort() == 0 || uri.getPort() > 65535
                    || uri.getSchemeSpecificPart().codePoints().anyMatch(SafeLinks::unsafe)) {
                return false;
            }
            for (String label : host.split("\\.")) {
                if (label.length() > 63) return false;
            }
            HttpUrl parsed = HttpUrl.parse(url);
            return parsed != null && parsed.isHttps() && parsed.username().isEmpty()
                    && parsed.password().isEmpty()
                    && (uri.getFragment() == null || uri.getFragment().codePoints().noneMatch(SafeLinks::unsafe));
        } catch (URISyntaxException malformed) {
            return false;
        }
    }
}
