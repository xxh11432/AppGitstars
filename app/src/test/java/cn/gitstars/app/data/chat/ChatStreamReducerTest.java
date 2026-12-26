package cn.gitstars.app.data.chat;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import cn.gitstars.app.data.chat.ChatStreamReducer.Answer;
import cn.gitstars.app.network.Problem;

import static cn.gitstars.app.data.chat.ChatStreamReducer.Phase.*;
import static org.junit.Assert.*;

public class ChatStreamReducerTest {
    private final List<Answer> snapshots = new ArrayList<>();
    private final List<Runnable> scheduled = new ArrayList<>();
    private final ChatStreamReducer reducer = create(null);

    private ChatStreamReducer create(Answer prior) {
        return new ChatStreamReducer(null, prior, snapshots::add, (ms, task) -> {
            assertEquals(50, ms);
            scheduled.add(task);
        });
    }

    private Answer last() { return snapshots.get(snapshots.size() - 1); }

    @Test public void burstCoalescesAndTerminalForcesAllWhitespaceAndText() throws Exception {
        assertEquals(CONNECTING, reducer.snapshot(null).phase());
        for (int i = 0; i < 120; i++) reducer.event("delta", "{\"text\":\" 字 \"}", "");
        assertEquals(1, scheduled.size());
        assertTrue(snapshots.isEmpty());
        scheduled.remove(0).run();
        assertEquals(RECEIVING, last().phase());
        assertEquals(" 字 ".repeat(120), last().text());
        reducer.event("delta", "{\"text\":\"\\n尾\"}", "");
        assertTrue(reducer.event("done", "{\"conversationId\":42,\"tookMs\":55}", ""));
        scheduled.remove(0).run();
        reducer.failure(Problem.offline());
        reducer.stop();
        reducer.event("error", "{}", "");
        reducer.event("delta", "{\"text\":\"ignored\"}", "");
        assertEquals(2, snapshots.size());
        assertEquals(DONE, last().phase());
        assertEquals(" 字 ".repeat(120) + "\n尾", last().text());
        assertEquals(Long.valueOf(42), last().conversationId());
        assertEquals(55, last().tookMs());
    }

    @Test public void replayRebuildsTextAndEvidence() throws Exception {
        reducer.event("delta", "{\"text\":\"ab\"}", "");
        reducer.failure(Problem.offline());
        ChatStreamReducer retry = create(last());
        assertEquals("ab", retry.snapshot(null).text());
        retry.event("meta", "{\"conversationId\":5,\"requestId\":\"req-1\",\"resumed\":true,\"replay\":true}", "");
        retry.event("delta", "{\"text\":\"abc\"}", "");
        retry.event("done", "{}", "");
        assertEquals("abc", last().text());
        assertTrue(last().replay() && last().resumed());
        assertEquals("req-1", last().requestId());
        assertEquals(Long.valueOf(5), last().conversationId());
    }

    @Test public void progressAndCardMetricsFollowStreamEvidence() throws Exception {
        assertEquals(ChatStreamReducer.Step.UNDERSTAND, reducer.snapshot(null).step());
        reducer.event("status", "{\"stage\":\"calling_tool\"}", "");
        assertEquals(ChatStreamReducer.Step.RETRIEVE, reducer.snapshot(null).step());
        reducer.event("repos", """
                {"items":[{"fullName":"owner/repo","language":"Go","stars":0},
                          {"fullName":"owner/other","language":false,"stars":999999999999}]}
                """, "");
        reducer.event("repos", "{\"items\":[{\"fullName\":\"owner/repo\"}]}", "");
        reducer.event("delta", "{\"text\":\"answer\"}", "");
        var answer = reducer.snapshot(null);
        assertEquals(ChatStreamReducer.Step.ANSWER, answer.step());
        assertEquals("Go", answer.repos().get(0).language());
        assertEquals(Integer.valueOf(0), answer.repos().get(0).stars());
        assertEquals("", answer.repos().get(1).language());
        assertNull(answer.repos().get(1).stars());
    }

    @Test public void toolParametersStayPrivateAndReferencesMergeImmutably() throws Exception {
        reducer.event("status", "{\"stage\":\"calling_tool\"}", "");
        scheduled.remove(0).run();
        assertEquals("正在检索", last().progress());
        reducer.event("tool", "{\"ok\":true,\"args\":\"private\"}", "");
        reducer.event("repos", "{\"items\":[{\"fullName\":\"a/b\",\"description\":\"test\",\"indexed\":false}]}", "");
        scheduled.remove(0).run();
        Answer prior = last();
        assertFalse(prior.progress().contains("private"));
        assertTrue(prior.repos().get(0).external());
        reducer.event("repos", "{\"items\":[{\"fullName\":\"A/B\",\"indexed\":true},{\"fullName\":\"c/d\"}]}", "");
        reducer.event("done", "{}", "");
        assertEquals(1, prior.repos().size());
        assertEquals(2, last().repos().size());
        assertFalse(last().repos().get(0).external());
        assertEquals("test", last().repos().get(0).description());
        assertThrows(UnsupportedOperationException.class, () -> last().repos().clear());
    }

    @Test public void partialReferencesKeepTranslationsAndOriginalsIndependently() throws Exception {
        reducer.event("repos", """
                {"items":[{"fullName":"a/b","description":"original","descriptionZh":" 中文简介 "},
                          {"fullName":"c/d","description":"fallback","descriptionZh":"  "}]}
                """, "");
        reducer.event("repos", """
                {"items":[{"fullName":"A/B","description":"updated","descriptionZh":null}]}
                """, "");
        reducer.event("done", "{}", "");
        assertEquals("中文简介", last().repos().get(0).displayDescription());
        assertEquals("updated", last().repos().get(0).description());
        assertEquals("fallback", last().repos().get(1).displayDescription());
    }

    @Test public void errorIsTerminalAndPreservesPartialOnFailedReconnect() throws Exception {
        reducer.event("delta", "{\"text\":\"kept\"}", "");
        reducer.event("error", "{\"code\":\"quota_exceeded\",\"used\":3,\"limit\":3}", "");
        reducer.event("done", "{}", "");
        reducer.stop();
        assertEquals(1, snapshots.size());
        assertEquals(FAILED, last().phase());
        assertTrue(last().error().display().contains("3/3"));
        create(last()).failure(Problem.offline());
        assertEquals(INTERRUPTED, last().phase());
        assertEquals("kept", last().text());
    }

    @Test public void cancelFlushesBeforeScheduledEmissionAndRejectsLateEvents() throws Exception {
        reducer.event("meta", "{\"conversationId\":null}", "");
        reducer.event("delta", "{\"text\":\"partial\"}", "");
        reducer.stop();
        reducer.failure(Problem.offline());
        scheduled.remove(0).run();
        assertEquals(1, snapshots.size());
        assertEquals(CANCELLED, last().phase());
        assertNull(last().conversationId());
        assertNull(last().error());
        assertEquals("partial", last().text());
    }

    @Test public void malformedCriticalPayloadCannotComplete() {
        assertThrows(Problem.class, () -> reducer.event("delta", "{\"text\":false}", ""));
        assertThrows(Problem.class, () -> reducer.event("repos", "{}", ""));
        assertThrows(Problem.class, () -> reducer.event("done", "[]", ""));
        assertThrows(Problem.class, () -> reducer.event("meta", "{\"conversationId\":\"bad\"}", ""));
    }
}
