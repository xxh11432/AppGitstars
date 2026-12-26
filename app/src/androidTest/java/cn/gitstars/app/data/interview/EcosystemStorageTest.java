package cn.gitstars.app.data.interview;

import android.database.DatabaseUtils;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.Collections;

import cn.gitstars.app.data.repo.PublicCache;

import static org.junit.Assert.*;

public class EcosystemStorageTest {
    @Test public void dirtyLocalEditsWinAndPendingWritesAreIsolatedByAccount() {
        try (var cache = new PublicCache(ApplicationProvider.getApplicationContext(), null)) {
            var db = cache.getWritableDatabase();
            String id = "java-hot-equals";
            var value = new QuestionProgress(true, true, Mastery.UNSURE, 3);
            InterviewSql.save(db, "java-hot", id, value, 1);
            InterviewSql.visit(db, "java-hot", id, true, true);
            EcosystemSync.switchProfile(db, 42);
            EcosystemSync.mergeSkills(db, Collections.singletonMap("owner/project", 17L));
            var state = JsonParser.parseString("""
                    {"progress":[{"questionId":"java-hot-equals","bankId":"java-hot","favorite":false,
                    "flagged":false,"mastery":"MASTERED","checkedPoints":[1]}],"lastBankId":"java-hot",
                    "lastQuestionId":"java-hot-pool","resumeDismissed":false}
                    """).getAsJsonObject();
            EcosystemSync.mergeState(db, state);
            assertEquals(value, InterviewSql.progress(db, id));
            assertEquals(id, InterviewSql.meta(db, "lastQuestionId"));
            EcosystemSync.switchProfile(db, 0);
            assertEquals(0, DatabaseUtils.queryNumEntries(db, "skill_bookmarks"));
            EcosystemSync.switchProfile(db, 7);
            assertEquals(QuestionProgress.EMPTY, InterviewSql.progress(db, id));
            assertEquals("", InterviewSql.meta(db, "lastQuestionId"));
            EcosystemSync.mergeState(db, state);
            assertEquals(Mastery.MASTERED, InterviewSql.progress(db, id).mastery());
            assertEquals("java-hot-pool", InterviewSql.meta(db, "lastQuestionId"));
            EcosystemSync.switchProfile(db, 42);
            assertEquals(1, DatabaseUtils.queryNumEntries(db, "skill_bookmarks"));
            assertEquals(value, InterviewSql.progress(db, id));
            assertEquals(id, InterviewSql.meta(db, "lastQuestionId"));
            assertEquals("1", InterviewSql.meta(db, "resumeDismissed"));
        }
    }
}
