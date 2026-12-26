package cn.gitstars.app.data.match;

import com.google.gson.JsonElement;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import cn.gitstars.app.data.match.MatchState.Phase;
import cn.gitstars.app.data.match.MatchState.Stage;
import cn.gitstars.app.data.match.MatchState.Status;
import cn.gitstars.app.network.Problem;

import static org.junit.Assert.*;

public class MatchStreamReducerTest {
    private final List<MatchState> snapshots = new ArrayList<>();
    private final MatchStreamReducer reducer = new MatchStreamReducer(4, snapshots::add);

    private MatchState last() { return snapshots.get(snapshots.size() - 1); }

    @Test public void bothWireSpellingsKeepOriginalConditionTypesAndGroups() throws Problem {
        String parsed = """
                {"ideaId":23,"requirement":{"goal":"sample","search_query":"android",
                  "sub_questions":["first","second"],"normalized_terms":["term"],"degraded":true,
                  "must":[{"key":"platform","value":["Android","iOS"],"note":"mobile"},
                          {"key":"stars","value":100},{"key":"ratio","value":0.125}],
                  "should":[{"key":"offline","value":false},{"key":"language","value":"Java"}],
                  "exclude":["paid"]}}
                """;
        for (String payload : List.of(parsed, parsed.replace("search_query", "searchQuery")
                .replace("sub_questions", "subQuestions").replace("normalized_terms", "normalizedTerms"))) {
            assertFalse(reducer.event("parsed", payload, ""));
            assertEquals(Long.valueOf(23), last().ideaId());
            var req = last().requirement();
            assertTrue(req.degraded());
            assertEquals("sample", req.goal());
            assertEquals("android", req.searchQuery());
            assertEquals(List.of("first", "second"), req.subQuestions());
            assertEquals(List.of("term"), req.normalizedTerms());
            assertEquals(3, req.must().size());
            assertEquals("mobile", req.must().get(0).note());
            JsonElement platforms = req.must().get(0).value();
            assertTrue(platforms.isJsonArray());
            platforms.getAsJsonArray().remove(0);
            assertEquals(2, req.must().get(0).value().getAsJsonArray().size());
            assertTrue(req.must().get(1).value().getAsJsonPrimitive().isNumber());
            assertEquals(100, req.must().get(1).value().getAsInt());
            assertEquals(0.125, req.must().get(2).value().getAsDouble(), 0);
            assertEquals(2, req.should().size());
            assertTrue(req.should().get(0).value().getAsJsonPrimitive().isBoolean());
            assertFalse(req.should().get(0).value().getAsBoolean());
            assertTrue(req.should().get(1).value().getAsJsonPrimitive().isString());
            assertEquals("Java", req.should().get(1).value().getAsString());
            assertEquals(List.of("paid"), req.exclude());
            assertThrows(UnsupportedOperationException.class, () -> req.must().clear());
        }
    }

    @Test public void missingScoreIsDistinctFromZeroAndEvidenceStaysVerbatim() throws Problem {
        reducer.event("candidate", """
                {"repo":{"fullName":"a/b"},"evidence":[{"snippet":"  verbatim  "}]}
                """, "");
        reducer.event("candidate", """
                {"repo":{"fullName":"a/c"},"fit":null}
                """, "");
        reducer.event("candidate", """
                {"repo":{"fullName":"a/d"},"fit":0}
                """, "");
        assertNull(last().candidates().get(0).percent());
        assertNull(last().candidates().get(1).percent());
        assertEquals(Integer.valueOf(0), last().candidates().get(2).percent());
        assertEquals("  verbatim  ", last().candidates().get(0).evidence().get(0).snippet());
    }

    @Test public void indexedAndExternalCandidatesPreferTranslatedDescriptions() throws Problem {
        reducer.event("candidate", """
                {"repo":{"id":7,"fullName":"a/b","description":"first","descriptionZh":"中文版",
                         "repoSummary":"dossier"},"fit":0.9}
                """, "");
        reducer.event("candidate", """
                {"repo":{"fullName":"a/c","description":"second","descriptionZh":"外部项目"},"fit":0.8}
                """, "");
        reducer.event("candidate", """
                {"repo":{"fullName":"a/d","description":"third","descriptionZh":" "},"fit":0.7}
                """, "");
        assertEquals("中文版", last().candidates().get(0).displayDescription());
        assertEquals("first", last().candidates().get(0).repo().description());
        assertFalse(last().candidates().get(1).indexed());
        assertEquals("外部项目", last().candidates().get(1).displayDescription());
        assertEquals("third", last().candidates().get(2).displayDescription());
    }

    @Test public void cacheReplayPreservesServerOrderAndUnknownIsNeverAHit() throws Problem {
        assertFalse(reducer.event("parsed", "{\"requirement\":{},\"ideaId\":null}", ""));
        assertFalse(reducer.event("candidate", """
                {"repo":{"id":9,"fullName":"sample/first","language":"Java"},"fit":0.82,
                 "breakdown":{"semantic":0.9,"coverage":0.2,"maintenance":0.7,"volume":0.5},
                 "conditions":[{"key":"a","value":true,"status":"unknown"},
                               {"key":"b","value":42,"status":"miss"},
                               {"key":"c","value":["Java"],"status":"hit"},
                               {"key":"d","value":"x","status":"new"}],
                 "risks":["risk"],"reasons":["reason"],
                 "evidence":[{"section":"A","snippet":"one","sourceUrl":"https://example.com/a"},
                             {"section":"B","snippet":"two","source_url":"https://example.com/b"},
                             {"section":"C","snippet":"three","sourceUrl":"javascript:example"},
                             {"section":"D","snippet":"  "}]}
                """, ""));
        var firstSnapshot = last();
        reducer.event("candidate", """
                {"repo":{"id":10,"fullName":"sample/second","indexed":false},"fit":0.99,
                 "evidence":[{},{"snippet":null},{"snippet":"  ","sourceUrl":"https://example.com/"}]}
                """, "");
        assertTrue(reducer.event("done", "{\"total\":2,\"tookMs\":42,\"cached\":true,\"ideaId\":12}", ""));
        assertEquals(Phase.DONE, last().phase());
        assertTrue(last().cached());
        assertEquals(42, last().tookMs());
        assertEquals(2, last().total());
        assertEquals(Long.valueOf(12), last().ideaId());
        assertEquals(1, firstSnapshot.candidates().size());
        var first = last().candidates().get(0);
        assertTrue(first.indexed());
        assertEquals("sample/first", first.fullName());
        assertEquals("Java", first.repo().language());
        assertEquals(Integer.valueOf(82), first.percent());
        assertEquals(0.5, first.breakdown().volume(), 0);
        assertEquals(Status.UNKNOWN, first.conditions().get(0).status());
        assertEquals(Status.MISS, first.conditions().get(1).status());
        assertEquals(Status.HIT, first.conditions().get(2).status());
        assertEquals(Status.UNKNOWN, first.conditions().get(3).status());
        assertTrue(first.conditions().get(2).condition().value().isJsonArray());
        assertEquals(List.of("risk"), first.risks());
        assertEquals(List.of("reason"), first.reasons());
        assertEquals(3, first.evidence().size());
        assertEquals("https://example.com/a", first.evidence().get(0).sourceUrl());
        assertEquals("https://example.com/b", first.evidence().get(1).sourceUrl());
        assertTrue(first.evidence().get(2).sourceUrl().isEmpty());
        var second = last().candidates().get(1);
        assertEquals("sample/second", second.fullName());
        assertFalse(second.indexed());
        assertTrue(second.evidence().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> last().candidates().clear());
    }

    @Test public void stageSequenceEmptySuccessAndTerminalIdempotence() throws Problem {
        assertFalse(reducer.event("future", "not JSON", ""));
        assertTrue(snapshots.isEmpty());
        reducer.event("status", "{\"stage\":\"filtering\"}", "");
        assertEquals(Stage.FILTERING, last().stage());
        reducer.event("parsed", "{\"requirement\":{\"exclude\":[\"trial\"]}}", "");
        reducer.event("status", "{\"stage\":\"retrieving\"}", "");
        assertEquals(Stage.RETRIEVING, last().stage());
        reducer.event("status", "{\"stage\":\"reranking\"}", "");
        assertEquals(Stage.RERANKING, last().stage());
        reducer.event("done", "{\"total\":0,\"cached\":false}", "");
        MatchState done = last();
        assertEquals(Phase.DONE, done.phase());
        assertEquals(0, done.total());
        assertEquals(List.of("trial"), done.requirement().exclude());
        assertNull(done.error());
        reducer.stop();
        reducer.failure(Problem.offline());
        assertTrue(reducer.event("error", "{}", ""));
        assertSame(done, last());
    }

    @Test public void malformedCriticalFieldsCannotFabricateAZeroOrAHit() {
        assertThrows(Problem.class, () -> reducer.event("parsed", "{}", ""));
        assertThrows(Problem.class, () -> reducer.event("parsed",
                "{\"requirement\":{\"must\":[{\"key\":\"a\",\"value\":{}}]}}", ""));
        assertThrows(Problem.class, () -> reducer.event("candidate",
                "{\"repo\":{\"fullName\":\"../bad\"},\"fit\":1}", ""));
        assertThrows(Problem.class, () -> reducer.event("candidate",
                "{\"repo\":{\"id\":1,\"fullName\":\"sample/card\"},\"fit\":88}", ""));
        assertThrows(Problem.class, () -> reducer.event("done", "{}", ""));
        assertThrows(Problem.class, () -> reducer.event("done", "{\"total\":1}", ""));
        assertTrue(snapshots.isEmpty());
    }
}
