package cn.gitstars.app.data.repo;

import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.List;

import cn.gitstars.app.network.Problem;

import static org.junit.Assert.*;

public class RepoJsonTest {
    @Test public void responseRoundTripsOnlyPublicFieldsIncludingOffsetFreeDates() throws Exception {
        String item = """
                {"id":9007199254740993,"fullName":"owner/sample","owner":"owner","name":"sample",
                 "repoSummary":" 简述 ","description":"描述","language":"Java","license":"MIT",
                 "stars":0,"forks":11,"watchers":12,"openIssues":13,"heatScore":14,
                 "topics":["foo","bar"],"platforms":["Android","iOS"],"platform":"Web",
                 "category":"tool","homepage":"https://example.org","defaultBranch":"main",
                 "latestReleaseTag":"v1","latestReleaseAt":"2026-05-01T12:30:00",
                 "pushedAt":"2026-06-01T00:45:00.123","createdAt":"2025-01-01T00:01:00",
                 "personalNote":"discard","unknown":{"value":"discard"}}
                """;
        Repo repo = RepoJson.parse(JsonParser.parseString(item));
        assertEquals(9007199254740993L, repo.id());
        assertEquals("owner/sample", repo.fullName());
        assertEquals("owner", repo.owner());
        assertEquals("sample", repo.name());
        assertEquals("简述", repo.summary());
        assertEquals("描述", repo.description());
        assertEquals("Java", repo.language());
        assertEquals("MIT", repo.license());
        assertEquals(Integer.valueOf(0), repo.stars());
        assertEquals(Integer.valueOf(11), repo.forks());
        assertEquals(Integer.valueOf(12), repo.watchers());
        assertEquals(Integer.valueOf(13), repo.openIssues());
        assertEquals(Integer.valueOf(14), repo.heatScore());
        assertEquals(List.of("foo", "bar"), repo.topics());
        assertEquals(List.of("Android", "iOS"), repo.displayPlatforms());
        assertEquals("Web", repo.platform());
        assertEquals("tool", repo.category());
        assertEquals("https://example.org", repo.homepage());
        assertEquals("main", repo.defaultBranch());
        assertEquals("v1", repo.latestReleaseTag());
        assertEquals("2026-05-01T12:30:00", repo.latestReleaseAt());
        assertEquals("2026-06-01T00:45:00.123", repo.pushedAt());
        assertEquals("2025-01-01T00:01:00", repo.createdAt());
        String snapshot = RepoJson.snapshot(repo);
        assertFalse(snapshot.contains("discard"));
        assertEquals(repo, RepoJson.parse(JsonParser.parseString(snapshot)));
    }

    @Test public void fallbackAndNullableCountsDoNotInventValues() throws Exception {
        List<Repo> items = RepoJson.ranking("""
                [{"id":7,"fullName":"a/b","repoSummary":"  ","description":" desc ",
                  "platforms":[null," "],"platform":"Android","forks":null,"watchers":2147483648},
                 {"id":8,"fullName":"a/c","repoSummary":null,"platforms":null}]
                """);
        Repo first = items.get(0);
        assertEquals("desc", first.summary());
        assertEquals(List.of("Android"), first.displayPlatforms());
        assertNull(first.stars());
        assertNull(first.forks());
        assertNull(first.watchers());
        assertNull(first.openIssues());
        assertNull(first.heatScore());
        assertEquals("", items.get(1).summary());
        assertTrue(items.get(1).displayPlatforms().isEmpty());
        assertTrue(items.get(1).pushedAt().isEmpty());
    }

    @Test public void fullNameDedupKeepsFirstPositionAndDoesNotResortByStars() throws Exception {
        List<Repo> rows = RepoJson.ranking("""
                [{"id":80,"fullName":"z/one","stars":1},{"id":30,"fullName":"a/two","stars":100},
                 {"id":81,"fullName":"z/one","stars":120}]
                """);
        assertEquals(2, rows.size());
        assertEquals(80, rows.get(0).id());
        assertEquals("a/two", rows.get(1).fullName());
    }

    @Test public void validEmptyPageDiffersFromInvalidIdentityOrShape() throws Exception {
        assertTrue(RepoJson.ranking("[]").isEmpty());
        for (String bad : List.of("null", "{}", "[null]", "[", "[{\"fullName\":\"a/b\"}]",
                "[{\"id\":3,\"fullName\":\"a/..\"}]", "[{\"id\":3,\"fullName\":\"a/b/c\"}]")) {
            assertThrows(Problem.class, () -> RepoJson.ranking(bad));
        }
    }
}
