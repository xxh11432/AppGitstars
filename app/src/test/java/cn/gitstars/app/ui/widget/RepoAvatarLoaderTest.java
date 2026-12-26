package cn.gitstars.app.ui.widget;

import org.junit.Test;

import static org.junit.Assert.*;

public class RepoAvatarLoaderTest {
    @Test public void constructsOnlyGithubOwners() {
        assertEquals("https://github.com/owner-1.png?size=96", RepoAvatarLoader.url("Owner-1/.github").toString());
        for (String name : new String[]{null, "", "../repo", "a/..", "owner/a/b", "a%2fb/r", "a/%2e%2e",
                "https://evil.example/x", "x?y/r", "a@b/r", "a/b#x"}) assertNull(name, RepoAvatarLoader.url(name));
    }

    @Test public void permitsOnlyHttpsAvatarCdnRedirects() {
        String good = "https://avatars.githubusercontent.com/u/123?s=96&v=4";
        for (int status : new int[]{301, 302, 303, 307, 308})
            assertEquals(good, RepoAvatarLoader.redirect(status, good).toString());
        assertNull(RepoAvatarLoader.redirect(304, good));
        for (String bad : new String[]{null, "/u/1", good.replace("https", "http"), good.replace(".com", ".com.evil"),
                good.replace(".com", ".com:4430"), good.replace("/u/", "/../"), good.replace("/u/", "/%2e%2e/"),
                good.replace("https://", "https://user@"), "https://github.com/user.png"})
            assertNull(bad, RepoAvatarLoader.redirect(302, bad));
    }
}
