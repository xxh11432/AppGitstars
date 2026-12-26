package cn.gitstars.app.data.detail;

import java.util.Locale;

import cn.gitstars.app.data.repo.Repo;

public record RepoDetail(Repo repo) {
    /** Show recognized identifiers only. A license ID is never a rights assessment. */
    public String licenseLabel() {
        String label = repo.license();
        if (label == null) return "未知/未确认";
        return switch (label.trim().toUpperCase(Locale.ROOT)) {
            case "MIT", "MIT-0", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "0BSD",
                    "ISC", "UNLICENSE", "WTFPL", "ZLIB", "BSL-1.0", "ARTISTIC-2.0",
                    "CC0-1.0", "CC-BY-4.0", "CC-BY-SA-4.0", "MPL-2.0", "EPL-1.0", "EPL-2.0",
                    "AGPL-3.0", "AGPL-3.0-ONLY", "AGPL-3.0-OR-LATER",
                    "GPL-2.0", "GPL-2.0-ONLY", "GPL-2.0-OR-LATER",
                    "GPL-3.0", "GPL-3.0-ONLY", "GPL-3.0-OR-LATER",
                    "LGPL-2.1", "LGPL-2.1-ONLY", "LGPL-2.1-OR-LATER",
                    "LGPL-3.0", "LGPL-3.0-ONLY", "LGPL-3.0-OR-LATER" -> label.trim();
            default -> "未知/未确认";
        };
    }

    public enum LicenseFamily { PERMISSIVE, WEAK_COPYLEFT, STRONG_COPYLEFT, UNVERIFIED }

    /** Only classify IDs already recognized by licenseLabel(), never expressions or guesses. */
    public LicenseFamily licenseFamily() {
        String id = licenseLabel().toUpperCase(Locale.ROOT);
        if (id.startsWith("GPL-") || id.startsWith("AGPL-")) return LicenseFamily.STRONG_COPYLEFT;
        if (id.startsWith("LGPL-") || id.equals("MPL-2.0")) return LicenseFamily.WEAK_COPYLEFT;
        return switch (id) {
            case "MIT", "MIT-0", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE",
                    "0BSD", "ISC", "UNLICENSE" -> LicenseFamily.PERMISSIVE;
            default -> LicenseFamily.UNVERIFIED;
        };
    }

    public String cloneCommand() {
        // validName also accepts shell metacharacters. Only use the encoded GitHub URL.
        String url = SafeLinks.github(repo.fullName());
        return url.isEmpty() ? "" : "git clone " + url + ".git";
    }

    public String shareText() {
        String url = SafeLinks.github(repo.fullName());
        if (url.isEmpty()) return "";
        String intro = repo.summary().replaceAll("[\\p{Cc}\\p{Cf}\\p{Z}]+", " ").trim();
        if (intro.codePointCount(0, intro.length()) > 200) {
            intro = intro.substring(0, intro.offsetByCodePoints(0, 200)) + "…";
        }
        return repo.fullName() + "\n" + (intro.isEmpty() ? "" : intro + "\n") + url;
    }
}
