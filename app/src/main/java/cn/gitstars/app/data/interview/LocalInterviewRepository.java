package cn.gitstars.app.data.interview;

import android.content.Context;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import cn.gitstars.app.data.DeviceStore;

public final class LocalInterviewRepository implements InterviewRepository {
    public static final String FILE = "interview_progress_v1";
    private final DeviceStore store;

    public LocalInterviewRepository(Context context) { this(DeviceStore.open(context, FILE)); }
    public LocalInterviewRepository(DeviceStore store) { this.store = store; }

    @Override public InterviewBank bank(String id) {
        for (var bank : InterviewSeeds.BANKS) if (bank.id().equals(id)) return bank;
        return null;
    }

    private static boolean matches(InterviewBank bank, String text) {
        return (bank.name() + " " + String.join(" ", bank.categories())).toLowerCase(Locale.ROOT).contains(text);
    }

    @Override public List<InterviewBank> banks(String category, String search) {
        var result = new ArrayList<InterviewBank>();
        String text = search.trim().toLowerCase(Locale.ROOT);
        for (var bank : InterviewSeeds.BANKS) {
            if (!category.isEmpty() && !"热门".equals(category) && !bank.categories().contains(category)) continue;
            if (matches(bank, text) || bank.questions().stream()
                    .anyMatch(q -> q.title().toLowerCase(Locale.ROOT).contains(text))) result.add(bank);
        }
        return result;
    }

    @Override public List<InterviewQuestion> search(Tab tab, String category, String search) {
        String text = search.trim().toLowerCase(Locale.ROOT);
        var result = new ArrayList<InterviewQuestion>();
        for (var bank : banks(category, search)) {
            boolean all = matches(bank, text);
            for (var q : bank.questions()) {
                if (tab != Tab.GRID && (tab == Tab.SCENARIOS) != q.scenario()) continue;
                if (all || q.title().toLowerCase(Locale.ROOT).contains(text)) result.add(q);
            }
        }
        return result;
    }

    @Override public List<InterviewQuestion> questions(InterviewBank bank, Filter filter, Order order) {
        var list = new ArrayList<>(bank.questions());
        list.removeIf(q -> !switch (filter) {
            case ALL -> true;
            case TODO -> progress(q).mastery() != Mastery.MASTERED;
            case MASTERED -> progress(q).mastery() == Mastery.MASTERED;
            case SAVED -> progress(q).saved();
            case MARKED -> progress(q).marked();
            case FEATURED -> q.isFeatured();
        });
        Comparator<InterviewQuestion> asc = Comparator.comparing(InterviewQuestion::difficulty);
        if (order != Order.DEFAULT) list.sort(order == Order.EASY_FIRST ? asc : asc.reversed());
        return list;
    }

    @Override public QuestionProgress progress(InterviewQuestion question) {
        String raw = store.get("q:" + question.id());
        if (raw.isEmpty()) return QuestionProgress.EMPTY;
        String[] fields = raw.split(",", -1);
        if (fields.length != 4) return QuestionProgress.EMPTY;
        try {
            return new QuestionProgress(Boolean.parseBoolean(fields[0]), Boolean.parseBoolean(fields[1]),
                    Mastery.valueOf(fields[2]), Integer.parseInt(fields[3]));
        } catch (IllegalArgumentException invalid) {
            return QuestionProgress.EMPTY;
        }
    }

    @Override public void save(InterviewQuestion q, QuestionProgress value) {
        store.put("q:" + q.id(), value.saved() + "," + value.marked() + "," + value.mastery().name()
                + "," + value.checks());
    }

    @Override public int mastered(InterviewBank bank) {
        return (int) bank.questions().stream().filter(q -> progress(q).mastery() == Mastery.MASTERED).count();
    }
    @Override public int mastered() { return InterviewSeeds.BANKS.stream().mapToInt(this::mastered).sum(); }
    @Override public int total() { return InterviewSeeds.BANKS.stream().mapToInt(b -> b.questions().size()).sum(); }

    @Override public void visit(InterviewQuestion q) {
        store.put("last", q.bankId() + "/" + q.id());
        store.put("position:" + q.bankId(), q.id());
    }

    @Override public InterviewQuestion last() {
        String[] parts = store.get("last").split("/");
        if (parts.length != 2) return null;
        return find(bank(parts[0]), parts[1]);
    }

    @Override public InterviewQuestion resume(InterviewBank bank) {
        return find(bank, store.get("position:" + bank.id()));
    }

    private static InterviewQuestion find(InterviewBank bank, String id) {
        if (bank != null) for (var q : bank.questions()) if (q.id().equals(id)) return q;
        return null;
    }

    @Override public boolean reminderVisible() {
        return last() != null && !store.get("last").equals(store.get("dismissed"));
    }
    @Override public void dismissReminder() { store.put("dismissed", store.get("last")); }
}
