package cn.gitstars.app.data.explore;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import cn.gitstars.app.BuildConfig;
import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.network.Gateway;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.Work;

/** Main-thread state. Only Work executes network and parsing. No result is persisted. */
public final class ExploreRepository implements AutoCloseable {
    public record Results(ExploreQuery query, List<Repo> items, boolean loading, boolean more, String error) {}
    public record Filters(Meta meta, boolean loading, String error) {}

    interface Source {
        Runnable delay(Runnable action, long millis);
        Runnable page(ExploreQuery query, int page, Consumer<ExplorePage> success, Consumer<Problem> failure);
        Runnable meta(Consumer<Meta> success, Consumer<Problem> failure);
    }

    private final Source source;
    private final LongSupplier clock;
    private final Consumer<Results> results;
    private final Consumer<Filters> filters;
    private final Map<String, Repo> unique = new LinkedHashMap<>();
    private Results current = new Results(ExploreQuery.DEFAULT, Collections.emptyList(), false, false, "");
    private Filters facets = new Filters(null, false, "");
    private long fetchedAt;
    private int page;
    private long sequence;
    private Runnable cancelSearch;
    private Runnable cancelMeta;
    private boolean closed;

    /** An isolated instrumentation Application may opt into a local mock server, never a remote host. */
    public interface Loopback { int explorePort(); }

    public static ExploreRepository create(Application app, Consumer<Results> results, Consumer<Filters> filters) {
        // The instrumentation runner substitutes an isolated application.
        URI origin = app.getClass() == GitStarsApp.class ? Gateway.configured() : null;
        if (BuildConfig.DEBUG && app instanceof Loopback test && test.explorePort() > 0) {
            origin = URI.create("http://127.0.0.1:" + test.explorePort() + "/");
        }
        return new ExploreRepository(new Network(origin), SystemClock::elapsedRealtime, results, filters);
    }

    ExploreRepository(Source source, LongSupplier clock, Consumer<Results> results, Consumer<Filters> filters) {
        this.source = source;
        this.clock = clock;
        this.results = results;
        this.filters = filters;
    }

    public ExploreQuery query() { return current.query; }

    public void edit(String input) {
        ExploreQuery next = query().search(input);
        if (!next.equals(query())) first(next, !next.keyword().isEmpty());
    }

    public void submit() { first(query(), false); }

    public void apply(ExploreQuery next) {
        if (!next.equals(query())) first(next, false);
    }

    private void first(ExploreQuery query, boolean debounce) {
        long ticket = ++sequence;
        if (cancelSearch != null) cancelSearch.run();
        unique.clear();
        page = 0;
        show(new Results(query, Collections.emptyList(), true, false, ""));
        if (debounce) {
            cancelSearch = source.delay(() -> {
                if (ticket == sequence) request(ticket);
            }, 350);
        } else {
            request(ticket);
        }
    }

    public void next() {
        if (current.more && !current.loading && current.error.isEmpty()) loadPage();
    }

    public void retry() {
        if (!current.loading && !current.error.isEmpty()) loadPage();
    }

    private void loadPage() {
        show(new Results(query(), current.items, true, current.more, ""));
        request(++sequence);
    }

    private void request(long ticket) {
        cancelSearch = source.page(query(), page + 1, data -> {
            if (ticket != sequence) return;
            cancelSearch = null;
            page = data.page();
            for (Repo repo : data.items()) unique.putIfAbsent(repo.fullName(), repo);
            List<Repo> snapshot = Collections.unmodifiableList(new ArrayList<>(unique.values()));
            show(new Results(query(), snapshot, false, data.hasMore(), ""));
        }, failure -> {
            if (ticket != sequence) return;
            cancelSearch = null;
            show(new Results(query(), current.items, false, current.more, failure.display()));
        });
    }

    private void show(Results value) {
        current = value;
        results.accept(value);
    }

    public void loadMeta(boolean retry) {
        if (closed || facets.loading) return;
        boolean fresh = facets.meta != null && clock.getAsLong() - fetchedAt < TimeUnit.MINUTES.toMillis(10);
        if (!retry && (fresh || !facets.error.isEmpty())) return;
        publish(new Filters(null, true, ""));
        cancelMeta = source.meta(data -> {
            if (closed) return;
            fetchedAt = clock.getAsLong();
            publish(new Filters(data, false, ""));
        }, failure -> {
            if (!closed) publish(new Filters(null, false, failure.display()));
        });
    }

    private void publish(Filters value) {
        if (!value.loading) cancelMeta = null;
        facets = value;
        filters.accept(value);
    }

    @Override public void close() {
        closed = true;
        sequence++;
        if (cancelSearch != null) cancelSearch.run();
        if (cancelMeta != null) cancelMeta.run();
    }

    private static final class Network implements Source {
        private final URI origin;
        private final Handler main = new Handler(Looper.getMainLooper());

        Network(URI origin) { this.origin = origin; }

        @Override public Runnable delay(Runnable action, long millis) {
            main.postDelayed(action, millis);
            return () -> main.removeCallbacks(action);
        }

        @Override public Runnable page(ExploreQuery query, int page, Consumer<ExplorePage> success,
                                       Consumer<Problem> failure) {
            ExploreApi api = new ExploreApi(origin);
            Work work = Work.run(() -> api.page(query, page), success, failure);
            return () -> { api.cancel(); work.cancel(); };
        }

        @Override public Runnable meta(Consumer<Meta> success, Consumer<Problem> failure) {
            ExploreApi api = new ExploreApi(origin);
            Work work = Work.run(api::meta, success, failure);
            return () -> { api.cancel(); work.cancel(); };
        }
    }
}
