package cn.gitstars.app.data.repo;

import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.List;

import cn.gitstars.app.network.Problem;

import static org.junit.Assert.*;

public class RepoJsonTest {
    @Test public void catalogV2RoundTripsOnlyKnownFieldsAndKeepsExplicitFalseAndZero() throws Exception {
        Repo repo = RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"a/b","poolType":"skill","track":"agent",
                 "tracks":[" agent ",null,"backend","agent",42,{"private":"discard"}],
                 "skillKind":"skill_pack","difficulty":"intermediate","deployMode":"docker-compose",
                 "learnScore":0,"isHotFeatured":true,"sizeKb":4294967296,"isFork":false,
                 "isTemplate":true,"hasDockerCompose":true,"localSignals":{
                    "hasDockerCompose":false,"hasDockerfile":true,"hasEnvExample":false,
                    "hasManifest":true,"hasTests":false,"hasReadmeSetup":true,"secret":"discard"},
                 "deltaSource":"pending","velocityScore":17,"inCatalog":false,"catalogVersion":2,
                 "privateNote":"discard"}
                """));
        assertEquals("skill", repo.poolType());
        assertEquals("agent", repo.track());
        assertEquals(List.of("agent", "backend"), repo.tracks());
        assertThrows(UnsupportedOperationException.class, () -> repo.tracks().add("fullstack"));
        assertEquals("skill_pack", repo.skillKind());
        assertEquals("intermediate", repo.difficulty());
        assertEquals("docker-compose", repo.deployMode());
        assertEquals(Integer.valueOf(0), repo.learnScore());
        assertEquals(Boolean.TRUE, repo.isHotFeatured());
        assertEquals(Long.valueOf(4294967296L), repo.sizeKb());
        assertEquals(Boolean.FALSE, repo.isFork());
        assertEquals(Boolean.TRUE, repo.isTemplate());
        assertEquals(Boolean.TRUE, repo.hasDockerCompose());
        assertEquals(new Repo.LocalSignals(false, true, false, true, false, true), repo.localSignals());
        assertEquals("pending", repo.deltaSource());
        assertEquals(Integer.valueOf(17), repo.velocityScore());
        assertEquals(Boolean.FALSE, repo.inCatalog());
        assertEquals(Integer.valueOf(2), repo.catalogVersion());
        String snapshot = RepoJson.snapshot(repo);
        assertFalse(snapshot.contains("discard"));
        assertEquals(repo, RepoJson.parse(JsonParser.parseString(snapshot)));
    }

    @Test public void invalidCatalogValuesFallBackToLegacySnapshotDefaults() throws Exception {
        Repo legacy = RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"a/b","stars":5}
                """));
        assertTrue(legacy.tracks().isEmpty());
        assertEquals("", legacy.poolType());
        assertNull(legacy.localSignals());
        assertNull(legacy.isFork());
        assertNull(legacy.sizeKb());
        assertNull(legacy.learnScore());
        Repo malformed = RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"a/b","stars":5,"poolType":false,"track":22,"tracks":"agent",
                 "skillKind":{},"difficulty":[],"deployMode":null,"learnScore":2147483648,
                 "isHotFeatured":"true","sizeKb":9223372036854775808,"isFork":0,"isTemplate":[],
                 "hasDockerCompose":{},"localSignals":false,"deltaSource":1,"velocityScore":3.5,
                 "inCatalog":null,"catalogVersion":"2"}
                """));
        assertEquals(legacy, malformed);
        Repo partial = RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"a/b","localSignals":{"hasTests":false,"hasManifest":"true"}}
                """));
        assertEquals(new Repo.LocalSignals(null, null, null, null, false, null), partial.localSignals());
    }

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
        assertEquals("简述", repo.repoSummary());
        assertEquals("", repo.descriptionZh());
        assertEquals("描述", repo.displayDescription());
        assertEquals("描述", repo.summary());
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

    @Test public void translatedDescriptionSurvivesPublicCacheWithoutReplacingTheOriginal() throws Exception {
        Repo repo = RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"a/b","description":"GitHub intro","descriptionZh":" 中文简介 ",
                 "repoSummary":"English dossier"}
                """));
        assertEquals("中文简介", repo.descriptionZh());
        assertEquals("中文简介", repo.displayDescription());
        assertEquals("中文简介", repo.summary());
        assertEquals("GitHub intro", repo.description());
        assertEquals("English dossier", repo.repoSummary());
        assertEquals(repo, RepoJson.parse(JsonParser.parseString(RepoJson.snapshot(repo))));
    }

    @Test public void blankOrInvalidTranslationFallsBackToOriginalThenDossier() throws Exception {
        for (Repo repo : RepoJson.ranking("""
                [{"id":1,"fullName":"a/b","description":"intro","descriptionZh":null},
                 {"id":2,"fullName":"a/c","description":"intro","descriptionZh":" 　","repoSummary":"dossier"},
                 {"id":3,"fullName":"a/d","description":"intro","descriptionZh":false}]
                """)) {
            assertEquals("", repo.descriptionZh());
            assertEquals("intro", repo.displayDescription());
            assertEquals("intro", repo.summary());
        }
        Repo onlySummary = RepoJson.parse(JsonParser.parseString("""
                {"id":4,"fullName":"a/e","repoSummary":"dossier"}
                """));
        assertEquals("", onlySummary.displayDescription());
        assertEquals("dossier", onlySummary.summary());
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
