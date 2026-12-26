package cn.gitstars.app.data.history;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import cn.gitstars.app.data.history.HistoryApi.Detail;
import cn.gitstars.app.data.history.HistoryApi.Entry;
import cn.gitstars.app.data.history.HistoryApi.Kind;
import cn.gitstars.app.data.history.HistoryApi.Opened;
import cn.gitstars.app.data.history.HistoryApi.Page;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.ComparisonLink;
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
    private ComparisonLink link;
    public enum Revocation { NONE, CHECKING, VERIFIED, UNVERIFIED, STILL_READABLE }
    private Revocation revocation = Revocation.NONE;
    private boolean sendPending;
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
    public Revocation revocation() { return revocation; }
    public boolean shared() { return link != null; }
    public boolean shareable() {
        return kind == Kind.COMPARISONS && detail != null && detail.id() > 0 && !detail.upgradeRequired();
    }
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
            clearDetail();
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
        clearDetail();
        notice = "";
    }

    private void clearDetail() {
        detail = null;
        revocation = Revocation.NONE;
        link = null;
        sendPending = false;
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
        fetch(item.id());
    }

    public void openComparison(long id) {
        if (!available() || detail != null || id <= 0) return;
        if (kind != Kind.COMPARISONS) page = null;
        kind = Kind.COMPARISONS;
        fetch(id);
    }

    private void fetch(long id) {
        HistoryApi client = new HistoryApi(api);
        Kind type = kind;
        notice = "";
        run(() -> client.detail(type, id), result -> {
            show(result);
            changed.run();
        }, error -> recordError(error, id));
    }

    private void show(Opened result) {
        clearDetail();
        detail = result.detail();
        if (shareable()) updateLink(result.link());
    }

    private void updateLink(ComparisonLink next) {
        revocation = Revocation.NONE;
        link = next;
        sendPending = false;
        if (page == null) return;
        List<Entry> rows = new ArrayList<>(page.items());
        for (int i = 0; i < rows.size(); i++) {
            Entry row = rows.get(i);
            if (row.id() != detail.id()) continue;
            String status = shared() ? "已分享" : "私人对比";
            if (status.equals(row.summary())) return;
            rows.set(i, new Entry(row.id(), row.title(), status, row.time()));
            page = new Page(Collections.unmodifiableList(rows), page.page(), page.size(), page.total());
            return;
        }
    }

    public void closeDetail() {
        if (!available()) return;
        clearDetail();
        notice = "";
        if (page == null) load(1, "");
        else changed.run();
    }

    /** Only the positive dialog action starts the fresh ownership and version check. */
    public void confirmShare(Detail target) {
        if (!available() || !shareable() || target != detail) return;
        HistoryApi client = new HistoryApi(api);
        notice = "";
        run(() -> client.detail(Kind.COMPARISONS, target.id()), current -> {
            show(current);
            if (!shareable() || !target.equals(detail)) {
                notice = "对比内容已变化，请重新查看";
                changed.run();
                return;
            }
            // Separate jobs so an account change before delivery cannot trigger the POST.
            run(() -> client.share(target.id()), created -> {
                updateLink(created);
                sendPending = created.text() != null;
                notice = sendPending ? "已开启只读分享" : "仅供本机测试，无法对外分享非 HTTPS 链接";
                changed.run();
            }, error -> shareFailure(error, target.id(), "分享状态未确认，请重新查看详情"));
        }, error -> recordError(error, target.id()));
    }

    /** Recheck ownership, the displayed projection and link before an explicit copy. Never create a link. */
    public void confirmCopy(Detail target, Consumer<String> copy) {
        if (!available() || !shared() || !shareable() || target != detail) return;
        HistoryApi client = new HistoryApi(api);
        ComparisonLink previous = link;
        notice = "";
        run(() -> client.detail(Kind.COMPARISONS, target.id()), current -> {
            show(current);
            if (!target.equals(detail) || !shared() || link.text() == null || !link.text().equals(previous.text())) {
                notice = "分享内容或链接已变化，或不是 HTTPS 链接，请重新查看";
            } else {
                copy.accept(link.text());
            }
            changed.run();
        }, error -> recordError(error, target.id()));
    }

    public String takeShareText() {
        if (!sendPending || !available() || !shared()) return null;
        sendPending = false;
        return link.text();
    }

    public Work.Source<Detail> preview() {
        if (!available() || !shareable()) return null;
        ComparisonLink current = link;
        Detail local = detail;
        return current == null ? () -> new Detail(0, local.title(), local.body(), false)
                : () -> HistoryApi.shared(current);
    }

    public void linkExpired(Detail target) {
        if (!available() || target != detail || !shared()) return;
        updateLink(null);
        notice = "分享链接已失效或不存在";
        changed.run();
    }

    public void confirmRevoke(Detail target) {
        if (!available() || !shared() || target != detail) return;
        HistoryApi client = new HistoryApi(api);
        notice = "";
        run(() -> {
            client.revoke(target.id());
            return true;
        }, done -> {
            ComparisonLink revoked = link;
            updateLink(null);
            revocation = Revocation.CHECKING;
            notice = "分享已撤销，正在核实旧链接…";
            // Only this one anonymous request needs the old capability.
            run(() -> HistoryApi.shared(revoked), readable -> {
                revocation = Revocation.STILL_READABLE;
                notice = "服务端已确认撤销，但旧链接仍可访问，请重新核实";
                changed.run();
            }, error -> {
                revocation = error.status == 404 ? Revocation.VERIFIED : Revocation.UNVERIFIED;
                notice = error.status == 404 ? "分享已撤销，旧链接已失效"
                        : "分享已撤销，暂时无法核实旧链接";
                changed.run();
            });
        }, error -> shareFailure(error, target.id(), "撤销未确认，链接可能仍可用，请重试"));
    }

    private void shareFailure(Problem error, long id, String message) {
        if (error.status == 404) recordError(error, id);
        else fail(error, message);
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
        clearDetail();
        if (page == null) {
            load(1, feedback);
            return;
        }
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
