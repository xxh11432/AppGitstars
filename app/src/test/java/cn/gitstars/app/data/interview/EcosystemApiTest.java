package cn.gitstars.app.data.interview;

import com.google.gson.JsonParser;

import org.junit.Test;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.data.skills.SkillBookmarkApi;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import okhttp3.mockwebserver.MockResponse;

import static org.junit.Assert.*;

public class EcosystemApiTest {
    @Test public void anonymousOnlyAccessesPublicCatalog() throws Exception {
        try (var f = new AuthFixture()) {
            Api api = new Api(f.origin());
            InterviewApi interviews = new InterviewApi(api);
            SkillBookmarkApi skills = new SkillBookmarkApi(api);
            assertThrows(Problem.class, interviews::state);
            assertThrows(Problem.class, () -> interviews.last("java", "sample", false));
            assertThrows(Problem.class, () -> interviews.save("sample", QuestionProgress.EMPTY));
            assertThrows(Problem.class, skills::list);
            assertThrows(Problem.class, () -> skills.save("owner/skill", true));
            assertEquals(0, f.server.getRequestCount());
            f.server.enqueue(new MockResponse().setHeader("Content-Type", "application/json").setBody("""
                    [{"id":"java","name":"Java","tags":["Java"],"questionCount":1}]
                    """));
            f.server.enqueue(new MockResponse().setHeader("Content-Type", "application/json").setBody("""
                    [{"id":"sample","bankId":"java","title":"test","difficulty":"EASY","sourceKind":"bagu",
                      "tags":[],"quickAnswer":"answer","oralChecklist":["point"],"bullets":["idea"]}]
                    """));
            assertEquals("sample", interviews.banks().get(0).questions().get(0).id());
            assertEquals("/api/interview/banks", f.server.takeRequest().getPath());
            assertEquals("/api/interview/banks/java/questions", f.server.takeRequest().getPath());
            f.server.enqueue(new MockResponse().setResponseCode(401));
            assertEquals(401, assertThrows(Problem.class, interviews::banks).status);
            api.close(false);
        }
    }

    @Test public void authenticatedWritesUseSameOriginCsrfAndBackendVocabulary() throws Exception {
        try (var f = new AuthFixture()) {
            Api api = new Api(f.origin());
            f.anonymous();
            api.csrf();
            f.take("csrf");
            InterviewApi interviews = new InterviewApi(api);
            SkillBookmarkApi skills = new SkillBookmarkApi(api);
            f.server.enqueue(AuthFixture.json(200, Json.body("questionId", "q")));
            f.server.enqueue(AuthFixture.json(200, Json.body("lastQuestionId", "q")));
            f.server.enqueue(AuthFixture.json(200, Json.body("fullName", "org/tool.md")));
            f.server.enqueue(AuthFixture.json(200, Json.body("ok", "true")));
            interviews.save("q", new QuestionProgress(true, true, Mastery.UNSURE, 5));
            interviews.last("java", "q", true);
            skills.save("org/tool.md", true);
            skills.save("org/tool.md", false);
            assertThrows(Problem.class, () -> skills.save("org/..", true));
            int index = 0;
            for (String path : new String[]{"interview/progress/q", "interview/last",
                    "skills/bookmarks/org/tool.md", "skills/bookmarks/org/tool.md"}) {
                var req = f.server.takeRequest();
                assertEquals("/api/me/" + path, req.getPath());
                assertEquals(index == 3 ? "DELETE" : "PUT", req.getMethod());
                assertTrue(f.token.equals(req.getHeader("X-XSRF-TOKEN")));
                assertTrue(req.getHeader("Cookie").contains(f.session));
                if (index++ == 0) {
                    var body = JsonParser.parseString(req.getBody().readUtf8()).getAsJsonObject();
                    assertEquals("FUZZY", Json.str(body, "mastery"));
                    assertEquals("[0,2]", body.get("checkedPoints").toString());
                }
            }
            api.close(false);
        }
    }
}
