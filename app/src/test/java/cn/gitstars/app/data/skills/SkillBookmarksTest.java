package cn.gitstars.app.data.skills;

import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.Arrays;

import cn.gitstars.app.data.MemoryDeviceStore;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.interview.LocalInterviewRepository;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;

import static org.junit.Assert.*;

public class SkillBookmarksTest {
    private Repo skill(String name) throws Exception {
        return RepoJson.parse(JsonParser.parseString("""
                {"id":7,"fullName":"%s","poolType":"skill","skillKind":"skill_pack",
                 "description":"cursorless and codex42","topics":["gemini-cli"],
                 "repoSummary":"为 Claude 编写","privateField":"not for snapshots"}
                """.formatted(name)));
    }

    @Test public void snapshotsAreLocalAllowlistedAndSurviveReopening() throws Exception {
        var store = new MemoryDeviceStore();
        var first = new SkillBookmarks(store);
        var skill = skill("Studio/Tools");
        assertFalse(first.contains(skill.fullName()));
        first.toggle(skill);
        var reopened = new SkillBookmarks(store);
        assertEquals(1, reopened.count());
        assertTrue(reopened.contains("STUDIO/tools"));
        assertEquals(skill, reopened.all().get(0));
        assertFalse(store.get("studio/tools").contains("privateField"));
        assertNotEquals(LocalInterviewRepository.FILE, SkillBookmarks.FILE);
        assertEquals(0, new SkillBookmarks(new MemoryDeviceStore()).count());
        reopened.toggle(skill("studio/tools"));
        assertEquals(0, first.count());
        assertTrue(first.all().isEmpty());
    }

    @Test public void malformedAndSwappedRecordsNeverReachTheList() throws Exception {
        var store = new MemoryDeviceStore();
        var bookmarks = new SkillBookmarks(store);
        bookmarks.toggle(skill("studio/tools"));
        store.put("studio/other", store.get("studio/tools"));
        store.put("bad/entry", "{");
        assertEquals(1, bookmarks.all().size());
        assertFalse(bookmarks.contains("../tools"));
    }

    @Test public void hostMentionsRespectBoundariesAndCloneUsesEncodedGithubPath() throws Exception {
        var repo = skill("Cursor/codex-tips");
        assertEquals(Arrays.asList("Claude", "Cursor", "Codex", "Gemini"), SkillInfo.hosts(repo));
        assertEquals(Arrays.asList("Claude", "Gemini"), SkillInfo.hosts(skill("plain/tools")));
        assertEquals("git clone https://github.com/Cursor/codex-tips.git", new RepoDetail(repo).cloneCommand());
        assertEquals("git clone https://github.com/o/r%3B%24%28x%29.git",
                new RepoDetail(skill("o/r;$(x)")).cloneCommand());
    }
}
