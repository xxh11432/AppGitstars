package cn.gitstars.app.data.detail;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.PublicCache;
import cn.gitstars.app.network.Gateway;
import cn.gitstars.app.network.Problem;

/** Section requests run in parallel. Start, retry, delivery and close are serialized on the UI thread. */
public final class DetailRepository implements AutoCloseable {
    public record State<T>(T data, Problem error) {
        public boolean loading() { return data == null && error == null; }
        public boolean notFound() { return error != null && error.status == 404; }
    }

    private interface Fetch<T> {
        T get() throws Problem;
    }

    private final ThreadPoolExecutor io = new ThreadPoolExecutor(4, 4, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(6));
    private final DetailApi api;
    private final Executor main;
    private boolean closed;
    private PublicCache cache;
    private String name;
    private int selected;
    private final java.util.Set<Integer> pending = new java.util.HashSet<>();
    public final Section<RepoDetail> detail;
    public final Section<ReadmeSummary> readme;
    public final Section<List<Repo>> similar;

    public static DetailRepository create(Application app, String name) {
        // The isolated instrumentation Application must never connect to a configured gateway.
        DetailApi api = new DetailApi(app.getClass() == GitStarsApp.class ? Gateway.configured() : null, name);
        var repository = new DetailRepository(api, new Handler(Looper.getMainLooper())::post);
        repository.cache = GitStarsApp.from(app).database();
        repository.name = name;
        return repository;
    }

    DetailRepository(DetailApi api, Executor main) {
        this.api = api;
        this.main = main;
        io.allowCoreThreadTimeOut(true);
        detail = new Section<>(api::detail);
        readme = new Section<>(api::readme);
        similar = new Section<>(api::similar);
    }

    public void history(int days, Consumer<StarHistory> observer) {
        if (closed || days != 7 && days != 30 && days != 90) return;
        selected = days;
        observer.accept(null);
        if (!pending.add(days)) return;
        io.execute(() -> {
            if (cache != null) {
                try {
                    StarHistory saved = StarHistory.read(cache.getReadableDatabase(), name, days);
                    if (saved != null) main.execute(() -> {
                        if (!closed && selected == days) observer.accept(saved);
                    });
                } catch (RuntimeException ignored) { /* Continue with the network. */ }
            }
            StarHistory result = null;
            try {
                result = api.history(days);
                if (cache != null) result.cache(cache.getWritableDatabase());
            } catch (Problem | RuntimeException ignored) { /* No series, or the optional cache failed. */ }
            StarHistory series = result;
            main.execute(() -> {
                pending.remove(days);
                if (!closed && selected == days) observer.accept(series);
            });
        });
    }

    public final class Section<T> {
        private final Fetch<T> fetch;
        private boolean busy;

        private Section(Fetch<T> fetch) { this.fetch = fetch; }

        public void load(Consumer<State<T>> observer) {
            if (closed || busy) return;
            busy = true;
            observer.accept(new State<>(null, null));
            if (closed) return;
            io.execute(() -> {
                State<T> result = fetchState();
                main.execute(() -> {
                    if (closed) return;
                    busy = false;
                    observer.accept(result);
                });
            });
        }

        private State<T> fetchState() {
            try {
                return new State<>(fetch.get(), null);
            } catch (Problem failure) {
                return new State<>(null, failure);
            }
        }
    }

    @Override public void close() {
        closed = true;
        api.cancel();
        io.shutdownNow();
    }
}
