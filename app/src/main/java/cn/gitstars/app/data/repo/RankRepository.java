package cn.gitstars.app.data.repo;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.network.Gateway;
import cn.gitstars.app.network.Problem;

/** One screen, one serial IO queue. Both the producer and queued UI deliveries check generation. */
public final class RankRepository implements AutoCloseable {
    public record Snapshot(List<Repo> items, long fetchedAt) {
        public Snapshot {
            items = Collections.unmodifiableList(new ArrayList<>(items));
        }

        boolean fresh(long now) {
            return now >= fetchedAt && now - fetchedAt < TimeUnit.MINUTES.toMillis(10);
        }
    }

    public record State(Rank rank, Snapshot data, boolean cached, boolean loading, String error) {}

    interface Cache {
        Snapshot read(Rank rank, long now);
        void write(Rank rank, Snapshot data);
        void close();
    }

    private final ThreadPoolExecutor io = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.DiscardOldestPolicy());
    private final Cache cache;
    private final RankApi api;
    private final LongSupplier clock;
    private final Executor main;
    private final Consumer<State> observer;
    private volatile long generation;
    private Future<?> task;
    private State current;

    public static RankRepository create(Application app, Consumer<State> observer) {
        // The instrumentation runner substitutes its own Application and must not contact a real host.
        boolean installed = app.getClass() == GitStarsApp.class;
        Handler handler = new Handler(Looper.getMainLooper());
        return new RankRepository(GitStarsApp.from(app).database(),
                new RankApi(installed ? Gateway.configured() : null),
                System::currentTimeMillis, handler::post, observer);
    }

    RankRepository(Cache cache, RankApi api, LongSupplier clock, Executor main, Consumer<State> observer) {
        this.cache = cache;
        this.api = api;
        this.clock = clock;
        this.main = main;
        this.observer = observer;
    }

    public void load(Rank rank, boolean force) {
        cancel();
        long ticket = generation;
        Snapshot previous = current != null && current.rank == rank ? current.data : null;
        show(new State(rank, previous, previous != null, true, ""));
        task = io.submit(() -> refresh(ticket, rank, previous, force));
    }

    /** Recheck on returning from another tab or the background, without looping on failures. */
    public void refreshIfStale() {
        if (current != null && !current.loading && current.error.isEmpty() && current.data != null
                && !current.data.fresh(clock.getAsLong())) {
            load(current.rank, false);
        }
    }

    private void refresh(long ticket, Rank rank, Snapshot previous, boolean force) {
        Snapshot saved = previous;
        try {
            Snapshot disk = cache.read(rank, clock.getAsLong());
            if (disk != null && (saved == null || disk.fetchedAt > saved.fetchedAt)) saved = disk;
        } catch (RuntimeException unavailable) {
            // A damaged or unavailable cache must not prevent an online load.
        }
        if (ticket != generation) return;
        if (saved != null) {
            boolean refresh = force || !saved.fresh(clock.getAsLong());
            deliver(ticket, new State(rank, saved, true, refresh, ""));
            if (!refresh) return;
        }

        try {
            Snapshot result = new Snapshot(api.fetch(rank), clock.getAsLong());
            if (ticket != generation) return;
            String warning = "";
            try {
                cache.write(rank, result);
            } catch (RuntimeException unavailable) {
                warning = "已更新，未能保存离线缓存";
            }
            deliver(ticket, new State(rank, result, false, false, warning));
        } catch (Problem error) {
            deliver(ticket, new State(rank, saved, saved != null, false, error.display()));
        }
    }

    private void deliver(long ticket, State state) {
        if (ticket != generation) return;
        main.execute(() -> {
            if (ticket == generation) show(state);
        });
    }

    private void show(State state) {
        current = state;
        observer.accept(state);
    }

    private void cancel() {
        generation++;
        if (task != null) task.cancel(true);
        api.cancel();
    }

    @Override public void close() {
        cancel();
        if (!(cache instanceof PublicCache)) io.execute(cache::close); // The app owns its shared helper.
        io.shutdown();
    }
}
