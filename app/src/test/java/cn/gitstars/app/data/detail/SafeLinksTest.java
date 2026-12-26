package cn.gitstars.app.data.detail;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Problem;

import static org.junit.Assert.*;

public class SafeLinksTest {
    @Test public void rejectsUnsafeNamesBeforeMakingAnyUrl() {
        for (String invalid : new String[]{null, "", "a", "/", "/b", "a/", "a/b/c", "a//b",
                "a/b/", "./repo", "a/.", "../b", "a/..", "a\\b/c", "a/b\\c", "a/ b",
                "a /b", "a/b ", "a/\tb", "a/b\n", "\u0000a/b", "a/\u007fb", "a/b\u0085",
                "a/\u00a0b", "a/\u200bb", "a/\u3000b", "a/b\u202e", "a/\ud800"}) {
            assertFalse(SafeLinks.validName(invalid));
            assertEquals("", SafeLinks.github(invalid));
            assertEquals("", SafeLinks.readme("https://github.com/org/repo/blob/main/README.md", invalid));
            assertThrows(IllegalArgumentException.class, () -> new DetailApi(null, invalid));
        }
        assertEquals("https://github.com/a.b/.github", SafeLinks.github("a.b/.github"));
        assertEquals("https://github.com/a%2Bb/%252F", SafeLinks.github("a+b/%2F"));
    }

    @Test public void readmeAnchorsTheRepositoryRootAndPreservesItsReadmeFiles() {
        String root = "https://github.com/org/repo";
        for (String source : new String[]{null, "", root, root + "/", root + "#readme"}) {
            assertEquals(root + "#readme", SafeLinks.readme(source, "org/repo"));
        }
        assertEquals("https://github.com/a%2Bb/r%23%3F#readme", SafeLinks.readme(null, "a+b/r#?"));
        assertEquals(root + "/blob/main/README.md",
                SafeLinks.readme("HTTPS://GITHUB.COM:443/org/repo/blob/main/README.md", "org/repo"));
        for (String path : new String[]{"/blob/main/README.md", "/blob/feature/doc/docs/readme.rst",
                "/blob/v1/.github/README", "/blob/main/README.zh-CN.md#usage"}) {
            assertEquals(root + path, SafeLinks.readme(root + path, "org/repo"));
        }
    }

    @Test public void unsafeOrUnrelatedReadmeSourcesFallBackToTheTrustedAnchor() {
        String root = "https://github.com/org/repo";
        for (String prefix : new String[]{"http://github.com/org/repo", "https://github.com.evil.test/org/repo",
                "https://evil.test/org/repo", "https://user:pass@github.com/org/repo",
                "https://github.com@evil.test/org/repo", "https://github.com:8443/org/repo",
                "https://github.com/other/repo", root + "/../repo", root + "/%2e%2e/repo"}) {
            assertEquals(prefix, root + "#readme", SafeLinks.readme(prefix + "/blob/main/README.md", "org/repo"));
        }
        for (String path : new String[]{"../", "%2e%2e/", "%252e%252e/", "a%2f..%2f", "%5C", "%00",
                "%0D%0A", "a\n", "\u202e", "./", "/"}) {
            assertEquals(path, root + "#readme",
                    SafeLinks.readme(root + "/blob/main/" + path + "README.md", "org/repo"));
        }
        for (String path : new String[]{"/issues", "/blob/main/LICENSE", "/blob/README.md", "/tree/main/README.md"}) {
            assertEquals(root + "#readme", SafeLinks.readme(root + path, "org/repo"));
        }
    }

    @Test public void requiresUnambiguousHttpsAuthorityAndRejectsControls() {
        for (String valid : new String[]{"https://github.com/org/repo", "HTTPS://example.org:443/a%20b",
                "https://sub.example.org/project?q=abc#top", "https://[::1]:443/"}) {
            assertTrue(valid, SafeLinks.isHttps(valid));
        }
        for (String invalid : new String[]{null, "", "http://github.com/", "javascript:alert(1)",
                "file:///abc", "intent://abc", "content://abc", "//github.com/a/b",
                "https:/abc", "https://", "https:///path", "https://@github.com",
                "https://name:pass@github.com/a", "https://github.com@evil.test/",
                "https://github.com\\@evil.test/", "https://a%40b.test/", "https://bad host/",
                "https://github.com:0/", "https://github.com:/", "https://github.com:65536/",
                "https://bad..host/", "https://-a.test/", "https://bad_host/", "https://[zzz]/",
                "https://" + "a".repeat(64) + ".example.org/",
                "https://github.com/%", " https://github.com", "https://github.com/\n",
                "https://github.com/%00", "https://github.com/%0d%0A", "https://github.com/#%09"}) {
            assertFalse(invalid, SafeLinks.isHttps(invalid));
        }
    }

    private static RepoDetail detail(String license) throws Problem {
        JsonObject obj = JsonParser.parseString("""
                {"id":1,"fullName":"example/project","repoSummary":"English dossier","descriptionZh":"公开简介",
                 "description":"其他信息","homepage":"https://example.org/private",
                 "account":"private-account","cookie":"private-cookie","note":"private-note",
                 "token":"private-token","owner":"extra-owner","userId":789}
                """).getAsJsonObject();
        if (license != null) obj.addProperty("license", license);
        return new RepoDetail(RepoJson.parse(obj));
    }

    @Test public void unknownLicenseNeverImpliesPermission() throws Problem {
        for (String license : new String[]{null, "", "  ", "NOASSERTION", "Other", "Unknown", "NONE",
                "LicenseRef-custom", "nonstandard", "允许商用", "MIT（允许商用）"}) {
            assertEquals("未知/未确认", detail(license).licenseLabel());
        }
        assertEquals("MIT", detail("MIT").licenseLabel());
        assertEquals("Apache-2.0", detail("Apache-2.0").licenseLabel());
    }

    @Test public void mapsOnlyRecognizedSpdxFamilies() throws Problem {
        for (String id : new String[]{"MIT", "apache-2.0", "ISC", "Unlicense", "BSD-3-Clause"}) {
            assertEquals(RepoDetail.LicenseFamily.PERMISSIVE, detail(id).licenseFamily());
        }
        for (String id : new String[]{"GPL-2.0-only", "AGPL-3.0-or-later"}) {
            assertEquals(RepoDetail.LicenseFamily.STRONG_COPYLEFT, detail(id).licenseFamily());
        }
        for (String id : new String[]{"LGPL-2.1", "MPL-2.0"}) {
            assertEquals(RepoDetail.LicenseFamily.WEAK_COPYLEFT, detail(id).licenseFamily());
        }
        for (String id : new String[]{null, "NOASSERTION", "GPL-custom", "MIT OR GPL-3.0", "WTFPL"}) {
            assertEquals(RepoDetail.LicenseFamily.UNVERIFIED, detail(id).licenseFamily());
        }
    }

    @Test public void cloneUsesOnlyEncodedGithubPath() throws Problem {
        assertEquals("git clone https://github.com/example/project.git", detail(null).cloneCommand());
        RepoDetail special = new RepoDetail(RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"org/project;echo$HOME","homepage":"https://example.org/"}
                """)));
        assertEquals("git clone https://github.com/org/project%3Becho%24HOME.git", special.cloneCommand());
    }

    @Test public void sharesOnlyAllowlistedPublicFieldsAndCanonicalLink() throws Problem {
        assertEquals("example/project\n公开简介\nhttps://github.com/example/project", detail(null).shareText());
        RepoDetail fallback = new RepoDetail(RepoJson.parse(JsonParser.parseString("""
                {"id":2,"fullName":"org/a+b","description":"第一行\\n第二行"}
                """)));
        assertEquals("org/a+b\n第一行 第二行\nhttps://github.com/org/a%2Bb", fallback.shareText());
        RepoDetail missing = new RepoDetail(RepoJson.parse(JsonParser.parseString("""
                {"id":3,"fullName":"org/project"}
                """)));
        assertEquals("org/project\nhttps://github.com/org/project", missing.shareText());
    }
}
