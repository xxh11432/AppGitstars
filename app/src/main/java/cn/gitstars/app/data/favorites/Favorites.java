package cn.gitstars.app.data.favorites;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import cn.gitstars.app.data.detail.DetailRepository;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.favorites.FavoriteApi.Profile;
import cn.gitstars.app.data.favorites.FavoriteApi.Quota;
import cn.gitstars.app.data.favorites.FavoriteApi.Status;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.Work;

/** One main-thread store per Accounts. UI callbacks must present the exact entry they rendered. */
public final class Favorites {
    public record Entry(long sequence, Status status, boolean checking, boolean writing, String error) {
        public boolean saved() { return status != null && status.saved(); }
        public boolean busy() { return checking || writing; }
    }

    interface Runner {
        <T> Work run(Work.Source<T> source, Consumer<T> success, Consumer<Problem> failure);
    }

    private final Runner runner;
    private final BiConsumer<Api, Problem> expired;
    private final Runnable changed;
    private final Map<String, Entry> entries = new HashMap<>();
    private final List<Work> pending = new ArrayList<>();
    private Api session;
    private FavoriteApi api;
    private long generation, sequence;
    private Profile profile;
    private boolean refreshingQuota, loadingPage;
    private String quotaError = "", pageError = "";
    private int page, requested, pages, reloadAfterWrite;
    private List<String> names = Collections.emptyList();
    private final Map<String, Repo> pageRepos = new HashMap<>();

    public Favorites(BiConsumer<Api, Problem> expired, Runnable changed) {
        this(Work::run, expired, changed);
    }

    Favorites(Runner runner, BiConsumer<Api, Problem> expired, Runnable changed) {
        this.runner = runner;
        this.expired = expired;
        this.changed = changed;
    }

    public void bind(long generation, Api snapshot, JsonElement me) {
        if (this.generation == generation && session == snapshot) return;
        this.generation = generation;
        for (Work work : pending) work.cancel();
        pending.clear();
        session = snapshot;
        api = snapshot == null ? null : new FavoriteApi(snapshot);
        profile = snapshot == null ? null : FavoriteApi.profile(me);
        entries.clear();
        names = Collections.emptyList();
        pageRepos.clear();
        page = requested = pages = reloadAfterWrite = 0;
        quotaError = pageError = "";
        refreshingQuota = loadingPage = false;
        changed.run();
    }

    public long generation() { return generation; }
    public Profile profile() { return profile; }
    public boolean refreshingQuota() { return refreshingQuota; }
    public String quotaError() { return quotaError; }
    public int page() { return page; }
    public int requested() { return requested; }
    public int pages() { return pages; }
    public boolean loadingPage() { return loadingPage; }
    public String pageError() { return pageError; }
    public List<String> names() { return names; }
    public long repoId(String name) { return pageRepos.containsKey(name) ? pageRepos.get(name).id() : 0L; }
    public String summary(String name) { return pageRepos.containsKey(name) ? pageRepos.get(name).summary() : ""; }
    public String language(String name) { return pageRepos.containsKey(name) ? pageRepos.get(name).language() : ""; }
    public Entry entry(String name) { return entries.get(name); }

    private <T> void request(Work.Source<T> source, Consumer<T> success, Consumer<Problem> failure) {
        Api snapshot = session;
        long expected = generation;
        Work[] task = new Work[1];
        task[0] = runner.run(source, value -> {
            pending.remove(task[0]);
            if (expected == generation && snapshot == session) success.accept(value);
        }, error -> {
            pending.remove(task[0]);
            if (expected != generation || snapshot != session) return;
            if (error.status == 401) expired.accept(snapshot, error);
            else failure.accept(error);
        });
        if (task[0] != null) pending.add(task[0]);
    }

    public void refreshQuota() {
        if (api == null || refreshingQuota) return;
        refreshingQuota = true;
        quotaError = "";
        request(api::quota, quota -> finishQuota(quota, ""), error -> finishQuota(profile.quota(), error.display()));
        changed.run();
    }

    private void finishQuota(Quota quota, String error) {
        profile = new Profile(profile.id(), profile.nickname(), profile.avatarUrl(), quota);
        quotaError = error;
        refreshingQuota = false;
        changed.run();
    }

    public void loadPage(int number) {
        if (api == null || loadingPage || number < 1) return;
        FavoriteApi wire = api;
        requested = number;
        loadingPage = true;
        pageError = "";
        long start = ++sequence;
        request(() -> wire.page(number), result -> {
            loadingPage = false;
            if (reloadIfChanged()) return;
            pages = (int) Math.max(1, (result.total() + result.size() - 1) / result.size());
            if (number > pages) {
                loadPage(pages);
                return;
            }
            page = number;
            List<String> visible = new ArrayList<>();
            pageRepos.clear();
            for (var item : result.items()) {
                String name = item.repo().fullName();
                pageRepos.put(name, item.repo());
                Entry current = entries.get(name);
                if (current == null || !current.writing && current.sequence <= start) {
                    entries.put(name, new Entry(start, item.status(), false, false, ""));
                }
                if (entry(name).saved()) visible.add(name);
            }
            names = Collections.unmodifiableList(visible);
            // Only a complete first page proves that an absent favorite was removed on the web.
            if (number == 1 && pages == 1 && visible.size() == result.total()) {
                entries.replaceAll((name, current) -> current.saved() && !current.writing
                        && current.sequence <= start && !visible.contains(name)
                        ? new Entry(start, new Status(0, ""), false, false, "") : current);
            }
            changed.run();
        }, error -> {
            loadingPage = false;
            if (reloadIfChanged()) return;
            pageError = error.display();
            changed.run();
        });
        changed.run();
    }

    private boolean reloadIfChanged() {
        if (reloadAfterWrite == 0) return false;
        int target = reloadAfterWrite;
        reloadAfterWrite = 0;
        loadPage(target);
        return true;
    }

    /** A placeholder, HTTP failure or 404 never authorizes the detail controls. */
    public static String detailName(DetailRepository.State<RepoDetail> state) {
        if (state == null || state.error() != null || state.data() == null || state.data().repo() == null) return null;
        String name = state.data().repo().fullName();
        return FavoriteApi.valid(name) ? name : null;
    }

    public void check(String name) {
        if (api == null || !FavoriteApi.valid(name)) return;
        Entry old = entry(name);
        if (old != null && old.busy()) return;
        FavoriteApi wire = api;
        long start = ++sequence;
        entries.put(name, new Entry(start, old == null ? null : old.status, true, false, ""));
        request(() -> wire.status(name), status -> receive(name, start, status, ""),
                error -> receive(name, start, null, error.display()));
        changed.run();
    }

    public void checkCards(List<String> visible) {
        if (api == null) return;
        long start = sequence;
        Map<String, Long> batch = new LinkedHashMap<>();
        for (String name : visible) {
            Entry old = entry(name);
            if (!FavoriteApi.valid(name) || old != null && old.busy() || batch.containsKey(name)) continue;
            Status known = old == null ? null : old.status;
            entries.put(name, new Entry(++sequence, known, known == null, false, ""));
            batch.put(name, sequence);
            if (batch.size() == FavoriteApi.BATCH) {
                checkBatch(batch);
                batch = new LinkedHashMap<>();
            }
        }
        if (!batch.isEmpty()) checkBatch(batch);
        if (sequence != start) changed.run();
    }

    private void checkBatch(Map<String, Long> batch) {
        FavoriteApi wire = api;
        request(() -> wire.statuses(new ArrayList<>(batch.keySet())), results -> {
            batch.forEach((name, start) -> apply(name, start, results.get(name), ""));
            changed.run();
        }, error -> {
            batch.forEach((name, start) -> apply(name, start, entry(name).status, error.display()));
            changed.run();
        });
    }

    private void apply(String name, long start, Status status, String error) {
        Entry current = entry(name);
        if (current != null && current.sequence == start) {
            entries.put(name, new Entry(++sequence, status, false, false, error));
        }
    }

    private void receive(String name, long start, Status status, String error) {
        apply(name, start, status, error);
        changed.run();
    }

    public void toggle(String name, Entry expected) {
        write(name, expected, null);
    }

    public void edit(String name, Entry expected, String note) {
        if (note != null && expected != null && expected.saved()) write(name, expected, note);
    }

    private void write(String name, Entry expected, String note) {
        if (api == null || expected == null || expected != entry(name) || expected.busy()
                || expected.status == null) return;
        Status before = expected.status;
        try {
            FavoriteApi.checkNote(note);
        } catch (Problem invalid) {
            entries.put(name, new Entry(++sequence, before, false, false, invalid.display()));
            changed.run();
            return;
        }
        FavoriteApi wire = api;
        long start = ++sequence;
        entries.put(name, new Entry(start, before, false, true, ""));
        request(() -> {
            if (note != null) return wire.edit(name, before.favoriteId(), note);
            return before.saved() ? wire.delete(before.favoriteId()) : wire.add(name, null);
        }, status -> written(name, start, before, status, ""), error -> {
            if (error.status == 0 || error.status == 408 || error.status == 504 || error.status == 404) {
                // Keep the write lock until we have read back the outcome. Never replay the mutation.
                request(() -> wire.status(name), status -> {
                    boolean matches = note == null ? before.saved() != status.saved()
                            : status.favoriteId() == before.favoriteId() && status.note().equals(note.trim());
                    written(name, start, before, status, matches ? "" : "操作未确认，已显示服务器最新状态");
                }, failed -> receive(name, start, null, "操作结果待核实，请重新查询收藏状态"));
            } else {
                receive(name, start, before, error.status == 400 && !before.saved()
                        ? "无法收藏，请检查仓库是否已收录或收藏是否达到 200 个上限" : error.display());
            }
        });
        changed.run();
    }

    private void written(String name, long start, Status before, Status status, String error) {
        apply(name, start, status, error);
        if (before.saved() != status.saved() && requested > 0) {
            int target = status.saved() ? 1 : Math.max(1, requested);
            if (!loadingPage) {
                loadPage(target);
                return;
            }
            // Membership changes shift offsets. Refresh once after any older page in flight.
            reloadAfterWrite = target;
        }
        changed.run();
    }
}
