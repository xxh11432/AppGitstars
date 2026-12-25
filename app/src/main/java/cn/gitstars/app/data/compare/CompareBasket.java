package cn.gitstars.app.data.compare;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import cn.gitstars.app.data.detail.SafeLinks;

/** Main-thread selection. Only public repository keys survive guest login. */
public final class CompareBasket {
    public enum Result { ADDED, DUPLICATE, FULL, INVALID }
    public static final int MAX = 4;
    private final List<String> names = new ArrayList<>();
    private final Consumer<List<String>> changed;

    public CompareBasket(Consumer<List<String>> changed) { this.changed = changed; }

    public List<String> snapshot() { return Collections.unmodifiableList(new ArrayList<>(names)); }
    public boolean ready() { return names.size() >= 2 && names.size() <= MAX; }

    public boolean contains(String name) {
        for (String key : names) if (key.equalsIgnoreCase(name)) return true;
        return false;
    }

    public Result add(long id, String name) {
        if (id <= 0 || !SafeLinks.validName(name)) return Result.INVALID;
        if (contains(name)) return Result.DUPLICATE;
        if (names.size() >= MAX) return Result.FULL;
        names.add(name);
        changed.accept(snapshot());
        return Result.ADDED;
    }

    public void remove(String name) {
        if (names.removeIf(key -> key.equalsIgnoreCase(name))) changed.accept(snapshot());
    }

    public void clear() {
        names.clear();
        changed.accept(snapshot());
    }
}
