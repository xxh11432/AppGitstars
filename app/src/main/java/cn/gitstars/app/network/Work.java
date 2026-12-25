package cn.gitstars.app.network;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import okhttp3.Call;

/** Cancellable unit of work. A cancelled result is ignored even when already queued for the UI. */
public final class Work {
    public interface Source<T> { T run() throws Problem; }

    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(4, 6, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(80));
    private static final ThreadLocal<Work> CURRENT = new ThreadLocal<>();
    private volatile boolean cancelled;
    private volatile Future<?> future;
    private volatile Call call;

    private Work() {}

    public static <T> Work run(Source<T> source, Consumer<T> success, Consumer<Problem> failure) {
        Work work = new Work();
        Handler main = new Handler(Looper.getMainLooper());
        try {
            work.future = IO.submit(() -> {
                CURRENT.set(work);
                try {
                    T result = source.run();
                    main.post(() -> { if (!work.cancelled) success.accept(result); });
                } catch (Problem error) {
                    main.post(() -> { if (!work.cancelled) failure.accept(error); });
                } catch (RuntimeException ignored) {
                    main.post(() -> { if (!work.cancelled) failure.accept(Problem.format()); });
                } finally {
                    CURRENT.remove();
                }
            });
        } catch (RejectedExecutionException ignored) {
            main.post(() -> { if (!work.cancelled) failure.accept(Problem.local("请求较多，请稍后再试")); });
        }
        return work;
    }

    static void attach(Call call) {
        Work active = CURRENT.get();
        if (active != null) {
            active.call = call;
            if (active.cancelled) call.cancel();
        }
    }

    static void detach() {
        Work active = CURRENT.get();
        if (active != null) active.call = null;
    }

    public void cancel() {
        cancelled = true;
        Call running = call;
        if (running != null) running.cancel();
        Future<?> task = future;
        if (task != null) task.cancel(true);
    }
}
