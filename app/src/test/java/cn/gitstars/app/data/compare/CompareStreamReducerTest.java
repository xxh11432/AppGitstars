package cn.gitstars.app.data.compare;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import cn.gitstars.app.data.compare.CompareState.Key;
import cn.gitstars.app.network.Problem;

import static cn.gitstars.app.data.compare.CompareState.Phase.*;
import static org.junit.Assert.*;

public class CompareStreamReducerTest {
    static final List<String> REPOS = List.of("One/a", "two/B");
    static final String PLAN = """
            {"schemaVersion":"v1","cached":true,"dimensions":[{"key":"deploy","label":"部署方式"}],
            "repos":[{"fullName":"two/B","id":2},{"fullName":"One/a","id":1}]}
            """;
    static final String CELL = """
            {"dimensionKey":"deploy","repoKey":"One/a","value":"sample","confidence":0.75,
            "evidence":[{"section":"Setup","snippet":"excerpt","sourceUrl":"https://example.org/a","chunkType":"readme"}]}
            """;
    private CompareState last;
    private final CompareStreamReducer reducer = new CompareStreamReducer(1, REPOS, value -> last = value);

    @Test public void shuffledTwoByEightWithReplacementKeepsPlanOrderAndImmutableSnapshots() {
        List<String> dimensions = List.of("risks", "deploy", "license", "positioning", "features",
                "activity", "extensibility", "tech_stack");
        List<String> rows = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        for (String key : dimensions) {
            rows.add("{\"key\":\"" + key + "\",\"label\":\"label-" + key + "\"}");
            for (String repo : REPOS) cells.add(CELL.replace("deploy", key).replace("One/a", repo));
        }
        String plan = PLAN.replace("{\"key\":\"deploy\",\"label\":\"部署方式\"}", String.join(",", rows));
        assertFalse(reducer.event("plan", plan, ""));
        assertEquals("label-risks", last.plan().dimensions().get(0).label());
        assertEquals("tech_stack", last.plan().dimensions().get(7).key());
        assertEquals(List.of("two/B", "One/a"), last.plan().repos());
        assertEquals("v1", last.plan().schemaVersion());
        assertTrue(last.plan().cached());
        Collections.shuffle(cells, new Random(17));
        for (String cell : cells) assertFalse(reducer.event("cell", cell, ""));
        CompareState before = last;
        assertEquals(16, before.cells().size());
        assertTrue(before.identical(before.plan().dimensions().get(1)));
        reducer.event("cell", CELL.replace("sample", "updated").replace("0.75", "0.4")
                .replace("https://", "http://"), "");
        var target = new Key("deploy", "One/a");
        assertEquals("sample", before.cells().get(target).display());
        assertEquals("https://example.org/a", before.cells().get(target).evidence().get(0).sourceUrl());
        assertEquals("updated", last.cells().get(target).display());
        assertEquals(0.4, last.cells().get(target).confidence(), 0);
        assertEquals("", last.cells().get(target).evidence().get(0).sourceUrl());
        assertFalse(last.identical(last.plan().dimensions().get(1)));
        assertThrows(UnsupportedOperationException.class, last.cells()::clear);
        reducer.event("verdict", "{\"recommended\":[\"two/B\"],\"reasons\":[\"sample\"]}", "");
        assertTrue(reducer.event("done", """
                {"comparisonId":19,"cached":true,"generatedAt":"2026-12-25","tookMs":41}
                """, ""));
        assertTrue(last.saved());
        assertEquals(16, last.cells().size());
        assertFalse(last.incomplete());
        assertEquals("2026-12-25", last.generatedAt());
        assertEquals(41, last.tookMs());
        assertEquals(List.of("sample"), last.verdict().reasons());
        reducer.failure(Problem.offline());
        reducer.stop();
        assertEquals(DONE, last.phase());
    }

    @Test public void noEvidenceAndBlankSnippetsNeverBecomeFactsOrHideRows() {
        reducer.event("plan", PLAN, "");
        reducer.event("cell", CELL.replace("excerpt", "　 "), "");
        reducer.event("cell", """
                {"dimensionKey":"deploy","repoKey":"two/B","confidence":1,"value":"sample","evidence":[]}
                """, "");
        for (var cell : last.cells().values()) assertEquals("信息不足", cell.display());
        assertFalse(last.identical(last.plan().dimensions().get(0)));
        reducer.event("verdict", "{\"recommended\":[],\"caveats\":[\"check\"]}", "");
        assertTrue(last.verdict().recommended().isEmpty());
        assertEquals(List.of("check"), last.verdict().caveats());
        assertTrue(last.incomplete());
    }

    @Test public void failedThirdRepoAndMissingSaveIdLeaveOtherEvidenceVisible() {
        var three = new CompareStreamReducer(2, List.of("One/a", "two/B", "test/c"), value -> last = value);
        three.event("plan", PLAN.replace("\"repos\":[", "\"repos\":[{\"fullName\":\"test/c\"},"), "");
        three.event("cell", CELL, "");
        three.event("cell", CELL.replace("One/a", "two/B"), "");
        three.event("cell", """
                {"dimensionKey":"deploy","repoKey":"test/c","value":"信息不足","confidence":0,"evidence":[]}
                """, "");
        three.event("verdict", "{\"recommended\":[],\"caveats\":[\"check\"]}", "");
        three.event("done", "{\"comparisonId\":null,\"cached\":false}", "");
        assertEquals(DONE, last.phase());
        assertTrue(last.incomplete());
        assertFalse(last.saved());
        assertFalse(last.cached());
        assertEquals("excerpt", last.cells().get(new Key("deploy", "two/B")).evidence().get(0).snippet());
        assertEquals("sample", last.cells().get(new Key("deploy", "One/a")).display());
    }

    @Test public void invalidIdsAreNotSavedEvenOnCacheHit() {
        for (String id : List.of("null", "-1", "0", "1.1", "\"34\"", "false", "{}", "9223372036854775808")) {
            var attempt = new CompareStreamReducer(1, REPOS, value -> last = value);
            attempt.event("plan", PLAN, "");
            attempt.event("done", "{\"comparisonId\":" + id + "}", "");
            assertEquals(DONE, last.phase());
            assertTrue(last.cached());
            assertNull(last.comparisonId());
            assertFalse(last.saved());
        }
    }

    @Test public void unknownVersionStopsWithUpgradeHint() {
        assertFalse(reducer.event("future", "not json", ""));
        assertTrue(reducer.event("plan", PLAN.replace("v1", "v2"), ""));
        assertEquals(FAILED, last.phase());
        assertTrue(last.error().display().contains("升级"));
        assertNull(last.plan());
    }

    @Test public void malformedKeyDoesNotDiscardExistingCellOrAllowLateEvents() {
        reducer.event("plan", PLAN, "");
        reducer.event("cell", CELL, "");
        assertTrue(reducer.event("cell", CELL.replace("deploy", "unknown"), ""));
        assertTrue(reducer.event("done", "{\"comparisonId\":9}", ""));
        assertEquals(FAILED, last.phase());
        assertEquals(1, last.cells().size());
        assertFalse(last.saved());
    }
}
