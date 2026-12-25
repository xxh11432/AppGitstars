package cn.gitstars.app.data.repo;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.data.repo.RankRepository.Snapshot;
import cn.gitstars.app.data.repo.RankRepository.State;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.SocketPolicy;

import static cn.gitstars.app.data.repo.RankApiTest.json;
import static org.junit.Assert.*;

public class RankRepositoryTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final long TTL = 600_000;
    private static final String OLD = "[{\"id\":1,\"fullName\":\"a/old\"}]";
    private static final String NEW = "[{\"id\":2,\"fullName\":\"b/new\"}]";
    private final MockWebServer server = new MockWebServer();
    private final BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
    private final List<State> states = new ArrayList<>();
    private final Memory cache = new Memory();
    private long now = NOW;
    private RankRepository repo;

    private static class Memory implements RankRepository.Cache {
        final EnumMap<Rank, Snapshot> pages = new EnumMap<>(Rank.class);
        boolean failWrites;
        @Override public Snapshot read(Rank rank, long now) { return pages.get(rank); }
        @Override public void write(Rank rank, Snapshot data) {
            if (failWrites) throw new IllegalStateException();
            pages.put(rank, data);
        }
        @Override public void close() {}
    }

    @Before public void setup() throws IOException {
        repo = new RankRepository(cache, RankApiTest.start(server), () -> now, ui::add, states::add);
    }

    @After public void close() throws IOException {
        if (repo != null) repo.close();
        server.shutdown();
    }

    private Runnable delivery() throws InterruptedException {
        Runnable next = ui.poll(4, TimeUnit.SECONDS);
        assertNotNull("Missing async state", next);
        return next;
    }

    private State next() throws InterruptedException {
        delivery().run();
        return states.get(states.size() - 1);
    }

    @Test public void freshCacheSkipsNetworkAndManualRefreshStillFetches() throws Exception {
        Snapshot cached = new Snapshot(RepoJson.ranking(OLD), NOW - TTL + 1);
        cache.write(Rank.TOTAL, cached);
        repo.load(Rank.TOTAL, false);
        State fresh = next();
        assertSame(cached, fresh.data());
        assertTrue(fresh.cached());
        assertFalse(fresh.loading());
        assertEquals(0, server.getRequestCount());
        server.enqueue(json(NEW));
        repo.load(Rank.TOTAL, true);
        assertSame(cached, next().data());
        State result = next();
        assertFalse(result.cached());
        assertEquals("b/new", result.data().items().get(0).fullName());
        assertEquals(1, server.getRequestCount());
    }

    @Test public void expiredCacheAppearsBeforeRefreshAndIsReplacedEvenByEmptyList() throws Exception {
        cache.write(Rank.ACTIVE, new Snapshot(RepoJson.ranking(OLD), NOW - TTL));
        server.enqueue(json("[]"));
        repo.load(Rank.ACTIVE, false);
        State loading = next();
        assertTrue(loading.loading());
        assertTrue(loading.cached());
        assertEquals(NOW - TTL, loading.data().fetchedAt());
        State ready = next();
        assertFalse(ready.loading());
        assertFalse(ready.cached());
        assertTrue(ready.data().items().isEmpty());
        assertEquals(NOW, ready.data().fetchedAt());
        assertSame(ready.data(), cache.pages.get(Rank.ACTIVE));
        assertFalse(ready.data().fresh(NOW - 1));
    }

    @Test public void offlinePreservesOldOrderTimestampAndReasonAfterOnlyOneRetry() throws Exception {
        Snapshot cached = new Snapshot(RepoJson.ranking(OLD), NOW - TTL * 10);
        cache.write(Rank.WEEKLY, cached);
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        repo.load(Rank.WEEKLY, false);
        assertSame(cached, next().data());
        State offline = next();
        assertSame(cached, offline.data());
        assertSame(cached, cache.pages.get(Rank.WEEKLY));
        assertTrue(offline.cached());
        assertFalse(offline.loading());
        assertEquals(NOW - TTL * 10, offline.data().fetchedAt());
        assertTrue(offline.error().contains("网络"));
        assertEquals(2, server.getRequestCount());
    }

    @Test public void noCacheShowsErrorAndRetryCanRecover() throws Exception {
        server.enqueue(json("{}"));
        repo.load(Rank.NEW, false);
        State failed = next();
        assertNull(failed.data());
        assertFalse(failed.loading());
        assertFalse(failed.error().isEmpty());
        server.enqueue(json(NEW));
        repo.load(Rank.NEW, true);
        assertTrue(next().error().isEmpty());
    }

    @Test public void returningToTabRefreshesExpiredContentButDoesNotLoopAfterFailure() throws Exception {
        server.enqueue(json(OLD));
        repo.load(Rank.TOTAL, false);
        State original = next();
        now += TTL - 1;
        repo.refreshIfStale();
        assertSame(original, states.get(states.size() - 1));
        server.enqueue(json("{}"));
        now++;
        repo.refreshIfStale();
        assertTrue(next().loading());
        State failure = next();
        assertFalse(failure.error().isEmpty());
        assertEquals(NOW, failure.data().fetchedAt());
        repo.refreshIfStale();
        assertSame(failure, states.get(states.size() - 1));
        assertEquals(2, server.getRequestCount());
    }

    @Test public void lateUiResultCannotReplaceNewRankEvenAfterSwitchingBack() throws Exception {
        server.enqueue(json(OLD));
        repo.load(Rank.TOTAL, false);
        Runnable late = delivery();
        server.enqueue(json(NEW));
        repo.load(Rank.MONTHLY, false);
        State monthly = next();
        assertEquals(Rank.MONTHLY, monthly.rank());
        assertEquals("b/new", monthly.data().items().get(0).fullName());
        repo.load(Rank.TOTAL, true);
        server.enqueue(json(NEW));
        next();
        State latest = next();
        late.run();
        assertSame(latest, states.get(states.size() - 1));
        assertEquals("b/new", latest.data().items().get(0).fullName());
    }

    @Test public void switchingCancelsInFlightCallWithoutWaitingForSlowBody() throws Exception {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        server.enqueue(json(NEW));
        repo.load(Rank.WEEKLY, false);
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS));
        repo.load(Rank.NEW, false);
        State ready = next();
        assertEquals(Rank.NEW, ready.rank());
        assertEquals("b/new", ready.data().items().get(0).fullName());
        assertEquals(2, server.getRequestCount());
        assertFalse(cache.pages.containsKey(Rank.WEEKLY));
    }

    @Test public void storageFailureKeepsVisibleNetworkResultAcrossManualFailure() throws Exception {
        cache.failWrites = true;
        server.enqueue(json(NEW));
        repo.load(Rank.TOTAL, false);
        State online = next();
        assertFalse(online.cached());
        assertTrue(online.error().contains("保存"));
        server.enqueue(json("null"));
        repo.load(Rank.TOTAL, true);
        assertSame(online.data(), next().data());
        assertSame(online.data(), next().data());
    }

    @Test public void evictionLimitCountsOnlyOverflowBeyondFiveHundred() {
        assertEquals(0, PublicCache.evictionCount(0));
        assertEquals(0, PublicCache.evictionCount(500));
        assertEquals(1, PublicCache.evictionCount(501));
        assertEquals(20, PublicCache.evictionCount(520));
    }
}
