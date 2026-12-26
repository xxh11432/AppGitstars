package cn.gitstars.app.data.interview;

import org.junit.Test;

import java.util.HashSet;

import cn.gitstars.app.data.MemoryDeviceStore;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.interview.InterviewRepository.Filter;
import cn.gitstars.app.data.interview.InterviewRepository.Order;
import cn.gitstars.app.data.interview.InterviewRepository.Tab;

import static org.junit.Assert.*;

public class LocalInterviewRepositoryTest {
    private final MemoryDeviceStore store = new MemoryDeviceStore();
    private final LocalInterviewRepository repo = new LocalInterviewRepository(store);
    private final InterviewBank java = repo.bank("java-hot");

    @Test public void everyTopicHasCompleteUniquelyIdentifiedPracticeMaterial() {
        var banks = repo.banks("热门", "");
        assertEquals(20, banks.size());
        var ids = new HashSet<String>();
        for (var bank : banks) {
            assertSame(bank, repo.bank(bank.id()));
            assertFalse(bank.categories().isEmpty());
            assertTrue(bank.name(), bank.questions().size() >= 2 && bank.questions().size() <= 6);
            for (var q : bank.questions()) {
                assertTrue(ids.add(q.id()));
                assertEquals(bank.id(), q.bankId());
                assertFalse(q.title().isEmpty());
                assertFalse(q.answer().isEmpty());
                assertFalse(q.followUp().isEmpty());
                assertNotNull(q.difficulty());
                assertTrue(q.points().size() >= 2);
                assertTrue(q.checks().size() >= 2);
                // Four system design prompts intentionally have no associated repository.
                if (q.fullName().isEmpty()) assertEquals("sysdesign", bank.id());
                else assertTrue(q.fullName(), SafeLinks.validName(q.fullName()));
            }
        }
        for (String id : new String[]{"java-hot", "ai-agent", "skill-rag", "spring", "golang",
                "sysdesign", "frontend", "mysql", "redis"}) assertTrue(id, repo.bank(id).questions().size() >= 4);
        assertEquals(80, ids.size());
        assertEquals(ids.size(), repo.total());
    }

    @Test public void searchMatchesBankTagsTitlesAndRespectsTabAndCategory() {
        assertEquals(1, repo.banks("Java", "  JAVA 热题 ").size());
        assertTrue(repo.banks("Go", "Java 热题").isEmpty());
        assertTrue(repo.banks("", "校招热题").contains(java));
        assertEquals(1, repo.search(Tab.GRID, "", "线程池队列持续增长").size());
        assertTrue(repo.search(Tab.FUNDAMENTALS, "", "线程池队列持续增长").isEmpty());
        var scenarios = repo.search(Tab.SCENARIOS, "", "");
        var basics = repo.search(Tab.FUNDAMENTALS, "", "");
        assertFalse(scenarios.isEmpty());
        assertFalse(basics.isEmpty());
        assertTrue(scenarios.stream().allMatch(InterviewQuestion::scenario));
        assertTrue(basics.stream().noneMatch(InterviewQuestion::scenario));
        assertEquals(repo.total(), scenarios.size() + basics.size());
    }

    @Test public void orderAndFiltersUseSavedStatesWithoutChangingTheBank() {
        var first = java.questions().get(0);
        var second = java.questions().get(1);
        repo.save(first, QuestionProgress.EMPTY.toggleSaved().rate(Mastery.MASTERED));
        repo.save(second, QuestionProgress.EMPTY.toggleMarked().rate(Mastery.UNSURE));
        assertEquals(first, repo.questions(java, Filter.SAVED, Order.DEFAULT).get(0));
        assertEquals(second, repo.questions(java, Filter.MARKED, Order.DEFAULT).get(0));
        assertEquals(1, repo.questions(java, Filter.MASTERED, Order.DEFAULT).size());
        assertEquals(5, repo.questions(java, Filter.TODO, Order.DEFAULT).size());
        assertEquals(2, repo.questions(java, Filter.FEATURED, Order.DEFAULT).size());
        assertEquals(second, repo.questions(java, Filter.ALL, Order.HARD_FIRST).get(0));
        assertEquals(first, repo.questions(java, Filter.ALL, Order.EASY_FIRST).get(0));
        assertEquals(java.questions(), repo.questions(java, Filter.ALL, Order.DEFAULT));
    }

    @Test public void reopeningRestoresChecksRatingsPositionsAndDismissalForThatPosition() {
        var q = java.questions().get(1);
        var other = repo.bank("redis").questions().get(0);
        assertNull(repo.last());
        assertFalse(repo.reminderVisible());
        var p = repo.progress(q).toggleCheck(1).toggleSaved().toggleMarked().rate(Mastery.MASTERED);
        repo.save(q, p);
        repo.visit(q);
        assertTrue(repo.reminderVisible());
        repo.dismissReminder();
        var reopened = new LocalInterviewRepository(store);
        assertEquals(p, reopened.progress(q));
        assertTrue(reopened.progress(q).checked(1));
        assertFalse(reopened.progress(q).checked(0));
        assertEquals(1, reopened.mastered(java));
        assertEquals(1, reopened.mastered());
        assertEquals(q, reopened.last());
        assertFalse(reopened.reminderVisible());
        reopened.visit(other);
        assertEquals(q, repo.resume(java));
        assertEquals(other, repo.last());
        assertTrue(repo.reminderVisible());
        repo.save(q, p.rate(Mastery.FORGOT));
        assertEquals(0, repo.mastered());
        store.put("last", "gone/missing");
        store.put("q:" + q.id(), "true,false,BAD,3");
        assertNull(repo.last());
        assertEquals(QuestionProgress.EMPTY, repo.progress(q));
    }
}
