package cn.gitstars.app.data.compare;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import cn.gitstars.app.network.Problem;

/** The plan determines rendering order. Cell arrival order is immaterial. */
public record CompareState(long generation, Phase phase, Plan plan, Map<Key, Cell> cells,
                           Verdict verdict, Long comparisonId, String generatedAt,
                           boolean cached, long tookMs, Problem error) {
    public enum Phase { IDLE, RUNNING, DONE, INTERRUPTED, FAILED, CANCELLED }
    public record Dimension(String key, String label) {}
    public record Key(String dimensionKey, String repoKey) {}
    public record Plan(String schemaVersion, List<Dimension> dimensions, List<String> repos, boolean cached) {
        public Plan {
            dimensions = copy(dimensions);
            repos = copy(repos);
        }
        public int size() { return dimensions.size() * repos.size(); }
    }
    public record Evidence(String section, String snippet, String sourceUrl, String chunkType) {
        @Override public String toString() { return "Evidence"; }
    }
    public record Cell(String value, double confidence, List<Evidence> evidence) {
        public Cell { evidence = copy(evidence); }
        public boolean sufficient() {
            return !evidence.isEmpty() && !value.isEmpty() && !value.contains("信息不足");
        }
        public String display() { return sufficient() ? value : "信息不足"; }
        @Override public String toString() { return "Cell"; }
    }
    public record Verdict(List<String> recommended, List<String> reasons, List<String> caveats) {
        public Verdict {
            recommended = copy(recommended);
            reasons = copy(reasons);
            caveats = copy(caveats);
        }
        @Override public String toString() { return "Verdict"; }
    }

    public CompareState { cells = Collections.unmodifiableMap(new HashMap<>(cells)); }
    private static <T> List<T> copy(List<T> list) {
        return Collections.unmodifiableList(new ArrayList<>(list));
    }

    static CompareState idle(long generation) {
        return new CompareState(generation, Phase.IDLE, null, Collections.emptyMap(), null,
                null, "", false, -1, null);
    }

    public boolean saved() { return phase == Phase.DONE && comparisonId != null && comparisonId > 0; }
    public boolean busy() { return phase == Phase.RUNNING; }
    public boolean incomplete() {
        return plan == null || verdict == null || cells.size() != plan.size()
                || cells.values().stream().anyMatch(cell -> !cell.sufficient());
    }

    public boolean identical(Dimension dimension) {
        String first = null;
        for (String repo : plan.repos()) {
            Cell cell = cells.get(new Key(dimension.key(), repo));
            if (cell == null || !cell.sufficient() || first != null && !first.equals(cell.value())) return false;
            first = cell.value();
        }
        return true;
    }
    @Override public String toString() { return phase.name(); }
}
