package cn.gitstars.app.data.match;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.network.Problem;

/** Immutable snapshots in server order. Raw text and draft belong to the account-bound repository. */
public record MatchState(long generation, Phase phase, Stage stage, Requirement requirement,
                         List<Candidate> candidates, Long ideaId, int total, long tookMs,
                         boolean cached, Problem error) {
    public enum Phase { IDLE, RUNNING, DONE, INTERRUPTED, FAILED, CANCELLED }
    public enum Stage { CONNECTING, FILTERING, RETRIEVING, RERANKING }
    public enum Status { HIT, MISS, UNKNOWN }

    public MatchState { candidates = copy(candidates); }
    public boolean busy() { return phase == Phase.RUNNING; }
    @Override public String toString() { return phase.name(); }

    static MatchState idle(long generation) {
        return new MatchState(generation, Phase.IDLE, Stage.CONNECTING, null,
                Collections.emptyList(), null, -1, -1, false, null);
    }

    private static <T> List<T> copy(List<T> items) {
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    public record Condition(String key, JsonElement value, String note) {
        public Condition { value = value.deepCopy(); }
        @Override public JsonElement value() { return value.deepCopy(); }
        @Override public String toString() { return "Condition"; }
    }
    public record Requirement(String goal, String searchQuery, List<String> subQuestions,
                              List<String> normalizedTerms, List<Condition> must, List<Condition> should,
                              List<String> exclude, boolean degraded) {
        public Requirement {
            subQuestions = copy(subQuestions);
            normalizedTerms = copy(normalizedTerms);
            must = copy(must);
            should = copy(should);
            exclude = copy(exclude);
        }
        @Override public String toString() { return "Requirement"; }
    }
    public record Check(Condition condition, Status status) {}
    public record Evidence(String section, String snippet, String sourceUrl) {
        @Override public String toString() { return "Evidence"; }
    }
    public record Breakdown(double semantic, double coverage, double maintenance, double volume) {}
    public record Candidate(String fullName, Repo repo, String displayDescription, Double fit, Breakdown breakdown,
                            List<String> reasons, List<String> risks, List<Check> conditions,
                            List<Evidence> evidence) {
        public Candidate {
            reasons = copy(reasons);
            risks = copy(risks);
            conditions = copy(conditions);
            evidence = copy(evidence);
        }
        public boolean indexed() { return repo != null; }
        public Integer percent() { return fit == null ? null : (int) Math.round(fit * 100); }
        @Override public String toString() { return "Candidate"; }
    }
}
