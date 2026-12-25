package cn.gitstars.app.data.history;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import cn.gitstars.app.data.history.HistoryApi.Detail;
import cn.gitstars.app.data.history.HistoryApi.Entry;
import cn.gitstars.app.data.history.HistoryApi.Kind;
import cn.gitstars.app.data.history.HistoryApi.Page;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.Work;

/** Serial main-thread operations. A ticket also fences callbacks already posted to the UI. */
public final class HistoryRepository {
    interface Runner {
        <T> Work run(Work.Source<T> source, Consumer<T> success, Consumer<Problem> failure);
    }
    public interface Session {
        void expired(Api snapshot, Problem error);
        void clear(Api snapshot, String notice);
    }

    private final Runner runner;
    private final Session session;
    private final Runnable changed;
    private final AccountDeletion deletion = new AccountDeletion();
    private Api api;
    private long generation = -1;
    private long userId;
    private long ticket;
    private Work work;
    private boolean busy;
    private Kind kind = Kind.IDEAS;
    private Page page;
    private Detail detail;
    private String notice = "";

    public HistoryRepository(Session session, Runnable changed) { this(Work::run, session, changed); }

    HistoryRepository(Runner runner, Session session, Runnable changed) {
        this.runner = runner;
        this.session = session;
        this.changed = changed;
    }

    public long generation() { return generation; }
    public Kind kind() { return kind; }
    public Page page() { return page; }
    public Detail detail() { return detail; }
    public String notice() { return notice; }
    public boolean busy() { return busy; }
    public AccountDeletion deletion() { return deletion; }

    public void bind(long next, long id, Api candidate) {
        if (generation == next && api == candidate && userId == id) return;
        resetHistory();
        deletion.reset();
        generation = next;
        userId = id;
        api = id > 0 ? candidate : null;
        changed.run();
    }

    /** Last screen closed. Keep only the pending account operation, if any. */
    public void releasePage() {
        if (deletion.active()) {
            page = null;
            detail = null;
            notice = "";
        } else resetHistory();
        changed.run();
    }

    private void resetHistory() {
        ticket++;
        if (work != null) work.cancel();
        work = null;
        busy = false;
        kind = Kind.IDEAS;
        page = null;
        detail = null;
        notice = "";
    }

    private boolean available() { return api != null && !busy && !deletion.active(); }

    public void select(Kind next) {
        if (!available() || detail != null) return;
        if (next != kind) page = null;
        kind = next;
        load(1, "");
    }

    public void refresh() {
        if (available() && detail == null) load(page == null ? 1 : page.page(), "");
    }

    public void move(int delta) {
        if (!available() || page == null || detail != null) return;
        if (delta == 1 && page.hasNext() || delta == -1 && page.page() > 1) {
            load(page.page() + delta, "");
        }
    }

    private void load(int number, String feedback) {
        HistoryApi client = new HistoryApi(api);
        Kind type = kind;
        notice = feedback;
        run(() -> client.page(type, number), result -> {
            if (result.items().isEmpty() && number > 1) {
                load(1, feedback);
                return;
            }
            page = result;
            changed.run();
        }, error -> fail(error, feedback));
    }

    public void open(Entry item) {
        if (!available() || detail != null || page == null
                || page.items().stream().noneMatch(row -> row == item)) return;
        HistoryApi client = new HistoryApi(api);
        Kind type = kind;
        notice = "";
        run(() -> client.detail(type, item.id()), result -> {
            detail = result;
            changed.run();
        }, error -> recordError(error, item.id()));
    }

    public void closeDetail() {
        if (!available()) return;
        detail = null;
        notice = "";
        changed.run();
    }

    /** Only the dialog's positive action may submit its exact still-open detail. */
    public void confirmRemoval(Detail target) {
        if (!available() || target == null || target != detail || kind == Kind.IDEAS) return;
        HistoryApi client = new HistoryApi(api);
        Kind type = kind;
        notice = "";
        run(() -> {
            client.delete(type, target.id());
            return target.id();
        }, id -> removeAndReload(id, "已删除记录"), error -> recordError(error, target.id()));
    }

    private void recordError(Problem error, long id) {
        if (error.status == 404) removeAndReload(id, "记录不可用");
        else fail(error, "");
    }

    private void removeAndReload(long id, String feedback) {
        detail = null;
        List<Entry> rows = new ArrayList<>(page.items());
        rows.removeIf(row -> row.id() == id);
        page = new Page(Collections.unmodifiableList(rows), page.page(), page.size(), Math.max(0, page.total() - 1));
        load(rows.isEmpty() ? 1 : page.page(), feedback);
    }

    private void fail(Problem error, String feedback) {
        notice = (feedback.isEmpty() ? "" : feedback + "\n") + error.display();
        changed.run();
    }

    public void submitAccount(long confirmedGeneration, String input) {
        if (!available() || generation != confirmedGeneration || !deletion.canSubmit(input)) return;
        if (!deletion.begin(api, input)) {
            notice = "本机登录信息已失效，未提交删除请求。请退出后重新登录。";
            changed.run();
            return;
        }
        HistoryApi client = new HistoryApi(api);
        run(() -> {
            client.deleteAccount();
            return true;
        }, done -> session.clear(api, "账号已删除，已退出登录"), error -> {
            if (error.status == 403) {
                deletion.reset();
                fail(error, "");
            } else {
                deletion.uncertain();
                changed.run();
            }
        });
    }

    public void verifyAccount() {
        if (api == null || busy) return;
        Work.Source<Boolean> verification = deletion.verification(api, userId);
        if (verification == null) return;
        run(verification, sameAccount -> {
            if (sameAccount) deletion.stillActive();
            else deletion.uncertain();
            changed.run();
        }, error -> {
            deletion.uncertain();
            changed.run();
        });
    }

    private <T> void run(Work.Source<T> source, Consumer<T> success, Consumer<Problem> failure) {
        long request = ++ticket;
        Api snapshot = api;
        busy = true;
        work = runner.run(source, value -> {
            if (!finish(request, snapshot)) return;
            success.accept(value);
        }, error -> {
            if (!finish(request, snapshot)) return;
            if (error.status != 401) failure.accept(error);
            else if (deletion.phase() == AccountDeletion.Phase.CHECKING) {
                session.clear(snapshot, "核实完成，旧会话已失效，已退出登录。账号数据是否已删除仍需向服务方确认。");
            } else session.expired(snapshot, error);
        });
        changed.run();
    }

    private boolean finish(long request, Api snapshot) {
        if (ticket != request || snapshot != api || !busy) return false;
        busy = false;
        work = null;
        return true;
    }
}
