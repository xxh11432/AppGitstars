package cn.gitstars.app.data.explore;

import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import cn.gitstars.app.data.explore.ExploreQuery.Filter;
import cn.gitstars.app.data.explore.ExploreQuery.Sort;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Problem;

import static cn.gitstars.app.data.explore.ExploreQuery.DEFAULT;
import static org.junit.Assert.*;

public class ExploreRepositoryTest {
    private final Fake source = new Fake();
    private ExploreRepository.Results results;
    private ExploreRepository.Filters filters;
    private final ExploreRepository repository = new ExploreRepository(source, () -> source.now,
            value -> results = value, value -> filters = value);

    @After public void close() { repository.close(); }

    @Test public void debounceResetsAtEachEditAndKeyboardSubmitCancelsPendingTimer() {
        repository.edit("a");
        source.advance(349);
        repository.edit("　 ab 　");
        source.advance(349);
        assertTrue(source.calls.isEmpty());
        source.advance(1);
        assertEquals("ab", source.last().query.keyword());
        repository.edit("xyz");
        assertTrue(source.last().cancelled);
        repository.submit();
        assertEquals(2, source.calls.size());
        assertEquals("xyz", source.last().query.keyword());
        source.advance(500);
        assertEquals(2, source.calls.size());
    }

    @Test public void delayedSuccessAndFailureCannotReplaceNewerResultsEvenDuringDebounce() throws Problem {
        repository.apply(DEFAULT.search("first"));
        Call first = source.last();
        repository.edit("second");
        first.succeed(1, "old");
        assertTrue(results.items().isEmpty());
        assertTrue(results.loading());
        source.advance(350);
        source.last().succeed(1, "new");
        ExploreRepository.Results latest = results;
        first.succeed(1, "old");
        first.fail();
        assertSame(latest, results);
        assertEquals("sample/new", results.items().get(0).fullName());
        assertFalse(results.loading());
    }

    @Test public void draftIsIndependentAndClearingKeywordKeepsAppliedFilters() {
        repository.submit();
        ExploreQuery draft = repository.query().change(Filter.LANGUAGE, "Java").change(Filter.PLATFORM, "android");
        assertTrue(repository.query().filters().isEmpty());
        assertEquals(DEFAULT, source.last().query);
        assertThrows(UnsupportedOperationException.class, () -> draft.filters().clear());
        repository.edit("term");
        repository.apply(repository.query().withFilters(draft.filters()));
        assertEquals("term", source.last().query.keyword());
        assertEquals(2, source.last().query.filters().size());
        repository.edit("");
        assertEquals(draft, source.last().query);
        repository.apply(repository.query().change(Filter.LANGUAGE, ""));
        assertEquals("android", source.last().query.filters().get(Filter.PLATFORM));
        assertEquals(1, source.last().query.filters().size());
        source.advance(350);
        assertEquals(4, source.calls.size());
    }

    @Test public void sortFilterResetAndResubmitInvalidateInFlightPages() throws Problem {
        repository.submit();
        source.last().succeed(100, "one");
        repository.next();
        Call stale = source.last();
        assertEquals(2, stale.page);
        repository.apply(repository.query().change(Filter.TOPIC, "mobile"));
        assertTrue(stale.cancelled);
        Call filtered = source.last();
        repository.apply(repository.query().sorted(Sort.ACTIVE, true));
        assertTrue(filtered.cancelled);
        Call sorted = source.last();
        repository.apply(repository.query().withFilters(Collections.emptyMap()));
        assertTrue(sorted.cancelled);
        Call reset = source.last();
        repository.submit();
        assertTrue(reset.cancelled);
        assertEquals(1, source.last().page);
        source.last().succeed(1, "winner");
        stale.succeed(100, "late");
        reset.fail();
        assertEquals("sample/winner", results.items().get(0).fullName());
        assertTrue(results.error().isEmpty());
    }

    @Test public void metadataFailureDoesNotBlockSearchOrRetryAndFreshnessExpiresAtTenMinutes() throws Problem {
        repository.loadMeta(false);
        source.metaFailure.accept(Problem.offline());
        assertFalse(filters.error().isEmpty());
        repository.edit("available");
        source.advance(350);
        source.last().succeed(1, "result");
        assertEquals(1, results.items().size());
        repository.loadMeta(true);
        Meta meta = Meta.parse(JsonParser.parseString("""
                {"categories":[],"platforms":[],"topics":[],"languages":[]}
                """));
        source.metaSuccess.accept(meta);
        assertSame(meta, filters.meta());
        assertTrue(filters.error().isEmpty());
        source.advance(599999);
        repository.loadMeta(false);
        assertEquals(2, source.metaCalls);
        source.advance(1);
        repository.loadMeta(false);
        assertEquals(3, source.metaCalls);
        source.metaFailure.accept(Problem.offline());
        assertNull(filters.meta());
        assertFalse(filters.error().isEmpty());
        assertEquals(1, source.calls.size());
    }

    @Test public void duplicatesWithinAndAcrossPagesKeepFirstOrderAndPageTimesSizeStopsLoading() throws Problem {
        repository.submit();
        source.last().succeed(60, "a", "a", "b");
        List<Repo> original = results.items();
        repository.next();
        repository.next();
        assertEquals(2, source.calls.size());
        source.last().succeed(60, "b", "c");
        assertEquals(2, original.size());
        assertEquals(3, results.items().size());
        assertSame(original.get(1), results.items().get(1));
        repository.next();
        assertEquals(3, source.last().page);
        source.last().succeed(60, "b", "d");
        assertEquals(List.of("sample/a", "sample/b", "sample/c", "sample/d"),
                results.items().stream().map(Repo::fullName).toList());
        assertFalse(results.more());
        repository.next();
        assertEquals(3, source.calls.size());
    }

    @Test public void duplicateOnlyPageCanContinueButEmptyPageStopsRegardlessOfTotal() throws Problem {
        repository.submit();
        source.last().succeed(100, "a");
        repository.next();
        source.last().succeed(100, "a");
        assertTrue(results.more());
        repository.next();
        source.last().succeed(100);
        assertFalse(results.more());
        assertEquals(1, results.items().size());
        repository.next();
        assertEquals(3, source.calls.size());
    }

    @Test public void failedPageKeepsSnapshotAndRequiresRetryOfSamePage() throws Problem {
        repository.submit();
        source.last().fail();
        repository.retry();
        assertEquals(1, source.last().page);
        source.last().succeed(21, "a");
        List<Repo> original = results.items();
        repository.next();
        source.last().fail();
        assertSame(original, results.items());
        assertFalse(results.error().isEmpty());
        repository.next();
        assertEquals(3, source.calls.size());
        repository.retry();
        assertEquals(2, source.last().page);
        source.last().succeed(21, "b");
        assertEquals(2, results.items().size());
        assertFalse(results.more());
        assertTrue(results.error().isEmpty());
    }

    @Test public void closeIgnoresQueuedResultsAndMetadata() throws Problem {
        repository.submit();
        repository.loadMeta(false);
        var previous = results;
        var previousFilters = filters;
        repository.close();
        source.last().succeed(1, "late");
        source.metaFailure.accept(Problem.offline());
        assertTrue(source.last().cancelled);
        assertTrue(source.metaCancelled);
        assertSame(previous, results);
        assertSame(previousFilters, filters);
    }

    // Intentionally deliver cancelled callbacks, simulating already queued main-thread work.
    private static final class Call {
        final ExploreQuery query;
        final int page;
        final Consumer<ExplorePage> success;
        final Consumer<Problem> failure;
        boolean cancelled;

        Call(ExploreQuery query, int page, Consumer<ExplorePage> success, Consumer<Problem> failure) {
            this.query = query;
            this.page = page;
            this.success = success;
            this.failure = failure;
        }

        void fail() { failure.accept(Problem.offline()); }

        void succeed(long total, String... names) throws Problem {
            List<Repo> rows = new ArrayList<>();
            for (String name : names) {
                rows.add(RepoJson.parse(JsonParser.parseString(
                        "{\"id\":1,\"fullName\":\"sample/" + name + "\"}")));
            }
            success.accept(new ExplorePage(rows, total, page, 20));
        }
    }

    private static final class Fake implements ExploreRepository.Source {
        long now;
        long deadline;
        Runnable timer;
        int metaCalls;
        boolean metaCancelled;
        Consumer<Meta> metaSuccess;
        Consumer<Problem> metaFailure;
        final List<Call> calls = new ArrayList<>();

        Call last() { return calls.get(calls.size() - 1); }

        void advance(long millis) {
            now += millis;
            if (timer != null && now >= deadline) {
                Runnable action = timer;
                timer = null;
                action.run();
            }
        }

        @Override public Runnable delay(Runnable action, long millis) {
            assertNull(timer);
            timer = action;
            deadline = now + millis;
            return () -> timer = null;
        }

        @Override public Runnable page(ExploreQuery query, int page, Consumer<ExplorePage> success,
                                       Consumer<Problem> failure) {
            Call call = new Call(query, page, success, failure);
            calls.add(call);
            return () -> call.cancelled = true;
        }

        @Override public Runnable meta(Consumer<Meta> success, Consumer<Problem> failure) {
            metaCalls++;
            metaSuccess = success;
            metaFailure = failure;
            return () -> metaCancelled = true;
        }
    }
}
