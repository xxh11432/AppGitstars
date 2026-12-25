package cn.gitstars.app.data.detail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import cn.gitstars.app.data.detail.DetailRepository.State;
import cn.gitstars.app.data.repo.Repo;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import static cn.gitstars.app.data.detail.DetailApiTest.*;
import static org.junit.Assert.*;

public class DetailRepositoryTest {
    private final MockWebServer server = new MockWebServer();
    private final BlockingQueue<Runnable> main = new LinkedBlockingQueue<>();
    private final List<State<RepoDetail>> info = new ArrayList<>();
    private final List<State<ReadmeSummary>> readme = new ArrayList<>();
    private final List<State<List<Repo>>> similar = new ArrayList<>();
    private final CountDownLatch releaseReadme = new CountDownLatch(1);
    private DetailRepository repository;

    @Before public void setup() throws IOException {
        repository = new DetailRepository(new DetailApi(start(server), NAME), main::add);
    }

    @After public void close() throws IOException {
        releaseReadme.countDown();
        repository.close();
        server.shutdown();
    }

    private void deliver() throws InterruptedException {
        Runnable next = main.poll(5, TimeUnit.SECONDS);
        assertNotNull(next);
        next.run();
    }

    @Test public void slowReadmeAndFailedRecommendationsNeverBlockDetailAndRetrySeparately() throws Exception {
        AtomicInteger details = new AtomicInteger();
        AtomicInteger summaries = new AtomicInteger();
        AtomicInteger recommendations = new AtomicInteger();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                return switch (request.getPath()) {
                    case "/api/repos/guest/project" -> {
                        details.incrementAndGet();
                        yield json(DETAIL);
                    }
                    case "/api/repos/guest/project/readme" -> {
                        if (summaries.incrementAndGet() == 1) {
                            releaseReadme.await(10, TimeUnit.SECONDS);
                            yield new MockResponse().setResponseCode(404);
                        }
                        yield json("""
                                {"fullName":"guest/project","summary":"readme text"}
                                """);
                    }
                    case "/api/repos/similar/guest/project?limit=6" ->
                            recommendations.incrementAndGet() == 1
                                    ? new MockResponse().setResponseCode(403)
                                    : json("[{\"id\":2,\"fullName\":\"guest/another\"}]");
                    default -> new MockResponse().setResponseCode(400);
                };
            }
        });
        repository.readme.load(readme::add);
        repository.readme.load(readme::add);
        repository.similar.load(similar::add);
        repository.detail.load(info::add);
        deliver();
        deliver();
        assertTrue(info.get(0).loading());
        assertEquals(NAME, info.get(1).data().repo().fullName());
        assertEquals(403, similar.get(1).error().status);
        assertEquals(1, readme.size());
        assertTrue(readme.get(0).loading());
        repository.similar.load(similar::add);
        deliver();
        assertEquals("guest/another", similar.get(3).data().get(0).fullName());
        releaseReadme.countDown();
        deliver();
        assertTrue(readme.get(1).notFound());
        assertFalse(info.get(1).notFound());
        repository.readme.load(readme::add);
        deliver();
        assertEquals("readme text", readme.get(3).data().summary());
        assertEquals(2, info.size());
        assertEquals(1, details.get());
        assertEquals(2, summaries.get());
        assertEquals(2, recommendations.get());
    }

    @Test public void missingDetailHasNoRepoAndRetainsKnownGithubLink() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(404).setBody(DETAIL));
        repository.detail.load(info::add);
        deliver();
        assertTrue(info.get(1).notFound());
        assertNull(info.get(1).data());
        assertEquals("https://github.com/guest/project", SafeLinks.github(NAME));
        assertEquals(1, server.getRequestCount());
    }

    @Test public void failedDetailCanRecoverWithoutReloadingEitherSuccessfulSection() throws Exception {
        server.enqueue(json("{\"fullName\":\"guest/project\",\"summary\":null}"));
        server.enqueue(json("[]"));
        server.enqueue(json("{}"));
        server.enqueue(json(DETAIL));
        repository.readme.load(readme::add);
        deliver();
        repository.similar.load(similar::add);
        deliver();
        repository.detail.load(info::add);
        deliver();
        assertNotNull(info.get(1).error());
        repository.detail.load(info::add);
        deliver();
        assertEquals(NAME, info.get(3).data().repo().fullName());
        assertEquals(2, readme.size());
        assertEquals("", readme.get(1).data().summary());
        assertEquals(2, similar.size());
        assertTrue(similar.get(1).data().isEmpty());
        assertEquals(4, server.getRequestCount());
    }

    @Test public void closeSuppressesQueuedCompletionAndLaterRetries() throws Exception {
        server.enqueue(json(DETAIL));
        repository.detail.load(info::add);
        Runnable pending = main.poll(5, TimeUnit.SECONDS);
        assertNotNull(pending);
        repository.close();
        pending.run();
        repository.detail.load(info::add);
        assertEquals(1, info.size());
        assertTrue(info.get(0).loading());
        assertEquals(1, server.getRequestCount());
    }
}
